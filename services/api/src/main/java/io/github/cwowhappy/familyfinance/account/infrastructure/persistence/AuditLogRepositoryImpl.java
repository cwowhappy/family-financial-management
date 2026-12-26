package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 审计日志仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>审计日志是只追加的记录（设计 1.2 节）：save 只插入，不走 Spring Data 的 save（它会按“有没有保存过”去 merge，而审计日志的 主键由应用赋值，merge
 * 会多出一次查询）。事务的边界仍在应用层（代码规范 3.8）；这里用编程式的事务模板只是为了在没有外层事务时 （集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class AuditLogRepositoryImpl implements AuditLogRepository {

  private final JpaAuditLogs jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  AuditLogRepositoryImpl(
      JpaAuditLogs jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public AuditLog save(AuditLog log) {
    return transactions.execute(status -> {
      entityManager.persist(log);
      return log;
    });
  }

  @Override
  public int deleteCreatedBefore(Instant threshold) {
    return transactions.execute(status -> jpa.deleteCreatedBefore(threshold));
  }
}
