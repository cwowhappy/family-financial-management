package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.RecordedRefs;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.AbstractQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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

  /** 没有符合条件的行时两个合计的值：接口的金额是两位小数（决策 02；SRCH-I24）。 */
  private static final BigDecimal ZERO_TOTAL = new BigDecimal("0.00");

  /** 没有相应交易的那一侧在 {@code case when … else} 里的取值：两位小数的 0，求出来的和的标度才是 2。 */
  private static final BigDecimal ZERO_SIDE = new BigDecimal("0.00");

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
  public Optional<Transaction> findByLedgerIdAndRelatedTransactionId(
      UUID ledgerId, UUID relatedTransactionId) {
    return jpa.findByLedgerIdAndRelatedTransactionId(ledgerId, relatedTransactionId);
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
    // 合计的是实际记在账户上的金额（外币消费按实扣、其余按 amount），汇兑损益行不计入（设计 1.4.4 节）。
    // 问到的账户全部出现在结果里，没有交易的四项全 0
    Map<UUID, JpaTransactions.AccountSideSums> bySide = new HashMap<>();
    for (JpaTransactions.AccountSideSums row :
        jpa.sumByAccountSide(
            ledgerId,
            TransactionType.INCOME,
            TransactionType.EXPENSE,
            TransactionType.TRANSFER,
            TransactionSource.FX_GAIN_LOSS,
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

  /**
   * 流水的查找（F-003 设计 1.4 节；决策 01）：一页、总数和合计三条查询共用 {@link #conditions} 拼出的同一组 Predicate， 为空的项不进
   * Predicate、也就不出现在 SQL 里。一页用 Criteria 查聚合，排序固定写在查询里（接口设计 3.6）； 总数和两个合计（决策 02）是一条聚合查询， {@code
   * count} 加两个 {@code sum(case when t.type = … then t.baseAmount else 0.00 end)}—— {@code else}
   * 那头用两位小数的字面量，某一侧一笔都没有时 PostgreSQL 求出来的和才是 0.00（整数 0 求出来是 0，样本见 Task 8 的报告）；没有符合条件的行时 {@code sum}
   * 是 {@code null}，归成 {@code 0.00}（已有的 {@code base_amount} 就是两位，{@code setScale(2)} 不丢精度）。
   */
  @Override
  public TransactionSearchPage search(
      UUID ledgerId, TransactionFilter filter, int page, int pageSize) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();

    // 一页：排序固定写在查询里，翻页用 offset 和 limit（页码从 0 起，照 findAllByLedgerId 原来的约定）
    CriteriaQuery<Transaction> pageQuery = cb.createQuery(Transaction.class);
    Root<Transaction> root = pageQuery.from(Transaction.class);
    pageQuery.select(root).where(conditions(ledgerId, filter, root, pageQuery, cb));
    pageQuery.orderBy(
        cb.desc(root.get("transactionDate")),
        cb.desc(root.get("createdAt")),
        cb.desc(root.get("id")));
    List<Transaction> items =
        entityManager
            .createQuery(pageQuery)
            .setFirstResult(page * pageSize)
            .setMaxResults(pageSize)
            .getResultList();

    // 总数和两个合计：一条聚合查询、同一组条件
    CriteriaQuery<Object[]> totalsQuery = cb.createQuery(Object[].class);
    Root<Transaction> totalsRoot = totalsQuery.from(Transaction.class);
    totalsQuery
        .multiselect(
            cb.count(totalsRoot),
            cb.sum(sideTotal(cb, totalsRoot, TransactionType.INCOME)),
            cb.sum(sideTotal(cb, totalsRoot, TransactionType.EXPENSE)))
        .where(conditions(ledgerId, filter, totalsRoot, totalsQuery, cb));
    Object[] row = entityManager.createQuery(totalsQuery).getSingleResult();
    long total = (Long) row[0];
    BigDecimal incomeTotal = totalOf(row[1]);
    BigDecimal expenseTotal = totalOf(row[2]);
    log.debug(
        "账本 {} 的流水查找：{} 页 {} 条，共 {} 笔，收入合计 {}，支出合计 {}",
        ledgerId,
        page + 1,
        items.size(),
        total,
        incomeTotal,
        expenseTotal);
    return new TransactionSearchPage(items, total, incomeTotal, expenseTotal);
  }

  /**
   * 查找的条件（F-003 设计 1.4 节的表）：条件之间是“并且”，为空的项不进 Predicate。分类和账户的名称比关键词要跨表， 交易的表上只有引用的标识、没有关联映射， 用相关子查询
   * {@code exists}（样本见 Task 8 的报告）。
   */
  private static List<Predicate> conditions(
      UUID ledgerId,
      TransactionFilter filter,
      Root<Transaction> root,
      AbstractQuery<?> query,
      CriteriaBuilder cb) {
    List<Predicate> predicates = new ArrayList<>();
    predicates.add(cb.equal(root.get("ledgerId"), ledgerId));
    predicates.add(cb.isNull(root.get("deletedAt")));
    if (!filter.accountIds().isEmpty()) {
      predicates.add(
          cb.or(
              root.<UUID>get("accountId").in(filter.accountIds()),
              root.<UUID>get("toAccountId").in(filter.accountIds())));
    }
    if (!filter.categoryIds().isEmpty()) {
      predicates.add(root.<UUID>get("categoryId").in(filter.categoryIds()));
    }
    if (!filter.memberProfileIds().isEmpty()) {
      predicates.add(root.<UUID>get("memberProfileId").in(filter.memberProfileIds()));
    }
    if (!filter.types().isEmpty()) {
      predicates.add(root.<TransactionType>get("type").in(filter.types()));
    }
    if (filter.keyword() != null) {
      Predicate noteMatches =
          cb.like(
              cb.lower(root.<String>get("note")), filter.keyword(), TransactionFilter.ESCAPE_CHAR);
      predicates.add(
          cb.or(
              noteMatches,
              cb.exists(
                  nameContains(
                      cb, query, root.<UUID>get("categoryId"), Category.class, filter.keyword())),
              cb.exists(
                  nameContains(
                      cb, query, root.<UUID>get("accountId"), Account.class, filter.keyword())),
              cb.exists(
                  nameContains(
                      cb, query, root.<UUID>get("toAccountId"), Account.class, filter.keyword()))));
    }
    if (filter.dateFrom() != null) {
      predicates.add(
          cb.greaterThanOrEqualTo(root.<LocalDate>get("transactionDate"), filter.dateFrom()));
    }
    if (filter.dateTo() != null) {
      predicates.add(cb.lessThanOrEqualTo(root.<LocalDate>get("transactionDate"), filter.dateTo()));
    }
    if (filter.amountMin() != null) {
      predicates.add(cb.greaterThanOrEqualTo(root.<BigDecimal>get("amount"), filter.amountMin()));
    }
    if (filter.amountMax() != null) {
      predicates.add(cb.lessThanOrEqualTo(root.<BigDecimal>get("amount"), filter.amountMax()));
    }
    if (filter.principal() != null) {
      predicates.add(
          filter.principal()
              ? cb.isNotNull(root.get("principalAmount"))
              : cb.isNull(root.get("principalAmount")));
    }
    return predicates;
  }

  /**
   * 关键词比引用的账户或分类的名称：相关子查询 {@code exists(select 1 from 引用的表 where id = 外面的标识 and lower(name) like
   * 模式)}。 交易和账户、分类之间只有标识的引用、没有 JPA 的关联映射（决策 13 的聚合划分），所以子查询按标识关联。
   */
  private static Subquery<Integer> nameContains(
      CriteriaBuilder cb,
      AbstractQuery<?> query,
      Expression<UUID> reference,
      Class<?> entityType,
      String keyword) {
    Subquery<Integer> subquery = query.subquery(Integer.class);
    Root<?> entity = subquery.from(entityType);
    subquery.select(cb.literal(1));
    subquery.where(
        cb.equal(entity.get("id"), reference),
        cb.like(cb.lower(entity.<String>get("name")), keyword, TransactionFilter.ESCAPE_CHAR));
    return subquery;
  }

  /**
   * 一侧的合计：{@code case when t.type = :type then t.baseAmount else 0.00 end}（照 sumByAccountSide 的写法）。
   */
  private static Expression<BigDecimal> sideTotal(
      CriteriaBuilder cb, Root<Transaction> root, TransactionType type) {
    return cb.<BigDecimal>selectCase()
        .when(cb.equal(root.get("type"), type), root.<BigDecimal>get("baseAmount"))
        .otherwise(cb.literal(ZERO_SIDE));
  }

  /** 聚合查询里一侧的和：没有符合条件的行时是 {@code null}，归成两位小数的 0（已有的 base_amount 就是两位，归一不丢精度）。 */
  private static BigDecimal totalOf(Object sum) {
    if (sum == null) {
      return ZERO_TOTAL;
    }
    return ((BigDecimal) sum).setScale(2);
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

  @Override
  public boolean existsByMemberProfile(UUID memberProfileId) {
    boolean exists = jpa.countByMemberProfile(memberProfileId) > 0;
    log.debug("成员档案 {} 名下有没有交易：{}", memberProfileId, exists);
    return exists;
  }

  @Override
  public int deleteAllByLedgerId(UUID ledgerId) {
    // 事务模板的说明同 recategorize；批量删除绕过持久化上下文（接口上的注释写全了）
    int deleted = transactions.execute(status -> jpa.deleteAllByLedgerId(ledgerId));
    log.debug("账本 {} 清数据删掉 {} 笔交易（含已删除还没清除的）", ledgerId, deleted);
    return deleted;
  }

  /** 插入并返回受管实例。 */
  private Transaction persist(Transaction transaction) {
    entityManager.persist(transaction);
    return transaction;
  }
}
