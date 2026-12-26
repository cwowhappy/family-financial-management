package io.github.cwowhappy.familyfinance.account.application;

import java.time.Clock;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * account 的定时清理任务（设计 5.3 节，安全与隐私规范第 7 章第 3 条）：每天凌晨清一次审计日志和已结束的会话。
 *
 * <p>时区显式写上海——{@code @Scheduled} 默认跟 JVM 的时区，容器里是 UTC。这里只编排： 当前时间取应用的 {@link Clock}（测试里用 {@code
 * TestClock} 换掉它），交给两个应用服务去删， 事务的边界在它们的 {@code purgeExpired}/{@code purgeEnded} 上（代码规范 3.8）。
 */
@Service
public class AccountMaintenanceJobs {

  private final AuditLogService auditLogService;

  private final SessionService sessionService;

  private final Clock clock;

  public AccountMaintenanceJobs(
      AuditLogService auditLogService, SessionService sessionService, Clock clock) {
    this.auditLogService = auditLogService;
    this.sessionService = sessionService;
    this.clock = clock;
  }

  /** 清审计日志：保留 {@code app.retention.audit-log-days} 天，每天 03:17（上海时间）。 */
  @Scheduled(cron = "0 17 3 * * *", zone = "Asia/Shanghai")
  public void purgeAuditLogs() {
    auditLogService.purgeExpired(Instant.now(clock));
  }

  /** 清已结束的会话：结束超过 {@code app.retention.ended-session-days} 天的删掉，每天 03:43（上海时间）。 */
  @Scheduled(cron = "0 43 3 * * *", zone = "Asia/Shanghai")
  public void purgeEndedSessions() {
    sessionService.purgeEnded(Instant.now(clock));
  }
}
