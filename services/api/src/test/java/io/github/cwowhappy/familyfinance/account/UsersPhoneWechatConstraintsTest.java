package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * users 表上手机号盲索引列和微信标识列的唯一约束（迁移 V0021）。用例是 BND-D01（需求第 34、38、39 条；决策 06；设计 3.2 节），见
 * test-cases/绑定与解绑.md。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code AuditActionsMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）： 密文列与盲索引列的值都经装配里的同一个
 * {@link FieldCipher} 算（用例表 README 的夹具约定）。用例之间互不依赖：每条用例自己造用户。
 */
@IntegrationTest
class UsersPhoneWechatConstraintsTest extends AbstractIntegrationTest {

  /** 用例表的固定假号（夹具约定：139 开头的假号段），规范形式是 E.164。 */
  private static final String PHONE = "+8613900000002";

  @Autowired private Clock clock;

  @Autowired private FieldCipher fieldCipher;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 用例之间互不依赖：清掉别的集成测试的“乙”留在共享库里的手机号绑定（夹具的固定假号是同一个， 绑过就撞约束）。只动本 feature 的三列，别的列不碰。 */
  @BeforeEach
  void clearPhoneBindings() {
    jdbcTemplate.update(
        "UPDATE users SET phone_ciphertext = NULL, phone_blind_index = NULL, phone_bound_at = NULL"
            + " WHERE phone_blind_index IS NOT NULL");
  }

  @Test
  @DisplayName("同一个手机号盲索引的第二行被 ux_users_phone_blind_index 拒绝（BND-D01）")
  void duplicatePhoneBlindIndexViolatesTheUniqueConstraint() {
    // BND-D01（需求第 38 条；决策 06）：两个账号同时绑同一个手机号的最后一道兜底就是这条约束；
    // 两次加密的密文列不同（随机初始向量），盲索引对规范形式恒等
    String blindIndex = fieldCipher.blindIndex(PHONE);
    newUser(fieldCipher.encrypt(PHONE), blindIndex, null);

    assertThatThrownBy(() -> newUser(fieldCipher.encrypt(PHONE), blindIndex, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_users_phone_blind_index");

    Integer rows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE phone_blind_index = ?", Integer.class, blindIndex);
    assertThat(rows).isEqualTo(1);
  }

  @Test
  @DisplayName("同一个微信标识的第二行被 ux_users_wechat_openid 拒绝（BND-D01）")
  void duplicateWechatOpenidViolatesTheUniqueConstraint() {
    // BND-D01（需求第 39 条）：微信标识明文存、加唯一约束
    String openid = "openid-" + UUID.randomUUID();
    newUser(null, null, openid);

    assertThatThrownBy(() -> newUser(null, null, openid))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_users_wechat_openid");

    Integer rows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE wechat_openid = ?", Integer.class, openid);
    assertThat(rows).isEqualTo(1);
  }

  @Test
  @DisplayName("多行盲索引与微信标识为 NULL 的用户互不冲突（BND-D01；PostgreSQL 唯一约束不拦 NULL）")
  void multipleRowsWithNullColumnsCoexist() {
    // BND-D01：没绑定的行互不干扰
    List<UUID> inserted = new ArrayList<>();
    assertThatCode(
            () -> {
              for (int i = 0; i < 3; i++) {
                inserted.add(newUser(null, null, null));
              }
            })
        .doesNotThrowAnyException();

    List<String> ids = inserted.stream().map(UUID::toString).toList();
    Integer rows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE phone_blind_index IS NULL AND wechat_openid IS NULL"
                + " AND id::text IN (?, ?, ?)",
            Integer.class,
            ids.get(0),
            ids.get(1),
            ids.get(2));
    assertThat(rows).isEqualTo(3);
  }

  @Test
  @DisplayName("密文列上没有约束：同一个密文、不同盲索引的两行共存（BND-D01）")
  void identicalCiphertextWithDistinctBlindIndexesCoexist() {
    // BND-D01 末句“解绑后再绑同一个号不受密文列影响（密文列不设约束）”：密文带随机初始向量，
    // 同一个号码两次加密的列值不同、盲索引相同；这里直接用同一个密文列值造两行（不同盲索引），
    // 都插得进去——唯一约束只在盲索引列上，密文列不设约束（决策 06）。
    // 盲索引用别的号码算（盲索引对规范形式恒等，不能用 PHONE 的，否则和上一条用例的行撞约束）
    String ciphertext = fieldCipher.encrypt(PHONE);
    List<UUID> inserted = new ArrayList<>();
    assertThatCode(
            () -> {
              inserted.add(newUser(ciphertext, fieldCipher.blindIndex("+8613900000005"), null));
              inserted.add(newUser(ciphertext, fieldCipher.blindIndex("+8613900000006"), null));
            })
        .doesNotThrowAnyException();

    List<String> ids = inserted.stream().map(UUID::toString).toList();
    Integer rows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE phone_ciphertext = ? AND id::text IN (?, ?)",
            Integer.class,
            ciphertext,
            ids.get(0),
            ids.get(1));
    assertThat(rows).isEqualTo(2);
  }

  /**
   * 直接造一个用户（不建会话），返回标识（照 {@code AuditActionsMigrationTest.newUser} 的做法）：
   * phone_ciphertext、phone_blind_index、wechat_openid 传 null 表示不绑定。
   */
  private UUID newUser(String phoneCiphertext, String phoneBlindIndex, String wechatOpenid) {
    UUID userId = UUID.randomUUID();
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at,
            phone_ciphertext, phone_blind_index, wechat_openid)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?, ?, ?, ?)
        """,
        userId.toString(),
        "actw" + UUID.randomUUID().toString().substring(0, 8),
        now,
        now,
        phoneCiphertext,
        phoneBlindIndex,
        wechatOpenid);
    return userId;
  }
}
