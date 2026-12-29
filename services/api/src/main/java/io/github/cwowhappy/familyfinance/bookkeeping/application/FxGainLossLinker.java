package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.FxSettlementDomainService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 汇兑损益行的联动（F-005 决策 06；设计 1.4.5 节；GR-20）：跨币种转账的增删改在同一个事务里落它名下的损益行—— 差额 = 转入腿本位币金额 − 转出腿本位币金额
 * （差额的算法在 {@link FxSettlementDomainService}），落库的规则是： 原来没有而差额不是 0 就建、有且同向就改、方向变了删旧建新（{@code
 * Transaction.change} 不让改类型）、差额变 0 就逻辑删。 删除转账时把名下还没删除的损益行一起逻辑删。
 *
 * <p>它不加 {@code @Transactional}（F-005 补充说明第 10 条）：三个入口（记一笔、编辑、删除）的外层事务已经开着， 在外层事务里跑；模块边界不变（仍在
 * {@code bookkeeping.application} 内）。 要锁的行由它经仓储锁，次序不变：先账户（{@code TransactionService} 已锁）、后分类——
 * {@link #lockTargetCategory} 在保存任何一行之前被调，转账没有用户选的分类，这一次 {@code findAllForUpdate} 只有它一个标识；
 * 查不到（被合并或删除了）是空， {@link #apply} 在锁之后经 {@link PresetCategoryLocator#createFromTemplate} 补建。损益行不过
 * {@code policy.checkForRecord}（分类可能隐藏： 系统代建的行不受“分类要状态正常”那条限制），金额按本位币的小数位构造保证。
 *
 * <p>并发的两次补建撞唯一索引时后一个请求是 500（事务整体回滚，客户端重试自愈）：窗口是“预置分类被物理删除之后、 同一个账本的两笔跨币种转账并发地补建它”，很窄，M1 不处理（照
 * {@link PresetCategoryLocator} 类注释的口径）。
 */
@Component
public class FxGainLossLinker {

  private final TransactionRepository transactions;

  private final CategoryRepository categories;

  /** 系统代建的行按预置行找分类（F-005 决策 18）：收益、损失各找各的。 */
  private final PresetCategoryLocator presetCategories;

  private final UuidV7Generator idGenerator;

  public FxGainLossLinker(
      TransactionRepository transactions,
      CategoryRepository categories,
      PresetCategoryLocator presetCategories,
      UuidV7Generator idGenerator) {
    this.transactions = transactions;
    this.categories = categories;
    this.presetCategories = presetCategories;
    this.idGenerator = idGenerator;
  }

  /**
   * 保存转账行之前调：差额的目标状态不是空时，找到目标方向的分类并锁住（先账户、后分类的次序照旧）。 返回锁到的分类；查不到是空（{@link #apply} 在锁之后补建）， 差额为 0
   * 也是空（不生成损益行，没什么可锁）。
   *
   * @param ledgerId 归属的账本
   * @param toLegBase 转入腿的本位币金额
   * @param fromLegBase 转出腿的本位币金额
   */
  public Optional<Category> lockTargetCategory(UUID ledgerId, Money toLegBase, Money fromLegBase) {
    return FxSettlementDomainService.settle(toLegBase, fromLegBase)
        .flatMap(target ->
            presetCategories
                .find(
                    ledgerId,
                    templateIdOf(target.type()),
                    categoryTypeOf(target.type()),
                    nameOf(target.type()))
                .map(category -> {
                  categories.findAllForUpdate(ledgerId, List.of(category.getId()));
                  return category;
                }));
  }

  /**
   * 保存转账行（或改完转账行）之后调：按差额的目标状态落损益行（建、改、删旧建新、删）。
   *
   * @param ledgerId 归属的账本
   * @param transferId 转账行的标识
   * @param toLegBase 转入腿的本位币金额
   * @param fromLegBase 转出腿的本位币金额
   * @param lockedTargetCategory {@link #lockTargetCategory} 锁到的目标分类（差额为 0 或查不到时是空）
   * @param toAccountId 转账的转入账户（损益行挂在它名下，设计 1.4.5 节）
   * @param memberProfileId 转账记的成员档案（原样带过，家庭账本里损益行跟着转账记成员）
   * @param transactionDate 转账的交易日期（损益行的日期随引发它的转账）
   * @param baseCurrencyDecimals 账本本位币的小数位
   * @param userId 删除人（差额变 0 或方向变了要逻辑删旧行时记它；建行时 createdBy 是空——系统生成）
   * @param now 当前的时刻
   */
  public void apply(
      UUID ledgerId,
      UUID transferId,
      Money toLegBase,
      Money fromLegBase,
      Optional<Category> lockedTargetCategory,
      UUID toAccountId,
      UUID memberProfileId,
      LocalDate transactionDate,
      int baseCurrencyDecimals,
      UUID userId,
      Instant now) {
    Optional<FxSettlementDomainService.FxSettlement> target =
        FxSettlementDomainService.settle(toLegBase, fromLegBase);
    Transaction existing =
        transactions.findByLedgerIdAndRelatedTransactionId(ledgerId, transferId).orElse(null);
    if (target.isEmpty()) {
      // 差额 0：有就逻辑删，没有就什么都不做（TRF-I01、TRF-I09 ④）
      if (existing != null) {
        existing.delete(now, userId);
        transactions.save(existing);
      }
      return;
    }
    if (existing == null) {
      // 原来没有而差额不是 0 就建（TRF-I02、TRF-I09 ②）
      transactions.save(
          buildRow(
              ledgerId,
              target.get(),
              toLegBase.currency(),
              lockedTargetCategory,
              toAccountId,
              transferId,
              memberProfileId,
              transactionDate,
              baseCurrencyDecimals,
              now));
      return;
    }
    if (existing.getType() == target.get().type()) {
      // 同向：金额变了才改金额；账户、日期、成员跟着转账走——设计 1.4.5 节的不变量是“损益行挂在转账当前的
      // 转入账户名下、日期随引发它的转账”，转账换了转入账户或改了日期时即使金额不变也要跟着改（评审修复 2 的用例钉住）
      if (existing.getAmount().amount().compareTo(target.get().amount()) != 0
          || !existing.getAccountId().equals(toAccountId)
          || !existing.getTransactionDate().equals(transactionDate)
          || !Objects.equals(existing.getMemberProfileId().orElse(null), memberProfileId)) {
        existing.change(
            existing.getType(),
            new Money(target.get().amount(), toLegBase.currency()),
            BigDecimal.ONE,
            existing.getExchangeRateSource(),
            null,
            null,
            baseCurrencyDecimals,
            transactionDate,
            toAccountId,
            null,
            null,
            null,
            null,
            null,
            existing.getCategoryId().orElseThrow(() -> new IllegalStateException("汇兑损益行没有分类：数据异常")),
            lockedTargetCategory.map(Category::isPrincipalFlow).orElse(false),
            memberProfileId,
            null,
            now);
        transactions.save(existing);
      }
      return;
    }
    // 方向变了：Transaction.change 不让改类型（TXN_TYPE_IMMUTABLE），删旧建新（更正 6；TRF-I09 ③）
    existing.delete(now, userId);
    transactions.save(existing);
    transactions.save(
        buildRow(
            ledgerId,
            target.get(),
            toLegBase.currency(),
            lockedTargetCategory,
            toAccountId,
            transferId,
            memberProfileId,
            transactionDate,
            baseCurrencyDecimals,
            now));
  }

  /**
   * 删除转账时调：把它名下还没删除的损益行一起逻辑删（GR-20；TRF-I10）。没有损益行（差额为 0 的转账）什么都不做。
   *
   * @param ledgerId 归属的账本
   * @param transferId 转账行的标识
   * @param userId 删除人
   * @param now 当前的时刻
   */
  public void deleteLinked(UUID ledgerId, UUID transferId, UUID userId, Instant now) {
    transactions
        .findByLedgerIdAndRelatedTransactionId(ledgerId, transferId)
        .ifPresent(row -> {
          row.delete(now, userId);
          transactions.save(row);
        });
  }

  /**
   * 建一行损益：币种是账本的本位币（两腿的本位币金额的币种）、{@code createdBy} 空（系统生成）、不过策略检查（分类可能隐藏）。 分类查不到时在这里按预置行补建——
   * 并发的两次补建撞唯一索引时后一个请求 500（事务整体回滚、重试自愈），窗口见类注释。
   */
  private Transaction buildRow(
      UUID ledgerId,
      FxSettlementDomainService.FxSettlement target,
      String baseCurrency,
      Optional<Category> lockedTargetCategory,
      UUID toAccountId,
      UUID transferId,
      UUID memberProfileId,
      LocalDate transactionDate,
      int baseCurrencyDecimals,
      Instant now) {
    Category category =
        lockedTargetCategory.orElseGet(
            () -> presetCategories.createFromTemplate(ledgerId, templateIdOf(target.type()), now));
    return Transaction.recordExchangeGainLoss(
        idGenerator.next(),
        ledgerId,
        target.type(),
        new Money(target.amount(), baseCurrency),
        transactionDate,
        baseCurrencyDecimals,
        category.getId(),
        toAccountId,
        transferId,
        memberProfileId,
        now);
  }

  /** 收益（收入）落“汇兑收益”的预置行，损失（支出）落“汇兑损失”的（设计 1.4.2 节）。 */
  private static UUID templateIdOf(TransactionType type) {
    return type == TransactionType.INCOME
        ? PresetCategoryLocator.EXCHANGE_GAIN_TEMPLATE_ID
        : PresetCategoryLocator.EXCHANGE_LOSS_TEMPLATE_ID;
  }

  /** 分类的类型和交易的类型一致（收益是收入类、损失是支出类）。 */
  private static CategoryType categoryTypeOf(TransactionType type) {
    return type == TransactionType.INCOME ? CategoryType.INCOME : CategoryType.EXPENSE;
  }

  /** 按名字兜底的老账本用（回填之前就改了名的，决策 18）。 */
  private static String nameOf(TransactionType type) {
    return type == TransactionType.INCOME ? "汇兑收益" : "汇兑损失";
  }
}
