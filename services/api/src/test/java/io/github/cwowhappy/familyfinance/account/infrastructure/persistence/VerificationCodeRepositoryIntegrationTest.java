package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code verification_codes} 表的迁移、约束和验证码仓储（V0022 建表）。用例是 VC-D01、VC-D02（需求第 6、7 条；决策 01；设计
 * 1.2.3、1.6、3.2 节）和 RST-D01 的数据层一半（按用途隔离、findLatest 不看可用性；test-cases/找回密码.md）， 见
 * test-cases/手机号与验证码.md。
 *
 * <p>约束用 JDBC 直插来验（照 {@code UsersPhoneWechatConstraintsTest} 的做法，绕过领域层，约束本身就是最后一道）；
 * 仓储的行为经真的仓储验。用例之间互不依赖：每个用例前清这一张表（它只被本模块引用）。
 */
@IntegrationTest
class VerificationCodeRepositoryIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 固定的盲索引值（这里只核仓储行为，值的来源 FieldCipher.blindIndex 由 Task 1 的用例钉）。 */
  private static final String BLIND_INDEX = "0123456789abcdef0123456789abcdef";

  @Autowired private VerificationCodeRepository verificationCodes;

  @Autowired private TestAccounts testAccounts;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 用例之间互不依赖：本测试只清 verification_codes（它只被本模块引用）。 */
  @BeforeEach
  void clearVerificationCodes() {
    jdbcTemplate.update("DELETE FROM verification_codes");
  }

  @Test
  @DisplayName("两条 CHECK 逐条违反、三条索引在、表里没有明文的列（VC-D01）")
  void checksRejectBadRowsAndIndexesExistWithoutPlaintextColumns() {
    // VC-D01（需求第 6 条；决策 01；设计 3.2 节）：合法的用途经仓储各插一行；
    // purpose=OTHER 和负数的次数用 JDBC 直插，各自撞上自己的 CHECK
    UUID userId = testAccounts.create("vca" + TestNames.randomSuffix()).userId();
    verificationCodes.save(
        VerificationCode.issue(
            UUID.randomUUID(),
            userId,
            VerificationCodePurpose.BIND_PHONE,
            BLIND_INDEX,
            bytes("salt-1"),
            bytes("hash-1"),
            T0));
    verificationCodes.save(
        VerificationCode.issue(
            UUID.randomUUID(),
            userId,
            VerificationCodePurpose.RESET_PASSWORD,
            BLIND_INDEX,
            bytes("salt-2"),
            bytes("hash-2"),
            T0));

    assertThatThrownBy(() -> insertRaw(UUID.randomUUID(), userId, "OTHER", 0))
        .as("用途在字典外应违反 ck_verification_codes_purpose")
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_verification_codes_purpose");
    assertThatThrownBy(() -> insertRaw(UUID.randomUUID(), userId, "BIND_PHONE", -1))
        .as("负数的次数应违反 ck_verification_codes_attempt_count")
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_verification_codes_attempt_count");

    // 三条 ix_ 索引都在（连同主键自带的）
    List<String> indexes =
        jdbcTemplate.queryForList(
            "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()"
                + " AND tablename = 'verification_codes'",
            String.class);
    assertThat(indexes)
        .containsExactlyInAnyOrder(
            "verification_codes_pkey",
            "ix_verification_codes_phone_blind_index",
            "ix_verification_codes_user_id",
            "ix_verification_codes_expires_at");

    // 表里没有验证码明文的列：没有叫 code 的散列之外的列、没有手机号本身的列；
    // 散列的两个列是 bytea（决策 01：只存每行随机盐的 HMAC-SHA256）
    List<Map<String, Object>> columns =
        jdbcTemplate.queryForList(
            "SELECT column_name, udt_name FROM information_schema.columns"
                + " WHERE table_schema = current_schema() AND table_name = 'verification_codes'");
    assertThat(columns)
        .extracting(column -> column.get("column_name"))
        .doesNotContain("code", "phone", "phone_number");
    assertThat(columns)
        .filteredOn(column ->
            "code_salt".equals(column.get("column_name"))
                || "code_hash".equals(column.get("column_name")))
        .extracting(column -> column.get("udt_name"))
        .containsOnly("bytea");
  }

  @Test
  @DisplayName(
      "findLatestUsable 取最近一条可用、consumeIfUsable 两次一 0、计数、deleteById、deleteExpiredBefore（VC-D02）")
  void repositoryMethodsBehaveAsDesigned() {
    // VC-D02（需求第 6、7 条；决策 01；设计 1.2.3、1.6 节）：同一盲索引、同用途，发出时刻 T0 和 T0+61 秒
    UUID userId = testAccounts.create("vcb" + TestNames.randomSuffix()).userId();
    VerificationCode older =
        verificationCodes.save(
            VerificationCode.issue(
                UUID.randomUUID(),
                userId,
                VerificationCodePurpose.BIND_PHONE,
                BLIND_INDEX,
                bytes("salt-1"),
                bytes("hash-1"),
                T0));
    VerificationCode newer =
        verificationCodes.save(
            VerificationCode.issue(
                UUID.randomUUID(),
                userId,
                VerificationCodePurpose.BIND_PHONE,
                BLIND_INDEX,
                bytes("salt-2"),
                bytes("hash-2"),
                T0.plusSeconds(61)));
    Instant at62s = T0.plusSeconds(62);

    // findLatestUsable 按 createdAt 倒序取第一条：T0+61 秒发出的那条
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, at62s))
        .hasValueSatisfying(code -> assertThat(code.getId()).isEqualTo(newer.getId()));

    // consumeIfUsable 的条件是 consumed_at IS NULL AND expires_at > now：第一次 1、第二次 0
    assertThat(verificationCodes.consumeIfUsable(newer.getId(), at62s)).isEqualTo(1);
    assertThat(verificationCodes.consumeIfUsable(newer.getId(), at62s)).isEqualTo(0);

    // recordFailedAttempt（控制者裁决的签名带时刻）的条件是 consumed_at IS NULL：
    // 未消费的 T0 行次数 0→1；已消费的行受影响 0 行。到 5 次置 consumedAt 由聚合钉（VC-U03）
    assertThat(verificationCodes.recordFailedAttempt(older.getId(), at62s)).isEqualTo(1);
    assertThat(verificationCodes.recordFailedAttempt(newer.getId(), T0.plusSeconds(63)))
        .isEqualTo(0);
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, at62s))
        .hasValueSatisfying(code -> {
          assertThat(code.getId()).isEqualTo(older.getId());
          assertThat(code.getAttemptCount()).isEqualTo(1);
          // 未到 5 次：只计数、不作废（修复轮补的显式断言，之前只靠 findLatestUsable 的过滤间接钉）
          assertThat(code.getConsumedAt()).isNull();
          // 两条单语句更新都刷新修改时间：updated_at 变成传进去的时刻（评审轻微 3）
          assertThat(code.getUpdatedAt()).isEqualTo(at62s);
          assertThat(code.getUpdatedAt()).isAfter(code.getCreatedAt());
          // @PostLoad 补回“已保存”的标记：读出来的聚合不是新的（修复轮：isNew() 的 false 分支贴着覆盖率门槛）
          assertThat(code.isNew()).isFalse();
        });
    // 对读出的聚合再 save 一次：已有的行是更新不是插入（这个盲索引和用途下还是两行：older + 已消费的 newer）
    VerificationCode loaded =
        verificationCodes
            .findLatestUsable(BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, at62s)
            .orElseThrow();
    verificationCodes.save(loaded);
    Integer rowsAfterResave =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM verification_codes WHERE id = ?::uuid",
            Integer.class,
            loaded.getId().toString());
    assertThat(rowsAfterResave).isEqualTo(1);

    // 配额靠数行：按手机号、按用户都是 2
    assertThat(verificationCodes.countSentByPhoneSince(BLIND_INDEX, T0)).isEqualTo(2);
    assertThat(verificationCodes.countSentByUserSince(userId, T0)).isEqualTo(2);

    // deleteById：短信发送失败的补偿删行
    verificationCodes.deleteById(older.getId());
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, at62s))
        .isEmpty();

    // deleteExpiredBefore 只删 expires_at 早于阈值的行、返回删除行数：
    // 再插一条 T0−2 天发出的（过期早就超过阈值），剩下的“T0+61 秒发出”那条没到期不删
    verificationCodes.save(
        VerificationCode.issue(
            UUID.randomUUID(),
            userId,
            VerificationCodePurpose.BIND_PHONE,
            BLIND_INDEX,
            bytes("salt-3"),
            bytes("hash-3"),
            T0.minus(Duration.ofDays(2))));
    assertThat(verificationCodes.deleteExpiredBefore(T0.minus(Duration.ofDays(1)))).isEqualTo(1);
    Integer remaining =
        jdbcTemplate.queryForObject("SELECT count(*) FROM verification_codes", Integer.class);
    assertThat(remaining).isEqualTo(1);
  }

  @Test
  @DisplayName("findLatestUsable 按用途隔离；findLatest 不看可用性，已消费、已过期的行照样返回（RST-D01）")
  void findLatestUsableIsolatesByPurposeAndFindLatestIgnoresUsability() {
    // RST-D01 的数据层一半（需求第 6、28 条；决策 01；设计 1.2.3 节）：同一盲索引、两个用途各一条，都可用时各取各的
    UUID userId = testAccounts.create("vcd" + TestNames.randomSuffix()).userId();
    VerificationCode bind =
        verificationCodes.save(
            VerificationCode.issue(
                UUID.randomUUID(),
                userId,
                VerificationCodePurpose.BIND_PHONE,
                BLIND_INDEX,
                bytes("salt-bind"),
                bytes("hash-bind"),
                T0));
    VerificationCode reset =
        verificationCodes.save(
            VerificationCode.issue(
                UUID.randomUUID(),
                userId,
                VerificationCodePurpose.RESET_PASSWORD,
                BLIND_INDEX,
                bytes("salt-reset"),
                bytes("hash-reset"),
                T0));
    Instant at1s = T0.plusSeconds(1);

    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, at1s))
        .hasValueSatisfying(code -> assertThat(code.getId()).isEqualTo(bind.getId()));
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.RESET_PASSWORD, at1s))
        .hasValueSatisfying(code -> assertThat(code.getId()).isEqualTo(reset.getId()));

    // 已消费：findLatestUsable 不返回、findLatest 照样返回（找回的提交靠它区分“输错作废”和“过期/重放”）
    assertThat(verificationCodes.consumeIfUsable(reset.getId(), at1s)).isEqualTo(1);
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.RESET_PASSWORD, at1s))
        .isEmpty();
    assertThat(verificationCodes.findLatest(BLIND_INDEX, VerificationCodePurpose.RESET_PASSWORD))
        .hasValueSatisfying(code -> {
          assertThat(code.getId()).isEqualTo(reset.getId());
          assertThat(code.getConsumedAt()).isEqualTo(at1s);
        });
    assertThat(verificationCodes.findLatest(BLIND_INDEX, VerificationCodePurpose.BIND_PHONE))
        .hasValueSatisfying(code -> assertThat(code.getId()).isEqualTo(bind.getId()));

    // 已过期：findLatestUsable 不返回、findLatest 照样返回
    VerificationCode expired =
        verificationCodes.save(
            VerificationCode.issue(
                UUID.randomUUID(),
                userId,
                VerificationCodePurpose.RESET_PASSWORD,
                BLIND_INDEX,
                bytes("salt-expired"),
                bytes("hash-expired"),
                T0.plusSeconds(61)));
    Instant afterExpiry = T0.plusSeconds(61).plus(Duration.ofMinutes(5)).plusSeconds(1);
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.RESET_PASSWORD, afterExpiry))
        .isEmpty();
    assertThat(verificationCodes.findLatest(BLIND_INDEX, VerificationCodePurpose.RESET_PASSWORD))
        .hasValueSatisfying(code -> {
          assertThat(code.getId()).isEqualTo(expired.getId());
          assertThat(code.getAttemptCount()).as("过期不是作废：次数还是 0").isZero();
        });
    assertThat(
            verificationCodes.findLatestUsable(
                BLIND_INDEX, VerificationCodePurpose.BIND_PHONE, afterExpiry))
        .as("另一用途的行过期之后同样不可用")
        .isEmpty();
    // 没有行的盲索引：findLatest 和 findLatestUsable 一样返回 empty（空分支也是它的契约）
    assertThat(verificationCodes.findLatest("没有行的盲索引", VerificationCodePurpose.RESET_PASSWORD))
        .isEmpty();
  }

  /** 随意的字节串（聚合只存散列的结果，值本身不影响行为）。 */
  private static byte[] bytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }

  /** JDBC 直插一行，绕过领域层：坏行撞约束用（合法字段都照迁移的约束给值）。 */
  private void insertRaw(UUID id, UUID userId, String purpose, int attemptCount) {
    jdbcTemplate.update(
        """
        INSERT INTO verification_codes (id, user_id, purpose, phone_blind_index, code_salt, code_hash,
          attempt_count, expires_at, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        purpose,
        "raw-blind-index",
        bytes("salt"),
        bytes("hash"),
        attemptCount,
        OffsetDateTime.ofInstant(T0.plus(Duration.ofMinutes(5)), ZoneOffset.UTC),
        OffsetDateTime.ofInstant(T0, ZoneOffset.UTC),
        OffsetDateTime.ofInstant(T0, ZoneOffset.UTC));
  }
}
