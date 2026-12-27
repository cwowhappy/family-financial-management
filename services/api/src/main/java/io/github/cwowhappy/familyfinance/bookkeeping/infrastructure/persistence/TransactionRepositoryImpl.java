package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.RecordedRefs;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 交易仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以 {@link #save(Transaction)} 按聚合是否保存过来区分
 * persist 和 merge。 事务的边界在应用层（代码规范 3.8）；这里用编程式的事务模板是为了在没有外层事务的调用方（清除任务的按批删除、集成测试、运维脚本）也能跑，
 * 有外层事务时加入它。
 */
@Repository
class TransactionRepositoryImpl implements TransactionRepository {

  private static final Logger log = LoggerFactory.getLogger(TransactionRepositoryImpl.class);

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

  @Override
  public Map<UUID, TransactionSums> summarizeByAccount(UUID ledgerId, Collection<UUID> accountIds) {
    if (accountIds.isEmpty()) {
      // in :ids 遇到空集合生成不出合法的 SQL：直接返回空，不发查询
      return Map.of();
    }
    // 转出侧（收入、支出、转出）按 account_id 分组一次算完，转入侧按 to_account_id 分组再算一次；
    // 合计的是原币金额（BR-06）。问到的账户全部出现在结果里，没有交易的四项全 0
    Map<UUID, JpaTransactions.AccountSideSums> bySide = new HashMap<>();
    for (JpaTransactions.AccountSideSums row :
        jpa.sumByAccountSide(
            ledgerId,
            TransactionType.INCOME,
            TransactionType.EXPENSE,
            TransactionType.TRANSFER,
            accountIds)) {
      bySide.put(row.getAccountId(), row);
    }
    Map<UUID, BigDecimal> transferIns = new HashMap<>();
    for (JpaTransactions.ToAccountSums row : jpa.sumByToAccount(ledgerId, accountIds)) {
      transferIns.put(row.getAccountId(), row.getTotal());
    }
    Map<UUID, TransactionSums> sums = new LinkedHashMap<>();
    for (UUID accountId : accountIds) {
      JpaTransactions.AccountSideSums row = bySide.get(accountId);
      sums.put(
          accountId,
          new TransactionSums(
              accountId,
              row == null ? BigDecimal.ZERO : row.getIncome(),
              row == null ? BigDecimal.ZERO : row.getExpense(),
              row == null ? BigDecimal.ZERO : row.getTransferOut(),
              transferIns.getOrDefault(accountId, BigDecimal.ZERO)));
    }
    return sums;
  }

  @Override
  public Optional<RecordedRefs> findLastRecorded(UUID ledgerId, UUID userId, TransactionType type) {
    return jpa.findLastRecorded(ledgerId, userId, type)
        .map(transaction ->
            new RecordedRefs(transaction.getAccountId(), transaction.getCategoryId().orElse(null)));
  }

  @Override
  public TransactionPage findAllByLedgerId(UUID ledgerId, UUID accountId, int page, int pageSize) {
    // 排序固定写在查询里（接口设计 3.6），传给 Spring Data 的 PageRequest 不带排序，免得再拼一个 order by
    List<Transaction> items = jpa.selectPage(ledgerId, accountId, PageRequest.of(page, pageSize));
    return new TransactionPage(items, jpa.countPage(ledgerId, accountId));
  }

  @Override
  public TransactionPage findAffectedByOpeningDate(
      UUID ledgerId, UUID accountId, LocalDate openingDate, int limit) {
    // 排序（日期正序、标识正序）写在查询里，PageRequest 只带条数的上限
    List<Transaction> items =
        jpa.selectAffectedByOpeningDate(ledgerId, accountId, openingDate, PageRequest.of(0, limit));
    return new TransactionPage(
        items, jpa.countAffectedByOpeningDate(ledgerId, accountId, openingDate));
  }

  @Override
  public int deleteDeletedBefore(Instant threshold, int limit) {
    // @Modifying 的查询没有事务跑不了（这个版本抛 InvalidDataAccessApiUsageException，Task 8 探针查证）：
    // 这里用事务模板包住，有外层事务时加入它，没有时这一批自己一个事务（清除任务就是没有外层事务的调用方，一批一个事务）。
    // 原生查询直接绑 Instant 在这个版本（Hibernate 7.4）上是可行的，不用转 OffsetDateTime（Task 8 探针查证，
    // 和 JdbcTemplate 的 setObject 不同——Hibernate 自己先把 Instant 转换好再交给驱动）
    return transactions.execute(status -> jpa.deleteDeletedBefore(threshold, limit));
  }

  @Override
  public int recategorize(UUID ledgerId, UUID fromCategoryId, UUID toCategoryId) {
    // 事务模板的说明同 deleteDeletedBefore（Task 6 的 merge 有外层事务，加入它）。
    // 批量更新绕过持久化上下文：这个事务里不要把 Transaction 的聚合当成最新的来读（接口上的注释写全了）
    int updated =
        transactions.execute(status -> jpa.recategorize(ledgerId, fromCategoryId, toCategoryId));
    log.debug("账本 {} 里 {} 笔交易从分类 {} 改归 {}", ledgerId, updated, fromCategoryId, toCategoryId);
    return updated;
  }

  @Override
  public int applyPrincipalAmount(UUID ledgerId, UUID categoryId) {
    // 事务模板的说明同 recategorize
    int updated = transactions.execute(status -> jpa.applyPrincipalAmount(ledgerId, categoryId));
    log.debug("账本 {} 分类 {} 名下 {} 笔交易的本金金额置成等于金额", ledgerId, categoryId, updated);
    return updated;
  }

  @Override
  public int clearPrincipalAmount(UUID ledgerId, UUID categoryId) {
    // 事务模板的说明同 recategorize
    int updated = transactions.execute(status -> jpa.clearPrincipalAmount(ledgerId, categoryId));
    log.debug("账本 {} 分类 {} 名下 {} 笔交易的本金金额置空", ledgerId, categoryId, updated);
    return updated;
  }

  @Override
  public boolean existsByCategory(UUID ledgerId, UUID categoryId) {
    boolean exists = jpa.countByCategory(ledgerId, categoryId) > 0;
    log.debug("账本 {} 分类 {} 名下有没有交易：{}", ledgerId, categoryId, exists);
    return exists;
  }

  /** 插入并返回受管实例。 */
  private Transaction persist(Transaction transaction) {
    entityManager.persist(transaction);
    return transaction;
  }
}
