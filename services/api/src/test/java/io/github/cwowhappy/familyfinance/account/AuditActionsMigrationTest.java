package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 审计日志的动作约束（迁移 V0015、V0020、V0023 先后放宽后的 {@code ck_audit_logs_action}）。用例是 FAM-D12（见
 * test-cases/家庭.md）、 SET-D01 的前半（F-005 的 V0020 加 {@code LEDGER_SETTINGS_CHANGED}，见
 * features/F-005-multi-currency/test-cases/账本设置.md； {@code detail} 列由 {@code expected-columns.csv}
 * 钉）和 F-006 设计 3.1 节（V0023 加手机号与微信的绑定解绑、短信找回密码的五个动作）。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code TagsMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）： 动作的取值写成字符串，钉住迁移里的 CHECK 和
 * {@code AuditAction} 的声明一致。服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。
 * 用例之间互不依赖：行数按本用例的用户标识计数，不动别的用例留下的行。
 */
@IntegrationTest
class AuditActionsMigrationTest extends AbstractIntegrationTest {

  /** 迁移 V0023 之后的十六个合法动作（F-006 设计 3.1 节的 V0023，次序照 {@code AuditAction} 的声明次序）。 */
  private static final List<String> LEGAL_ACTIONS =
      List.of(
          "LOGIN_SUCCESS",
          "LOGIN_FAILURE",
          "LOGOUT",
          "PASSWORD_CHANGE",
          "PASSWORD_RESET_BY_OPERATOR",
          "FAMILY_INVITATION_CREATED",
          "FAMILY_MEMBER_JOINED",
          "FAMILY_MEMBER_REMOVED",
          "FAMILY_ADMIN_TRANSFERRED",
          "FAMILY_DISSOLVED",
          "LEDGER_SETTINGS_CHANGED",
          "PHONE_BOUND",
          "PHONE_UNBOUND",
          "WECHAT_BOUND",
          "WECHAT_UNBOUND",
          "PASSWORD_RESET_BY_SMS");

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("审计日志的十六个合法动作各插一条都成功，别的动作被 ck_audit_logs_action 拒绝（FAM-D12、SET-D01、F-006 设计 3.1 节）")
  void legalActionsAreAcceptedAndAnythingElseIsRejected() {
    // FAM-D12（决策 11）：行数按本用例的用户标识计数，别的用例留下的行不进来，也不用清整张表
    UUID userId = newUser();
    for (String action : LEGAL_ACTIONS) {
      assertThatCode(() -> insertAuditLog(userId, action))
          .as("动作 %s 应该写得进去", action)
          .doesNotThrowAnyException();
    }

    // 清单之外的动作违反 ck_audit_logs_action
    assertThatThrownBy(() -> insertAuditLog(userId, "SOMETHING_ELSE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_audit_logs_action");

    Integer insertedRows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    assertThat(insertedRows).isEqualTo(16);
  }

  /**
   * 直接造一个用户（不建会话），返回标识（照 {@code TagsMigrationTest} 的做法）：user_id 上有外键 fk_audit_logs_user_id，
   * 插行用的用户要真实存在。
   */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "actw" + UUID.randomUUID().toString().substring(0, 8),
        now,
        now);
    return userId;
  }

  /**
   * 直接插一行审计日志：必填的列照迁移 V0004 的表定义（ip_address 可空；动作的对象是家庭的标识，36 个字符）， user_id 带本用例的用户。时间从应用的 {@link
   * Clock} 取（全局约束的“时间”一条），created_at 和 updated_at 相同。
   */
  private void insertAuditLog(UUID userId, String action) {
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO audit_logs (id, action, target, result, user_id, created_at, updated_at)
        VALUES (?::uuid, ?, ?, 'SUCCESS', ?::uuid, ?, ?)
        """,
        UUID.randomUUID().toString(),
        action,
        UUID.randomUUID().toString(),
        userId.toString(),
        now,
        now);
  }
}
