package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 幂等键表 {@code idempotency_keys}（迁移 V0011）的约束。用例是 TXN-D07、TXN-D01 里这张表的部分， 见 test-cases/记账.md。
 *
 * <p>列和索引对照两个 CSV 的部分在 {@code SchemaMatchesDesignMigrationTest}（它认这张表）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class IdempotencyKeysMigrationTest extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("迁移按顺序全部成功：flyway_schema_history 里 1 到 11 都成功")
  void allMigrationsApplyInOrder() {
    // TXN-D01 的 idempotency_keys 部分（数据库规范第 5 章）：V0011 建表成功，没有失败的迁移；
    // 列、约束、索引对照两个 CSV 的断言在 SchemaMatchesDesignMigrationTest
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT version, success FROM flyway_schema_history WHERE version IN"
                + " ('0001', '0002', '0003', '0004', '0005', '0006', '0007', '0008', '0009',"
                + " '0010', '0011')"
                + " ORDER BY installed_rank");

    assertThat(rows).hasSize(11);
    assertThat(rows.stream().map(row -> String.valueOf(row.get("version"))))
        .containsExactly(
            "0001", "0002", "0003", "0004", "0005", "0006", "0007", "0008", "0009", "0010", "0011");
    assertThat(rows).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(Boolean.TRUE));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = false", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("同一个用户的重复键被唯一约束拒绝，另一个用户用同一个键成功（TXN-D07）")
  void duplicateKeyRejectedForSameUserAllowedForOtherUser() {
    // TXN-D07（设计 3.2 节的 ux_idempotency_keys_user_id_key）：zhang 用过 k1 之后不能再占同一个键；
    // li 占同一个 k1 成功——键是用户级的
    UUID zhang = newUser();
    UUID li = newUser();
    String key = "k1-" + randomSuffix();
    insertKey(zhang, key, "指纹一");

    // zhang 再占同一个键：唯一约束拒绝
    assertThatThrownBy(() -> insertKey(zhang, key, "指纹二"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_idempotency_keys_user_id_key");

    // li 占同一个键成功，zhang 的那一行也还在：互不影响
    assertThatCode(() -> insertKey(li, key, "指纹三")).doesNotThrowAnyException();
    assertThat(queryKeyCount(zhang)).isEqualTo(1);
    assertThat(queryKeyCount(li)).isEqualTo(1);
  }

  @Test
  @DisplayName("删掉被 user_id 引用的用户被外键拒绝")
  void deletingReferencedUserIsRefused() {
    // 设计 3.2 节的 fk_idempotency_keys_user_id（数据库规范第 3 章：外键必须声明，默认不级联删除，GR-19）
    UUID userId = newUser();
    insertKey(userId, "k1-" + randomSuffix(), "指纹一");
    assertThatThrownBy(
            () -> jdbcTemplate.update("DELETE FROM users WHERE id = ?::uuid", userId.toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_idempotency_keys_user_id");
  }

  /** 直接插一行幂等键：结果两列为空（还没有第一次的结果），时间为当前时刻。 */
  private void insertKey(UUID userId, String key, String fingerprint) {
    jdbcTemplate.update(
        """
        INSERT INTO idempotency_keys (id, user_id, idempotency_key, request_fingerprint,
            response_status, response_body, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, NULL, NULL, ?, ?)
        """,
        UUID.randomUUID().toString(),
        userId.toString(),
        key,
        fingerprint,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 这个用户的键的行数。 */
  private int queryKeyCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM idempotency_keys WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 直接造一个用户（没有账本和会话），返回标识。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "idem" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 每个用例自己造数据：键和用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
