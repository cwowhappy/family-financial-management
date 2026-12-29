package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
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
   * 按转账找它名下还没删除的汇兑损益行（编辑、删除转账时的联动，F-005 设计 1.4.5 节；GR-20）： 只返回没删除的（{@code deleted_at}
   * 为空）——逻辑删除过的损益行 可能不止一条，都被过滤掉； 没删除的至多一条（联动保证：异向是删旧建新，差额 0 是删），取不到就当没有。
   */
  Optional<Transaction> findByLedgerIdAndRelatedTransactionId(
      UUID ledgerId, UUID relatedTransactionId);

  /**
   * 这个账户上有没有交易（ACT-R01、ACT-R02：有没有交易决定币种和类型能不能改）： 转出或转入都算（“记到这个账户的交易”，转账是两个账户）， 含已删除但还没清除的——这些交易在
   * M5 可以恢复，恢复后币种必须还对得上（全局约束的“已删除的交易”一条）。
   */
  boolean existsByAccount(UUID ledgerId, UUID accountId);

  /** 这个账户上最早的一笔交易的日期：转出或转入都算，不含已删除的；没有交易时为空（FS-ACT-02：期初日期不能晚于它）。 */
  Optional<LocalDate> findEarliestTransactionDate(UUID ledgerId, UUID accountId);

  /**
   * 按账户汇总四类交易的合计（设计 1.3 节末尾；决策 02）：不含已删除的；每个账户的收入（{@code account_id}
   * 是它的收入合计）、支出、转出（转账的转出侧）、转入（转账的转入侧）四项，合计的是原币金额（BR-06“按币种各自计算”）。
   *
   * <p>结果里恰好是 {@code accountIds} 里问到的账户（一笔转账即使只有一个账户在里面，它在那个账户上的那一项也计入； 没有交易的账户四项全 0）——余额由
   * AccountBalanceDomainService 照 BR-06、BR-07 拼。空集合直接返回空映射，不发查询。
   */
  Map<UUID, TransactionSums> summarizeByAccount(UUID ledgerId, Collection<UUID> accountIds);

  /**
   * 这个用户在这个账本里最近记的一笔某类型的交易（决策 07，给记账表单的默认值）： 不含已删除的，按记账时间倒序、标识倒序取第一笔。 返回它引用的账户（转账是转出账户）和分类（转账没有分类）。
   */
  Optional<RecordedRefs> findLastRecorded(UUID ledgerId, UUID userId, TransactionType type);

  /**
   * 流水的查找（FS-TXN-05；F-003 设计 1.4 节）：按传入的条件（之间是“并且”、为空的项不筛）返回一页和合计。 不含已删除的；分类的条件是应用服务已经展开成含下级的集合（决策
   * 03）；账户的条件转出和转入都算； 合计是全部符合条件的结果（不是当前页）的本位币金额（决策 02），转账不计、没有符合条件的行时两个合计是 0.00。
   *
   * <p>排序固定是交易日期倒序、记账时间倒序、标识倒序（TXN-D06：日期和记账时间都相同时按标识兜底）， 翻页由 {@code page}（从 0 起）和 {@code pageSize}
   * 控制；总数和两个合计按同样的条件算（三条查询共用同一组条件，决策 01）。
   */
  TransactionSearchPage search(UUID ledgerId, TransactionFilter filter, int page, int pageSize);

  /**
   * 期初日期要挪到 {@code openingDate} 时受影响的交易（FS-ACT-02 异常第 1 条，ACT-I33 的口径）：
   * 记到这个账户（转出或转入都算）、不含已删除、交易日期早于 {@code openingDate} 的交易——期初日期挪过去之后它们会违反“交易日期不能早于期初日期”。
   * 按交易日期正序、同一天按标识正序取前 {@code limit} 条；{@code total} 是符合条件的总数（明细只列最早的几笔， 总 message 里要写明一共多少笔）。
   */
  TransactionPage findAffectedByOpeningDate(
      UUID ledgerId, UUID accountId, LocalDate openingDate, int limit);

  /**
   * 物理删除删除时间早于 {@code threshold} 的已删除交易（GR-18：删除满 30 天清除，清除任务用）： 没删除的行不动（它们的 {@code deleted_at}
   * 为空，条件自然不成立），边界是严格小于—— 删除时间正好等于 {@code threshold} 的那一行留下。按批删：这一批最多 {@code limit} 行，行按标识排序取，
   * 每一批删哪些是确定的；返回这一批删掉的行数（一批删了 0 行就是删完了）。
   */
  int deleteDeletedBefore(Instant threshold, int limit);

  /**
   * 把 {@code fromCategoryId} 名下的交易全部改归 {@code toCategoryId}（合并分类，F-003 设计 1.4 节；决策 05）：
   * 含已删除但还没清除的（条件里不过滤 {@code deletedAt}，F-002 遗留的“已删除的交易”一条），返回改了几笔。
   *
   * <p>批量更新（{@code @Modifying} 的 JPQL）绕过持久化上下文，所在事务的两侧都要守： 读侧——不要把 {@link Transaction}
   * 的聚合当成最新的来读，要最新值就从数据库再读，或者用返回的行数而不是聚合的字段（合并的编排 Task 6 会用到）； 写侧——不要在同一个事务里先改动并保存 {@link
   * Transaction} 的聚合再调批量更新：挂着的写要等提交时才刷出去（{@code @Modifying} 默认不先 flush）， 会把批量更新刚写的行又盖回去（按设计，
   * 合并和重算只经批量更新碰交易的行，所以不加 {@code flushAutomatically}）。
   */
  int recategorize(UUID ledgerId, UUID fromCategoryId, UUID toCategoryId);

  /**
   * 把 {@code categoryId} 名下交易的本金金额全部置成等于金额（改了分类的本金往来标记为真之后、合并到带标记的目标之后， F-003 设计 1.4 节；决策
   * 05）：含已删除但还没清除的，返回改了几笔。绕过持久化上下文的说明同 {@link #recategorize}。
   */
  int applyPrincipalAmount(UUID ledgerId, UUID categoryId);

  /**
   * 把 {@code categoryId} 名下交易的本金金额全部置成空（改了分类的本金往来标记为假之后、合并到不带标记的目标之后， F-003 设计 1.4 节；决策
   * 05）：含已删除但还没清除的，返回改了几笔。绕过持久化上下文的说明同 {@link #recategorize}。
   */
  int clearPrincipalAmount(UUID ledgerId, UUID categoryId);

  /**
   * 这个分类名下有没有交易（F-003；删除分类之前的核对，CAT_HAS_TRANSACTIONS）： 含已删除但还没清除的（先例 {@link
   * #existsByAccount}，全局约束的“已删除的交易”一条）。
   */
  boolean existsByCategory(UUID ledgerId, UUID categoryId);

  /**
   * 这个成员档案名下有没有交易（F-004；删除档案之前的核对，GR-19）： 含已删除但还没清除的（先例 {@link #existsByCategory}）。
   * 不带账本的标识：档案的标识在全部家庭里唯一。
   */
  boolean existsByMemberProfile(UUID memberProfileId);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：把这个账本下的交易全部物理删除， 含已删除但还没清除的（条件里不过滤 {@code
   * deletedAt}），返回删了几笔。
   *
   * <p>批量删除（{@code @Modifying} 的 JPQL）绕过持久化上下文，所在事务里不要把这个账本的 {@link Transaction} 的聚合当成最新的来读，说明同
   * {@link #recategorize}。
   */
  int deleteAllByLedgerId(UUID ledgerId);
}
