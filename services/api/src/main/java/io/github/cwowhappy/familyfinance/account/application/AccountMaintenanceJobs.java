package io.github.cwowhappy.familyfinance.account.application;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * account 的定时清理任务（设计 5.3、5.8 节，安全与隐私规范第 7 章第 3 条）：每天凌晨清一次审计日志、已结束的会话和过期的验证码、微信授权状态。
 *
 * <p>时区显式写上海——{@code @Scheduled} 默认跟 JVM 的时区，容器里是 UTC。这里只编排： 当前时间取应用的 {@link Clock}（测试里用 {@code
 * TestClock} 换掉它），交给应用服务去删， 事务的边界在它们的 purge 方法上（代码规范 3.8）。 删除是不可逆的、又无人值守，每次删了多少行记一条 INFO 留痕迹。
 */
@Service
public class AccountMaintenanceJobs {

  private static final Logger log = LoggerFactory.getLogger(AccountMaintenanceJobs.class);

  private final AuditLogService auditLogService;

  private final SessionService sessionService;

  private final AccountSecurityService accountSecurityService;

  private final Clock clock;

  public AccountMaintenanceJobs(
      AuditLogService auditLogService,
      SessionService sessionService,
      AccountSecurityService accountSecurityService,
      Clock clock) {
    this.auditLogService = auditLogService;
    this.sessionService = sessionService;
    this.accountSecurityService = accountSecurityService;
    this.clock = clock;
  }

  /** 清审计日志：保留 {@code app.retention.audit-log-days} 天，每天 03:17（上海时间）。 */
  @Scheduled(cron = "0 17 3 * * *", zone = "Asia/Shanghai")
  public void purgeAuditLogs() {
    int deleted = auditLogService.purgeExpired(Instant.now(clock));
    log.info("清理审计日志：删除了 {} 行", deleted);
  }

  /** 清已结束的会话：结束超过 {@code app.retention.ended-session-days} 天的删掉，每天 03:43（上海时间）。 */
  @Scheduled(cron = "0 43 3 * * *", zone = "Asia/Shanghai")
  public void purgeEndedSessions() {
    int deleted = sessionService.purgeEnded(Instant.now(clock));
    log.info("清理已结束的会话：删除了 {} 行", deleted);
  }

  /**
   * 清过期的验证码和授权状态：过期超过 {@code app.retention.verification-code-days} 天的删掉，每天 04:31（上海时间） （F-006 决策
   * 14，设计 5.8 节）。两个仓储的 {@code deleteExpiredBefore} 各删各的，一次任务两次调用， 删除行数合并记一条 INFO。
   */
  @Scheduled(cron = "0 31 4 * * *", zone = "Asia/Shanghai")
  public void purgeExpiredVerificationCodesAndAuthStates() {
    Instant now = Instant.now(clock);
    int codesDeleted = accountSecurityService.purgeExpiredVerificationCodes(now);
    int statesDeleted = accountSecurityService.purgeExpiredWechatAuthStates(now);
    log.info("清理过期的验证码和授权状态：删除了 {} 行验证码、{} 行授权状态", codesDeleted, statesDeleted);
  }
}
