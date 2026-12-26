package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelection;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelectionRepository;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 用户当前选中的账本的仓储实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，而 merge 会丢掉聚合里瞬态的时钟字段， 所以 {@link
 * #save(LedgerSelection)} 按聚合是否保存过来区分 persist 和 merge。 事务的边界仍在应用层（代码规范
 * 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本） 也能跑，有外层事务时加入它。
 */
@Repository
class LedgerSelectionRepositoryImpl implements LedgerSelectionRepository {

  private static final Logger log = LoggerFactory.getLogger(LedgerSelectionRepositoryImpl.class);

  private final JpaLedgerSelections jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  LedgerSelectionRepositoryImpl(
      JpaLedgerSelections jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public LedgerSelection save(LedgerSelection selection) {
    return transactions.execute(status -> {
      if (selection.isNew()) {
        entityManager.persist(selection);
        return selection;
      }
      return entityManager.merge(selection);
    });
  }

  @Override
  public Optional<LedgerSelection> findByUserId(UUID userId) {
    log.debug("查询用户 {} 记下的账本选择", userId);
    return jpa.findByUserId(userId);
  }
}
