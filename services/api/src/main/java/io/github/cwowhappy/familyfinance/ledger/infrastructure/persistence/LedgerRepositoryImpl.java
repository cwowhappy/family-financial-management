package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账本仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(Ledger)} 按聚合自己的“是否已保存”标记区分 persist 和
 * merge； 启用的币种随聚合级联保存（{@code EnabledCurrency} 的从表行）。 事务的边界仍在应用层（代码规范
 * 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class LedgerRepositoryImpl implements LedgerRepository {

  private static final Logger log = LoggerFactory.getLogger(LedgerRepositoryImpl.class);

  private final JpaLedgers jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  LedgerRepositoryImpl(
      JpaLedgers jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Ledger save(Ledger ledger) {
    return transactions.execute(status -> {
      if (ledger.isNew()) {
        entityManager.persist(ledger);
        return ledger;
      }
      return entityManager.merge(ledger);
    });
  }

  @Override
  public Optional<Ledger> findById(UUID id) {
    log.debug("按标识查询 Ledger：{}", id);
    return jpa.findById(id);
  }

  @Override
  public List<Ledger> findByOwnerUserId(UUID ownerUserId) {
    log.debug("查询用户 {} 的账本", ownerUserId);
    return jpa.findByOwnerUserIdAndStatus(ownerUserId, LedgerStatus.ACTIVE);
  }

  @Override
  public Optional<Ledger> findByFamilyId(UUID familyId) {
    log.debug("查询家庭 {} 的账本", familyId);
    return jpa.findByFamilyIdAndStatus(familyId, LedgerStatus.ACTIVE).stream().findFirst();
  }

  @Override
  public Optional<Ledger> findForUpdate(UUID id) {
    // 不在这里包事务：@Lock 要在事务里才生效，锁在事务结束才放开，自己开一个短事务查完锁就没了。
    // 事务的边界在应用服务的公开方法上（设计 1.6 节），有外层事务时这里照调即得
    return jpa.findByIdForUpdate(id);
  }

  @Override
  public List<Ledger> findAllActive() {
    log.debug("查询全部状态正常的账本（启用的币种跟着回来）");
    return jpa.findAllByStatusFetchingCurrencies(LedgerStatus.ACTIVE);
  }
}
