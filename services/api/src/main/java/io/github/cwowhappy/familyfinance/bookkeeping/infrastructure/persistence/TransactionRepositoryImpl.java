package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 交易仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以 {@link #save(Transaction)} 按聚合是否保存过来区分
 * persist 和 merge。 事务的边界在应用层（代码规范 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class TransactionRepositoryImpl implements TransactionRepository {

  private final JpaTransactions jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  TransactionRepositoryImpl(
      JpaTransactions jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Transaction save(Transaction transaction) {
    return transactions.execute(
        status -> transaction.isNew() ? persist(transaction) : entityManager.merge(transaction));
  }

  @Override
  public Optional<Transaction> findByLedgerIdAndId(UUID ledgerId, UUID transactionId) {
    return jpa.findByIdAndLedgerId(transactionId, ledgerId);
  }

  @Override
  public boolean existsByAccount(UUID ledgerId, UUID accountId) {
    return jpa.countByAccount(ledgerId, accountId) > 0;
  }

  @Override
  public Optional<LocalDate> findEarliestTransactionDate(UUID ledgerId, UUID accountId) {
    return jpa.findEarliestTransactionDate(ledgerId, accountId);
  }

  /** 插入并返回受管实例。 */
  private Transaction persist(Transaction transaction) {
    entityManager.persist(transaction);
    return transaction;
  }
}
