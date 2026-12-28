package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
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
 * 审计日志的动作约束（迁移 V0015 放宽后的 {@code ck_audit_logs_action}）。用例是 FAM-D12，见 test-cases/家庭.md。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code TagsMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）： 动作的取值写成字符串，钉住迁移里的 CHECK 和
 * {@code AuditAction} 的声明一致。服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。
 */
@IntegrationTest
class AuditActionsMigrationTest extends AbstractIntegrationTest {

  /** 迁移 V0015 之后的十个合法动作（设计 3.2 节的 V0015，次序照 {@code AuditAction} 的声明次序）。 */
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
          "FAMILY_DISSOLVED");

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("审计日志的十个合法动作各插一条都成功，别的动作被 ck_audit_logs_action 拒绝（FAM-D12）")
  void tenLegalActionsAreAcceptedAndAnythingElseIsRejected() {
    // FAM-D12（决策 11）：行数断言只看得到自己的数据，先清空这张表（别的用例可能留过行）
    jdbcTemplate.update("DELETE FROM audit_logs");
    for (String action : LEGAL_ACTIONS) {
      assertThatCode(() -> insertAuditLog(action))
          .as("动作 %s 应该写得进去", action)
          .doesNotThrowAnyException();
    }

    // 清单之外的动作违反 ck_audit_logs_action
    assertThatThrownBy(() -> insertAuditLog("SOMETHING_ELSE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_audit_logs_action");

    Integer insertedRows =
        jdbcTemplate.queryForObject("SELECT count(*) FROM audit_logs", Integer.class);
    assertThat(insertedRows).isEqualTo(10);
  }

  /** 直接插一行审计日志：必填的列照迁移 V0004 的表定义（user_id、ip_address 可空；动作的对象是家庭的标识，36 个字符）。 */
  private void insertAuditLog(String action) {
    jdbcTemplate.update(
        """
        INSERT INTO audit_logs (id, action, target, result, created_at, updated_at)
        VALUES (?::uuid, ?, ?, 'SUCCESS', ?, ?)
        """,
        UUID.randomUUID().toString(),
        action,
        UUID.randomUUID().toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
