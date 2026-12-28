package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TagRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 按账本清数据的应用服务（F-004 设计 1.5、3.3 节；决策 06）：解散家庭时由 {@code family} 的应用服务在同一个事务里调，
 * 把一个账本下的交易（含已删除还没清除的）、账户、分类、标签全部物理删除， 返回删除的交易数。
 *
 * <p>删除按外键要求的次序：交易 → 账户 → 分类 → 标签（设计 3.3 节）——交易的复合外键引用账户和分类，
 * 先删交易才不会留下悬空的引用。四个批量删除各自绕过持久化上下文（仓储接口上的注释写全了）， 这个事务里不要把任何聚合当成最新的来读；次序不对时会撞外键失败。分类的自引用外键（{@code
 * parent_id}） 在同一条删除语句里父子一起删，PostgreSQL 在语句结束时核对，不会拦。
 */
@Service
public class LedgerDataPurgeService {

  private final TransactionRepository transactions;

  private final AccountRepository accounts;

  private final CategoryRepository categories;

  private final TagRepository tags;

  public LedgerDataPurgeService(
      TransactionRepository transactions,
      AccountRepository accounts,
      CategoryRepository categories,
      TagRepository tags) {
    this.transactions = transactions;
    this.accounts = accounts;
    this.categories = categories;
    this.tags = tags;
  }

  /**
   * 删除一个账本下的全部数据：交易（含已删除还没清除的）、账户、分类、标签。按外键要求的次序。返回删除的交易数。
   *
   * @param ledgerId 归属的账本，从解散家庭的编排里传进来（设计 3.3 节：账本本身的状态由 {@code ledger} 模块改，这里只删数据）
   */
  @Transactional
  public int purge(UUID ledgerId) {
    Objects.requireNonNull(ledgerId, "账本的标识不能为空");
    int deletedTransactions = transactions.deleteAllByLedgerId(ledgerId);
    accounts.deleteAllByLedgerId(ledgerId);
    categories.deleteAllByLedgerId(ledgerId);
    tags.deleteAllByLedgerId(ledgerId);
    return deletedTransactions;
  }

  /** 名下有没有交易引用这个成员档案，含已删除还没清除的（删除档案之前的核对，GR-19）。 */
  @Transactional(readOnly = true)
  public boolean memberProfileInUse(UUID memberProfileId) {
    return transactions.existsByMemberProfile(memberProfileId);
  }
}
