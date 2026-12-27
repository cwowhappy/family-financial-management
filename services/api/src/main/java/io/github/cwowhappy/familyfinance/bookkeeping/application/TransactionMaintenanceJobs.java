package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * bookkeeping 的定时清理任务（GR-18、接口设计第 6 章第 3 条、设计 1.4 节末尾）： 每天凌晨清一次删除满 30 天的交易（物理删除）和超过 24 小时的幂等键。
 *
 * <p>时区显式写上海——{@code @Scheduled} 默认跟 JVM 的时区，容器里是 UTC。这里只编排：当前时间取应用的 {@link Clock}（测试里用 {@code
 * TestClock} 换掉它），阈值 = “现在”减保留期，两类各用一个循环按批删，一批删了 0 行为止； 事务的边界在仓储和网关的实现里，一批一个事务（代码规范 3.8），这里不加
 * {@code @Transactional}。删除是不可逆的、又无人值守，两类各删了多少记一条 INFO 留痕迹。
 */
@Service
public class TransactionMaintenanceJobs {

  private static final Logger log = LoggerFactory.getLogger(TransactionMaintenanceJobs.class);

  /** 已删除交易的保留期（GR-18）：删除时间早于“现在”减 30 天的清除（严格小于，正好满 30 天的那一笔留下）。 */
  static final Duration TRANSACTION_RETENTION = Duration.ofDays(30);

  /** 幂等键的保存期（接口设计第 6 章第 3 条）：创建时间早于“现在”减 24 小时的清除。 */
  static final Duration KEY_RETENTION = Duration.ofHours(24);

  /** 每一批删多少行：积压多时一次删光会长时间锁表，按批删，一批一个事务。 */
  static final int BATCH_SIZE = 1000;

  private final TransactionRepository transactions;

  private final IdempotencyGateway idempotencyKeys;

  private final Clock clock;

  public TransactionMaintenanceJobs(
      TransactionRepository transactions, IdempotencyGateway idempotencyKeys, Clock clock) {
    this.transactions = transactions;
    this.idempotencyKeys = idempotencyKeys;
    this.clock = clock;
  }

  /** 清已删除的交易和过期的幂等键，每天 04:07（上海时间）：交易按删除时间、键按创建时间，各自循环到一批删了 0 行。 */
  @Scheduled(cron = "0 7 4 * * *", zone = "Asia/Shanghai")
  public void purgeDeleted() {
    Instant now = Instant.now(clock);
    // 已删除的交易：删除时间早于 now − 30 天的清掉（GR-18），循环按批删，一批删了 0 行为止
    int deletedTransactions = 0;
    int batch;
    do {
      batch = transactions.deleteDeletedBefore(now.minus(TRANSACTION_RETENTION), BATCH_SIZE);
      deletedTransactions += batch;
    } while (batch > 0);
    log.info("清理已删除的交易：删除了 {} 笔", deletedTransactions);

    // 过期的幂等键：创建时间早于 now − 24 小时的清掉（接口设计第 6 章第 3 条），同样按批
    int deletedKeys = 0;
    do {
      batch = idempotencyKeys.deleteOlderThan(now.minus(KEY_RETENTION), BATCH_SIZE);
      deletedKeys += batch;
    } while (batch > 0);
    log.info("清理过期的幂等键：删除了 {} 行", deletedKeys);
  }
}
