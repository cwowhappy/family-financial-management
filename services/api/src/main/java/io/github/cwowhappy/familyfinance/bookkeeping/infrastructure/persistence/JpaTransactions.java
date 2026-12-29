package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaTransactions extends JpaRepository<Transaction, UUID> {

  /** 按账本和标识读一笔交易：不在这一账本里时为空（账本的隔离，设计 2.5 节）。含已删除的，不过滤 deleted_at。 */
  Optional<Transaction> findByIdAndLedgerId(UUID id, UUID ledgerId);

  /**
   * 按转账找它名下还没删除的汇兑损益行（F-005 设计 1.4.5 节的联动）：只取没删除的。条件里 {@code related_transaction_id = ?} 走 {@code
   * ix_transactions_related_transaction_id} 的前缀； {@code order by … limit 1}
   * 防数据异常时的多行（没删除的至多一条是联动的保证，这里兜住不让它炸成 NonUniqueResult）。
   */
  @Query(
      "select t from Transaction t where t.ledgerId = :ledgerId"
          + " and t.relatedTransactionId = :relatedTransactionId and t.deletedAt is null"
          + " order by t.createdAt desc limit 1")
  Optional<Transaction> findByLedgerIdAndRelatedTransactionId(
      @Param("ledgerId") UUID ledgerId, @Param("relatedTransactionId") UUID relatedTransactionId);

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

  /**
   * 转出侧的三项合计（设计 1.4.4 节）：收入、支出、转出按 account_id 分组，一次查询算完（账户列表不逐个查）。 合计的是实际记在账户上的金额：外币消费按实扣 {@code
   * settled_amount}，其余按 {@code amount}（BR-06）； 汇兑损益行不计入（它是收支流水、挂在转入账户名下，不改变任何账户的余额，需求 34）—— {@code
   * where} 里排除 {@code fxGainLoss} 参数。 没有相应交易的列是 0（case 的 else 分支）。类型照参数传，免得在 JPQL 里写全限定的枚举字面量。
   */
  @Query(
      "select t.accountId as accountId,"
          + " sum(case when t.type = :income then coalesce(t.settledAmount, t.amount) else 0 end) as income,"
          + " sum(case when t.type = :expense then coalesce(t.settledAmount, t.amount) else 0 end) as expense,"
          + " sum(case when t.type = :transfer then coalesce(t.settledAmount, t.amount) else 0 end) as transferOut"
          + " from Transaction t"
          + " where t.ledgerId = :ledgerId and t.deletedAt is null and t.accountId in :ids"
          + " and t.source <> :fxGainLoss"
          + " group by t.accountId")
  List<AccountSideSums> sumByAccountSide(
      @Param("ledgerId") UUID ledgerId,
      @Param("income") TransactionType income,
      @Param("expense") TransactionType expense,
      @Param("transfer") TransactionType transfer,
      @Param("fxGainLoss") TransactionSource fxGainLoss,
      @Param("ids") Collection<UUID> ids);

  /**
   * 转入侧的合计：按 to_account_id 分组。只有转账有转入账户（ck_transactions_by_type）， 所以不用再按类型过滤。 合计的是转入金额 {@code
   * to_amount}（需求 32：转入账户增加转入金额）——跨币种转账的 {@code amount} 是转出腿的数额（转出账户的币种）， 不能用它（Task 5 的 TRF-I02
   * 钉住：美元账户转入 13.89，余额加 13.89，不是转出的 100）；同币种的行两列相等，行为不变。
   */
  @Query(
      "select t.toAccountId as accountId, sum(t.toAmount) as total"
          + " from Transaction t"
          + " where t.ledgerId = :ledgerId and t.deletedAt is null and t.toAccountId in :ids"
          + " group by t.toAccountId")
  List<ToAccountSums> sumByToAccount(
      @Param("ledgerId") UUID ledgerId, @Param("ids") Collection<UUID> ids);

  /** 最近一笔记账（决策 07）：不含已删除的，按记账时间倒序、标识倒序取一笔。同一个人同一毫秒记两笔时按标识兜底（标识是 UUIDv7，也按时间递增）。 */
  @Query(
      "select t from Transaction t"
          + " where t.ledgerId = :ledgerId and t.createdBy = :userId and t.type = :type"
          + " and t.deletedAt is null"
          + " order by t.createdAt desc, t.id desc limit 1")
  Optional<Transaction> findLastRecorded(
      @Param("ledgerId") UUID ledgerId,
      @Param("userId") UUID userId,
      @Param("type") TransactionType type);

  /**
   * 期初日期挪到 {@code openingDate} 时受影响的交易（FS-ACT-02 异常第 1 条，ACT-I33、I33a 的口径）：
   * 记到账户的交易日期不能早于期初日期，所以受影响的 = 交易日期早于 {@code openingDate} 的那几笔。条件见 {@link #AFFECTED_CONDITIONS}，
   * {@link #selectAffectedByOpeningDate} 和 {@link #countAffectedByOpeningDate} 共用， 改一处不漏一处。
   */
  String AFFECTED_CONDITIONS =
      "t.ledgerId = :ledgerId and t.deletedAt is null"
          + " and (t.accountId = :accountId or t.toAccountId = :accountId)"
          + " and t.transactionDate < :openingDate";

  /** 受影响的交易里最早的几条：按交易日期正序、同一天按标识正序（ACT-I33a：列出最早的 5 笔）， 条数由 {@code pageable} 带（应用服务传上限）。 */
  @Query(
      "select t from Transaction t where "
          + AFFECTED_CONDITIONS
          + " order by t.transactionDate asc, t.id asc")
  List<Transaction> selectAffectedByOpeningDate(
      @Param("ledgerId") UUID ledgerId,
      @Param("accountId") UUID accountId,
      @Param("openingDate") LocalDate openingDate,
      Pageable pageable);

  /** 受影响的交易的总数：条件见 {@link #AFFECTED_CONDITIONS}（和 {@link #selectAffectedByOpeningDate} 一致）。 */
  @Query("select count(t) from Transaction t where " + AFFECTED_CONDITIONS)
  long countAffectedByOpeningDate(
      @Param("ledgerId") UUID ledgerId,
      @Param("accountId") UUID accountId,
      @Param("openingDate") LocalDate openingDate);

  /**
   * 物理删除一批已删除的交易（GR-18，清除任务用）：删除时间早于 {@code threshold} 的行里按标识取前 {@code limit} 行删掉。 JPQL
   * 的批量删除没有条数的上限，按批删要用原生 SQL——子查询按标识排序、{@code limit} 截断， 每一批删哪些行是确定的；{@code deleted_at} 上有 {@code
   * ix_transactions_deleted_at}。
   */
  @Modifying
  @Query(
      value =
          "delete from transactions where id in"
              + " (select id from transactions where deleted_at < :threshold order by id limit :limit)",
      nativeQuery = true)
  int deleteDeletedBefore(@Param("threshold") Instant threshold, @Param("limit") int limit);

  /**
   * 合并分类时的改归（F-003 设计 1.4 节；决策 05）：{@code fromCategoryId} 名下的交易全部改归 {@code toCategoryId}，
   * 含已删除但还没清除的（不过滤 {@code deleted_at}）。JPQL 的批量更新绕过持久化上下文， 所在事务里不要把 {@code Transaction}
   * 的聚合当成最新的来读（接口上的注释写全了）； 条件里 {@code category_id = ?} 走 {@code ix_transactions_category_id}。
   */
  @Modifying
  @Query(
      "update Transaction t set t.categoryId = :toCategoryId"
          + " where t.ledgerId = :ledgerId and t.categoryId = :fromCategoryId")
  int recategorize(
      @Param("ledgerId") UUID ledgerId,
      @Param("fromCategoryId") UUID fromCategoryId,
      @Param("toCategoryId") UUID toCategoryId);

  /**
   * 改了分类的本金往来标记为真之后（合并到带标记的目标之后同）的重算（F-003 设计 1.4 节）： 这个分类名下交易的本金金额全部置成等于金额，含已删除但还没清除的。其余同 {@link
   * #recategorize}。
   */
  @Modifying
  @Query(
      "update Transaction t set t.principalAmount = t.amount"
          + " where t.ledgerId = :ledgerId and t.categoryId = :categoryId")
  int applyPrincipalAmount(@Param("ledgerId") UUID ledgerId, @Param("categoryId") UUID categoryId);

  /**
   * 改了分类的本金往来标记为假之后（合并到不带标记的目标之后同）的置空（F-003 设计 1.4 节）： 这个分类名下交易的本金金额全部置成空，含已删除但还没清除的。JPQL 里把一列置成
   * {@code null} 的写法是 {@code set … = null}，发到 PostgreSQL 是 {@code set principal_amount = NULL} （样本见
   * Task 4 的报告）。其余同 {@link #recategorize}。
   */
  @Modifying
  @Query(
      "update Transaction t set t.principalAmount = null"
          + " where t.ledgerId = :ledgerId and t.categoryId = :categoryId")
  int clearPrincipalAmount(@Param("ledgerId") UUID ledgerId, @Param("categoryId") UUID categoryId);

  /** 这个分类名下有没有交易（F-003；删除分类之前的核对）：含已删除但还没清除的，先例 {@link #countByAccount}。 */
  @Query(
      "select count(t) from Transaction t"
          + " where t.ledgerId = :ledgerId and t.categoryId = :categoryId")
  long countByCategory(@Param("ledgerId") UUID ledgerId, @Param("categoryId") UUID categoryId);

  /**
   * 这个成员档案名下有没有交易（F-004；删除档案之前的核对，GR-19）：含已删除但还没清除的（不过滤 deleted_at），先例 {@link #countByCategory}。
   */
  @Query("select count(t) from Transaction t where t.memberProfileId = :memberProfileId")
  long countByMemberProfile(@Param("memberProfileId") UUID memberProfileId);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：这个账本下的交易全部物理删除， 含已删除但还没清除的（不过滤 {@code deleted_at}）。JPQL
   * 的批量删除绕过持久化上下文， 所在事务里不要把 {@code Transaction} 的聚合当成最新的来读（其余同 {@link #recategorize}）； 条件里 {@code
   * ledger_id = ?} 走 {@code ix_transactions_ledger_id_transaction_date} 的前缀。
   */
  @Modifying
  @Query("delete from Transaction t where t.ledgerId = :ledgerId")
  int deleteAllByLedgerId(@Param("ledgerId") UUID ledgerId);

  /** {@link #sumByAccountSide} 一行的投影：转出侧一个账户的三项合计。 */
  interface AccountSideSums {

    UUID getAccountId();

    BigDecimal getIncome();

    BigDecimal getExpense();

    BigDecimal getTransferOut();
  }

  /** {@link #sumByToAccount} 一行的投影：转入侧一个账户的合计。 */
  interface ToAccountSums {

    UUID getAccountId();

    BigDecimal getTotal();
  }
}
