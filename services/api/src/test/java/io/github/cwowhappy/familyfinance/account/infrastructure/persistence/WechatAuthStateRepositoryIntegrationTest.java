package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.WechatAuthState;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthStateRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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
 * {@code wechat_auth_states} 表的约束和授权状态的仓储（V0024 建表）。用例是 BND-D02（需求第 18 条；决策 07、14；设计 1.2.4、1.6、3.2
 * 节），见 test-cases/绑定与解绑.md 第 2 章。
 *
 * <p>约束用 JDBC 直插来验（照 {@code VerificationCodeRepositoryIntegrationTest} 的做法，绕过领域层，
 * 约束本身就是最后一道）；仓储的行为经真的仓储验。用例之间互不依赖：每个用例前清这一张表（它只被本模块引用）。
 */
@IntegrationTest
class WechatAuthStateRepositoryIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  @Autowired private WechatAuthStateRepository wechatAuthStates;

  @Autowired private TestAccounts testAccounts;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 用例之间互不依赖：本测试只清 wechat_auth_states（它只被本模块引用）。 */
  @BeforeEach
  void clearWechatAuthStates() {
    jdbcTemplate.update("DELETE FROM wechat_auth_states");
  }

  @Test
  @DisplayName("同一 state_hash 的第二行违反唯一约束、外键索引在、表里没有 state 明文的列（BND-D02）")
  void sameStateHashViolatesUniqueConstraintAndColumnsCarryNoPlaintext() {
    // BND-D02（需求第 18 条；决策 07；设计 3.2 节）：经仓储插一行，同一 state_hash 用 JDBC 再直插一行撞
    // ux_wechat_auth_states_state_hash——第二行绕过领域层（照 VC-D01 的做法），违反在 JDBC 插入时冒出来
    UUID userId = testAccounts.create("wxa" + TestNames.randomSuffix()).userId();
    WechatAuthState saved =
        wechatAuthStates.save(
            WechatAuthState.issue(UUID.randomUUID(), userId, "state-original-value", T0));

    // 散列值取自库里那行：第二行带同一个 state_hash（直插绕过聚合，约束本身就是最后一道）
    byte[] storedHash =
        jdbcTemplate.queryForObject(
            "SELECT state_hash FROM wechat_auth_states WHERE id = ?::uuid",
            byte[].class,
            saved.getId().toString());
    assertThat(storedHash)
        .as("库里存的是 SHA-256 的散列，不是 state 的原值")
        .isEqualTo(WechatAuthState.hashOf("state-original-value"));

    assertThatThrownBy(() -> insertRaw(UUID.randomUUID(), userId, storedHash, T0))
        .as("同 state_hash 的第二行应违反唯一约束")
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_wechat_auth_states_state_hash");

    // 外键列的索引在（数据库规范 6.1 第 1 条，SchemaMatchesDesignMigrationTest.foreignKeyColumnsAreIndexed
    // 会查它，这里在仓储层钉一遍）：四条索引全在
    List<String> indexes =
        jdbcTemplate.queryForList(
            "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()"
                + " AND tablename = 'wechat_auth_states'",
            String.class);
    assertThat(indexes)
        .containsExactlyInAnyOrder(
            "wechat_auth_states_pkey",
            "ux_wechat_auth_states_state_hash",
            "ix_wechat_auth_states_expires_at",
            "ix_wechat_auth_states_user_id");

    // 表里没有 state 明文的列：唯一的 bytea 列是 state_hash（决策 07：只存 SHA-256）
    List<Map<String, Object>> columns =
        jdbcTemplate.queryForList(
            "SELECT column_name, udt_name FROM information_schema.columns"
                + " WHERE table_schema = current_schema() AND table_name = 'wechat_auth_states'");
    assertThat(columns)
        .extracting(column -> column.get("column_name"))
        .doesNotContain("state", "state_value");
    assertThat(columns)
        .filteredOn(column -> "bytea".equals(column.get("udt_name")))
        .extracting(column -> column.get("column_name"))
        .containsExactly("state_hash");
  }

  @Test
  @DisplayName("consumeIfUsable 第一次 1、第二次 0；deleteExpiredBefore 只删过期超保留期的行（BND-D02）")
  void consumeIsAtomicOnceAndCleanupOnlyDeletesExpiredRows() {
    // BND-D02（决策 07、14；设计 1.2.4、1.6 节）：单语句原子消费拦重复回调；清理按 expires_at 删
    UUID userId = testAccounts.create("wxb" + TestNames.randomSuffix()).userId();
    WechatAuthState usable =
        wechatAuthStates.save(WechatAuthState.issue(UUID.randomUUID(), userId, "state-usable", T0));
    // T0−2 天发起的行，expires_at = T0−2天+10分钟，早就超过保留阈值（now − 1 天）
    wechatAuthStates.save(
        WechatAuthState.issue(
            UUID.randomUUID(), userId, "state-expired", T0.minus(Duration.ofDays(2))));

    assertThat(wechatAuthStates.consumeIfUsable(usable.getId(), T0)).as("第一次消费拿到 1 行").isEqualTo(1);
    assertThat(wechatAuthStates.consumeIfUsable(usable.getId(), T0))
        .as("第二次消费拿 0 行（重复回调拦住）")
        .isEqualTo(0);

    // 清理只删过期超过保留期（T0−1 天）的那行，返回 1；T0+10 分钟才过期的留下
    assertThat(wechatAuthStates.deleteExpiredBefore(T0.minus(Duration.ofDays(1)))).isEqualTo(1);
    Integer remaining =
        jdbcTemplate.queryForObject("SELECT count(*) FROM wechat_auth_states", Integer.class);
    assertThat(remaining).isEqualTo(1);
    assertThat(wechatAuthStates.findByStateHash(WechatAuthState.hashOf("state-usable")))
        .as("期内（未过期）的行留下")
        .hasValueSatisfying(row -> {
          // @PostLoad 补回“已保存”的标记：读出来的聚合不是新的（照 VerificationCodeRepositoryIntegrationTest 的断言）
          assertThat(row.isNew()).isFalse();
          assertThat(row.getCreatedAt()).isEqualTo(T0);
          // 消费是单语句更新：consumed_at 和 updated_at 都是被传入的时刻
          assertThat(row.getConsumedAt()).isEqualTo(T0);
          assertThat(row.getUpdatedAt()).isEqualTo(T0);
        });

    // 读出的聚合再 save 一次：已有的行走更新不是插入（仓储的 merge 路径，isNew() 的 false 分支贴着覆盖率门槛，
    // 照 VC-D02 的写法）
    WechatAuthState loaded =
        wechatAuthStates.findByStateHash(WechatAuthState.hashOf("state-usable")).orElseThrow();
    wechatAuthStates.save(loaded);
    Integer rowsAfterResave =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM wechat_auth_states WHERE id = ?::uuid",
            Integer.class,
            loaded.getId().toString());
    assertThat(rowsAfterResave).isEqualTo(1);
  }

  /** JDBC 直插一行，绕过领域层（撞唯一约束用）：字段都照迁移的约束给值。 */
  private void insertRaw(UUID id, UUID userId, byte[] stateHash, Instant now) {
    jdbcTemplate.update(
        """
        INSERT INTO wechat_auth_states (id, user_id, state_hash, expires_at, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        stateHash,
        Timestamp.from(now.plus(Duration.ofMinutes(10))),
        Timestamp.from(now),
        Timestamp.from(now));
  }
}
