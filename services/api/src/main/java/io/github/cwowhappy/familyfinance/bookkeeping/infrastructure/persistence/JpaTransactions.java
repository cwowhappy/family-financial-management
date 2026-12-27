package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaTransactions extends JpaRepository<Transaction, UUID> {

  /** 按账本和标识读一笔交易：不在这一账本里时为空（账本的隔离，设计 2.5 节）。含已删除的，不过滤 deleted_at。 */
  Optional<Transaction> findByIdAndLedgerId(UUID id, UUID ledgerId);

  /**
   * 有没有交易（ACT-R01、ACT-R02）：转出或转入都算，含已删除但还没清除的。派生方法名太长，用 JPQL 写清楚 “account_id = ? 或 to_account_id =
   * ?”。
   */
  @Query(
      "select count(t) from Transaction t where t.ledgerId = :ledgerId"
          + " and (t.accountId = :accountId or t.toAccountId = :accountId)")
  long countByAccount(@Param("ledgerId") UUID ledgerId, @Param("accountId") UUID accountId);

  /** 最早的一笔交易的日期（FS-ACT-02）：转出或转入都算，不含已删除的。没有交易时 min 是 null，落成空的 {@code Optional}。 */
  @Query(
      "select min(t.transactionDate) from Transaction t where t.ledgerId = :ledgerId"
          + " and (t.accountId = :accountId or t.toAccountId = :accountId)"
          + " and t.deletedAt is null")
  Optional<LocalDate> findEarliestTransactionDate(
      @Param("ledgerId") UUID ledgerId, @Param("accountId") UUID accountId);
}
