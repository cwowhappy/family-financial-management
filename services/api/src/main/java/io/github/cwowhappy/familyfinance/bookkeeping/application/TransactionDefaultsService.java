package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse.CategoryDefaults;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse.TransferDefaults;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.RecordedRefs;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.family.application.MemberProfileAccess;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 记账的默认值（设计 2.2 节的 {@code GET /transaction-defaults}）：记一笔表单的账户和分类的默认选项。
 *
 * <p>“上次使用”不落库（决策 07、02）：从最近一笔同类交易推导（{@code findLastRecorded}， 不含已删除的，按记账时间倒序、标识倒序）。推导的结果要还能用才给
 * （FS-TXN-01 输入字段：默认值是上次使用，可选范围是本账本里状态正常的现金账户）： 上次使用的账户已归档、不再是现金账户，或者还没有记录时，账户退到排序最前的正常现金账户
 * （信用卡不算），分类是 null；没有可用的现金账户时账户也是 null。 上次使用的分类已经不在（被隐藏、合并，F-003 才触发得到）时分类是 null，账户照旧取上次使用的。
 * 三个类型各算各的。顶层还带默认的成员档案（F-004 设计 2.4 节）：家庭账本里是本人绑定的档案（经 {@code family} 的 {@link
 * MemberProfileAccess}），个人账本里是 null，三个类型共用。
 */
@Service
public class TransactionDefaultsService {

  private final AccountRepository accounts;

  private final TransactionRepository transactions;

  private final CategoryRepository categories;

  private final LedgerAccessService ledgerAccess;

  /** 家庭模块的成员档案查询（F-004 设计 1.5 节）：取本人绑定的档案作为默认的成员。 */
  private final MemberProfileAccess memberProfiles;

  public TransactionDefaultsService(
      AccountRepository accounts,
      TransactionRepository transactions,
      CategoryRepository categories,
      LedgerAccessService ledgerAccess,
      MemberProfileAccess memberProfiles) {
    this.accounts = accounts;
    this.transactions = transactions;
    this.categories = categories;
    this.ledgerAccess = ledgerAccess;
    this.memberProfiles = memberProfiles;
  }

  /**
   * 当前的默认值：支出、收入各取最近一笔同类交易，转账取最近一笔的转出账户。
   *
   * @param userId 当前的用户（Controller 从会话里取；家庭账本里按用户区分，决策 07）
   * @param ledgerId 归属的账本，从路径里取
   * @return 三个类型各自的默认项
   */
  @Transactional(readOnly = true)
  public TransactionDefaultsResponse current(UUID userId, UUID ledgerId) {
    ledgerAccess.requireRead(userId, ledgerId);
    List<Category> activeCategories =
        categories.findAllByLedgerIdAndStatus(ledgerId, CategoryStatus.ACTIVE);
    // 默认的成员（F-004 设计 2.4 节）：家庭账本里是本人绑定的档案，个人账本里是 null，三个类型共用
    UUID memberProfileId = memberProfiles.boundProfileId(ledgerId, userId).orElse(null);
    return new TransactionDefaultsResponse(
        memberProfileId,
        defaultsOf(userId, ledgerId, TransactionType.EXPENSE, activeCategories),
        defaultsOf(userId, ledgerId, TransactionType.INCOME, activeCategories),
        // 转账和另外两个类型走同一个 defaultsOf 只是复用“最近一笔 + 退路”的编排：转账的分类本来就是 null
        // （findLastRecorded 对转账给出的 RecordedRefs.categoryId 是 null，activeCategoryId 对 null 立即短路），
        // 下面取 accountId、丢弃分类不会多查任何东西
        new TransferDefaults(
            defaultsOf(userId, ledgerId, TransactionType.TRANSFER, activeCategories).accountId()));
  }

  /** 一个类型的默认项（TXN-I55 到 TXN-I58a）：先取最近一笔，账户还能用就照它给（分类还要还在）； 不能用或没有记录时账户退到排序最前的正常现金账户、分类是 null。 */
  private CategoryDefaults defaultsOf(
      UUID userId, UUID ledgerId, TransactionType type, List<Category> activeCategories) {
    Optional<RecordedRefs> lastRecorded = transactions.findLastRecorded(ledgerId, userId, type);
    if (lastRecorded.isPresent() && usable(lastRecorded.get().accountId(), ledgerId)) {
      return new CategoryDefaults(
          lastRecorded.get().accountId(), activeCategoryId(lastRecorded.get(), activeCategories));
    }
    return new CategoryDefaults(firstActiveCashAccountId(ledgerId), null);
  }

  /** 上次使用的账户现在能不能用（FS-TXN-01 可选范围）：在这一账本里、状态正常、还是现金账户。 账本里一定查得到（复合外键），查不到就是它已经不属于这个账本。 */
  private boolean usable(UUID accountId, UUID ledgerId) {
    return accounts
        .findById(ledgerId, accountId)
        .filter(account -> account.isActive() && account.isCash())
        .isPresent();
  }

  /** 上次使用的分类还在不在（只在还能用的时候问）：不在这个账本没有隐藏的分类里（被隐藏、合并， F-003 才触发得到）就是不在了，给 null。 */
  private UUID activeCategoryId(RecordedRefs refs, List<Category> activeCategories) {
    UUID categoryId = refs.categoryId();
    if (categoryId == null) {
      return null;
    }
    return activeCategories.stream().anyMatch(category -> category.getId().equals(categoryId))
        ? categoryId
        : null;
  }

  /** 排序最前的正常现金账户（信用卡不算，FS-TXN-01）：仓储按 sort_order、created_at 排，不含已归档的。 */
  private UUID firstActiveCashAccountId(UUID ledgerId) {
    return accounts.findAllByLedgerId(ledgerId, false).stream()
        .filter(Account::isCash)
        .findFirst()
        .map(Account::getId)
        .orElse(null);
  }
}
