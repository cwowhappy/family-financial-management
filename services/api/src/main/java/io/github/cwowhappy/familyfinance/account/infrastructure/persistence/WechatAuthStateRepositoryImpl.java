package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.WechatAuthState;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthStateRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 微信授权状态仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：和 {@code VerificationCodeRepositoryImpl} 一样，按聚合是否保存过来区分 persist 和 merge。
 * 消费和清理各是一条更新语句 （设计 1.2.4、1.6 节），不加载聚合。事务的边界仍在应用层（代码规范 3.8）； 这里用编程式的事务模板只是为了在没有外层事务时
 * （编排层的回调）也能跑，有外层事务时加入它。
 */
@Repository
class WechatAuthStateRepositoryImpl implements WechatAuthStateRepository {

  private final JpaWechatAuthStates jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  WechatAuthStateRepositoryImpl(
      JpaWechatAuthStates jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public WechatAuthState save(WechatAuthState state) {
    return transactions.execute(status -> {
      if (state.isNew()) {
        entityManager.persist(state);
        return state;
      }
      return entityManager.merge(state);
    });
  }

  @Override
  public Optional<WechatAuthState> findByStateHash(byte[] stateHash) {
    Objects.requireNonNull(stateHash, "state 的散列不能为空");
    return jpa.findByStateHash(stateHash);
  }

  @Override
  public int consumeIfUsable(UUID id, Instant now) {
    return transactions.execute(status -> jpa.consumeIfUsable(id, now));
  }

  @Override
  public int deleteExpiredBefore(Instant threshold) {
    return transactions.execute(status -> jpa.deleteExpiredBefore(threshold));
  }
}
