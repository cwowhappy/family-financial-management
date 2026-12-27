package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** 交易的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；每个查询方法都带账本的标识（账本的隔离）。 */
public interface TransactionRepository {

  /**
   * 保存：没保存过的插入，保存过的更新。
   *
   * <p>返回受管实例。
   */
  Transaction save(Transaction transaction);

  /** 按账本和标识读一笔交易：不在这一账本里时为空（账本的隔离）；含已删除的（回收站要能恢复，FS-TXN-14）。 */
  Optional<Transaction> findByLedgerIdAndId(UUID ledgerId, UUID transactionId);

  /**
   * 这个账户上有没有交易（ACT-R01、ACT-R02：有没有交易决定币种和类型能不能改）： 转出或转入都算（“记到这个账户的交易”，转账是两个账户）， 含已删除但还没清除的——这些交易在
   * M5 可以恢复，恢复后币种必须还对得上（全局约束的“已删除的交易”一条）。
   */
  boolean existsByAccount(UUID ledgerId, UUID accountId);

  /** 这个账户上最早的一笔交易的日期：转出或转入都算，不含已删除的；没有交易时为空（FS-ACT-02：期初日期不能晚于它）。 */
  Optional<LocalDate> findEarliestTransactionDate(UUID ledgerId, UUID accountId);
}
