package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 资金账户仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以 {@link #save(Account)} 按聚合是否保存过来区分
 * persist 和 merge。 事务的边界在应用层（代码规范 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class AccountRepositoryImpl implements AccountRepository {

  private final JpaAccounts jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  AccountRepositoryImpl(
      JpaAccounts jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Account save(Account account) {
    return transactions.execute(
        status -> account.isNew() ? persist(account) : entityManager.merge(account));
  }

  @Override
  public Optional<Account> findById(UUID ledgerId, UUID accountId) {
    return jpa.findByIdAndLedgerId(accountId, ledgerId);
  }

  @Override
  public List<Account> findAllByLedgerId(UUID ledgerId, boolean includeArchived) {
    if (includeArchived) {
      return jpa.findByLedgerIdOrderBySortOrderAscCreatedAtAsc(ledgerId);
    }
    return jpa.findByLedgerIdAndStatusOrderBySortOrderAscCreatedAtAsc(
        ledgerId, AccountStatus.ACTIVE);
  }

  /** 插入并返回受管实例。 */
  private Account persist(Account account) {
    entityManager.persist(account);
    return account;
  }
}
