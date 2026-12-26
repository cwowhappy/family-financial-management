package io.github.cwowhappy.familyfinance.account.domain;

import java.time.Instant;

/** 审计日志的仓储：只追加的记录，只有插入和按时间的清理（设计 1.2 节）。 */
public interface AuditLogRepository {

  /** 插入一条审计日志（安全设计第 10 章）。 */
  AuditLog save(AuditLog log);

  /** 删除发生时间早于阈值的日志（清理）。返回删除的行数。 */
  int deleteCreatedBefore(Instant threshold);
}
