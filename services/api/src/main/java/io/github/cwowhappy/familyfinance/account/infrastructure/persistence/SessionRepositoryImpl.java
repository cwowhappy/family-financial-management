package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 会话仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以和 {@code UserRepositoryImpl} 一样，
 * 按聚合是否保存过来区分 persist 和 merge。顺延和清理各是一条更新语句（设计 1.2 节），不加载聚合。事务的边界仍在应用层（代码规范
 * 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class SessionRepositoryImpl implements SessionRepository {

  private static final Logger log = LoggerFactory.getLogger(SessionRepositoryImpl.class);

  private final JpaSessions jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  SessionRepositoryImpl(
      JpaSessions jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Session save(Session session) {
    return transactions.execute(status -> {
      if (session.isNew()) {
        entityManager.persist(session);
        return session;
      }
      return entityManager.merge(session);
    });
  }

  @Override
  public Optional<Session> findByTokenHash(byte[] tokenHash) {
    Objects.requireNonNull(tokenHash, "令牌的散列值不能为空");
    log.debug("按令牌的散列值查询 Session");
    return jpa.findByTokenHash(tokenHash);
  }

  @Override
  public List<Session> findUsableByUserId(UUID userId, Instant now) {
    log.debug("查询用户 {} 当前可用的 Session", userId);
    return jpa.findUsableByUserId(userId, now);
  }

  @Override
  public Optional<Session> findByIdAndUserId(UUID id, UUID userId) {
    log.debug("按标识和用户查询 Session：{}", id);
    return jpa.findByIdAndUserId(id, userId);
  }

  @Override
  public int revokeAllByUserId(UUID userId, Instant at) {
    return transactions.execute(status -> jpa.revokeAllByUserId(userId, at));
  }

  @Override
  public int revokeOthers(UUID userId, UUID keepSessionId, Instant at) {
    return transactions.execute(status -> jpa.revokeOthers(userId, keepSessionId, at));
  }

  @Override
  public int touch(UUID sessionId, Instant now) {
    // 满 1 分钟才写库（设计 1.2 节）：条件是 last_used_at 不晚于 now 减 1 分钟；过期时间推到 now 加 30 天
    return transactions.execute(status ->
        jpa.touch(sessionId, now, now.minus(Session.EXTEND_INTERVAL), now.plus(Session.LIFETIME)));
  }

  @Override
  public int deleteEndedBefore(Instant threshold) {
    return transactions.execute(status -> jpa.deleteEndedBefore(threshold));
  }
}
