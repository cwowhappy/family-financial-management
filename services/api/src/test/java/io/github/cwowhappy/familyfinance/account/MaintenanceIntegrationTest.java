package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.application.AccountMaintenanceJobs;
import io.github.cwowhappy.familyfinance.account.application.AccountSecurityService;
import io.github.cwowhappy.familyfinance.account.application.AuditLogService;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 定时清理任务（设计 5.3 节）。用例是 ACC-D02、ACC-D03 和 VC-D03（决策 14；设计 5.8 节），见 test-cases/账号安全.md 和
 * test-cases/手机号与验证码.md。
 *
 * <p>行用真的服务和 {@link TestAccounts} 建出来，再用 {@code JdbcTemplate} 把时间列改到过去—— 不手写整行的插入，外键和约束不容易漏。应用的时钟被
 * {@code TestClock} 固定住，清理的阈值从固定的“现在”算，断言才稳定；用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class MaintenanceIntegrationTest extends AbstractIntegrationTest {

  @Autowired private AccountMaintenanceJobs maintenanceJobs;

  @Autowired private AccountSecurityService accountSecurityService;

  @Autowired private AuditLogService auditLogService;

  @Autowired private TestAccounts testAccounts;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("13 个月前、12 个月零 1 天前的审计日志被清理，11 个月前的还在（ACC-D02）")
  void auditLogsOlderThanTwelveMonthsAreDeleted() {
    Instant now = Instant.now(clock);
    TestAccounts.TestAccount account = testAccounts.create("mnt" + TestNames.randomSuffix());
    // 三条日志动作各不相同，好按用户和动作定位每一行（TestAccounts 造的账号没有审计记录，恰好各一条）
    ClientInfo client = new ClientInfo(TestClients.clientIp(), "清理的用例");
    auditLogService.recordLoginSuccess(account.userId(), account.username(), client, now);
    auditLogService.recordLoginFailure(account.userId(), account.username(), client, now);
    auditLogService.recordLogout(account.userId(), account.username(), client, now);
    UUID at13Months = auditLogId(account.userId(), "LOGIN_SUCCESS");
    UUID at12MonthsAndOneDay = auditLogId(account.userId(), "LOGIN_FAILURE");
    UUID at11Months = auditLogId(account.userId(), "LOGOUT");
    shiftCreated(at13Months, now.atZone(ZoneOffset.UTC).minusMonths(13).toInstant());
    shiftCreated(
        at12MonthsAndOneDay, now.atZone(ZoneOffset.UTC).minusMonths(12).minusDays(1).toInstant());
    shiftCreated(at11Months, now.atZone(ZoneOffset.UTC).minusMonths(11).toInstant());

    maintenanceJobs.purgeAuditLogs();

    // 前两个删了，第三个还在
    assertThat(auditLogExists(at13Months)).isFalse();
    assertThat(auditLogExists(at12MonthsAndOneDay)).isFalse();
    assertThat(auditLogExists(at11Months)).isTrue();
  }

  @Test
  @DisplayName("8 天前过期、8 天前撤销的会话被清理，6 天前撤销的和有效的还在（ACC-D03）")
  void endedSessionsOlderThanSevenDaysAreDeleted() {
    Instant now = Instant.now(clock);
    TestAccounts.TestAccount account = testAccounts.create("mns" + TestNames.randomSuffix());
    TestAccounts.TestAccount expired = testAccounts.newSession(account);
    TestAccounts.TestAccount revokedLongAgo = testAccounts.newSession(account);
    TestAccounts.TestAccount revokedRecently = testAccounts.newSession(account);
    setExpiredAt(expired.sessionId(), now.minus(Duration.ofDays(8)));
    setRevokedAt(revokedLongAgo.sessionId(), now.minus(Duration.ofDays(8)));
    setRevokedAt(revokedRecently.sessionId(), now.minus(Duration.ofDays(6)));

    maintenanceJobs.purgeEndedSessions();

    // 8 天前过期、8 天前撤销的删了；6 天前撤销的、还有账号本来那个有效的，都在
    assertThat(sessionExists(expired.sessionId())).isFalse();
    assertThat(sessionExists(revokedLongAgo.sessionId())).isFalse();
    assertThat(sessionExists(revokedRecently.sessionId())).isTrue();
    assertThat(sessionExists(account.sessionId())).isTrue();
  }

  @Test
  @DisplayName("验证码清理：过期超过保留期的删，保留期内和未过期的留（VC-D03）")
  void expiredVerificationCodesBeyondRetentionArePurged() {
    // VC-D03（决策 14；设计 5.8 节）：阈值 = now − app.retention.verification-code-days（缺省 1 天），
    // 三条用 JDBC 直插（expires_at 依次是 now−2 天、now−12 小时、now+5 分钟）
    Instant now = Instant.now(clock);
    TestAccounts.TestAccount account = testAccounts.create("mvc" + TestNames.randomSuffix());
    UUID beyondRetention =
        insertVerificationCode(
            account.userId(),
            now.minus(Duration.ofDays(2)),
            now.minus(Duration.ofDays(2)).minus(VerificationCode.VALIDITY));
    UUID withinRetention =
        insertVerificationCode(
            account.userId(),
            now.minus(Duration.ofHours(12)),
            now.minus(Duration.ofHours(12)).minus(VerificationCode.VALIDITY));
    UUID notExpired =
        insertVerificationCode(
            account.userId(),
            now.plus(Duration.ofMinutes(5)),
            now.plus(Duration.ofMinutes(5)).minus(VerificationCode.VALIDITY));

    int deleted = accountSecurityService.purgeExpiredVerificationCodes(now);

    // 过期超过保留期的删了；已过期但在保留期内、还没过期的留着（用掉但未过期的行等 expires_at 到点随下一批删）
    assertThat(deleted).isEqualTo(1);
    assertThat(verificationCodeExists(beyondRetention)).isFalse();
    assertThat(verificationCodeExists(withinRetention)).isTrue();
    assertThat(verificationCodeExists(notExpired)).isTrue();
  }

  /**
   * 直插一行验证码（expires_at、created_at 由用例给，其余字段照迁移的约束给合法值）。创建先于过期—— created_at、updated_at 不跟随
   * expires_at，否则“now+5 分钟”那条的创建时间落在未来。
   */
  private UUID insertVerificationCode(UUID userId, Instant expiresAt, Instant createdAt) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO verification_codes (id, user_id, purpose, phone_blind_index, code_salt, code_hash,
          attempt_count, expires_at, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'BIND_PHONE', ?, ?, ?, 0, ?, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        "purge-" + TestNames.randomSuffix(),
        new byte[] {1},
        new byte[] {2},
        OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC),
        OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
        OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    return id;
  }

  /** 验证码行还在吗。 */
  private boolean verificationCodeExists(UUID id) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM verification_codes WHERE id = ?::uuid",
            Integer.class,
            id.toString());
    return count != null && count > 0;
  }

  /** 这个用户某个动作那条审计日志的标识（这个用户此前没有审计记录，每个动作恰好一条）。 */
  private UUID auditLogId(UUID userId, String action) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM audit_logs WHERE user_id = ?::uuid AND action = ?",
        (rs, rowNum) -> rs.getObject("id", UUID.class),
        userId.toString(),
        action);
  }

  /** 把审计日志的发生时间改到给定的时刻；updated_at 跟着它（插入时两者相同，表的注释）。 */
  private void shiftCreated(UUID id, Instant createdAt) {
    jdbcTemplate.update(
        "UPDATE audit_logs SET created_at = ?, updated_at = ? WHERE id = ?::uuid",
        OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
        OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
        id.toString());
  }

  /** 把会话的过期时间改到给定的时刻。 */
  private void setExpiredAt(UUID sessionId, Instant expiresAt) {
    jdbcTemplate.update(
        "UPDATE sessions SET expires_at = ? WHERE id = ?::uuid",
        OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC),
        sessionId.toString());
  }

  /** 把会话的撤销时间改到给定的时刻。 */
  private void setRevokedAt(UUID sessionId, Instant revokedAt) {
    jdbcTemplate.update(
        "UPDATE sessions SET revoked_at = ? WHERE id = ?::uuid",
        OffsetDateTime.ofInstant(revokedAt, ZoneOffset.UTC),
        sessionId.toString());
  }

  /** 审计日志还在吗。 */
  private boolean auditLogExists(UUID id) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE id = ?::uuid", Integer.class, id.toString());
    return count != null && count > 0;
  }

  /** 会话还在吗。 */
  private boolean sessionExists(UUID id) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM sessions WHERE id = ?::uuid", Integer.class, id.toString());
    return count != null && count > 0;
  }
}
