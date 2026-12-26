package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 用户仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，而 merge 会丢掉聚合里瞬态的时钟字段， 所以 {@link
 * #save(User)} 按聚合是否保存过来区分 persist 和 merge。事务的边界仍在应用层（代码规范 3.8）；这里用编程式的事务模板
 * 只是为了在没有外层事务时（集成测试、运维脚本）和 Spring Data 自己的 save 一样能跑，有外层事务时加入它。
 */
@Repository
class UserRepositoryImpl implements UserRepository {

  private static final Logger log = LoggerFactory.getLogger(UserRepositoryImpl.class);

  private final JpaUsers jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  UserRepositoryImpl(JpaUsers jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public User save(User user) {
    return transactions.execute(status -> {
      if (user.isNew()) {
        entityManager.persist(user);
        return user;
      }
      return entityManager.merge(user);
    });
  }

  @Override
  public Optional<User> findById(UUID id) {
    log.debug("按标识查询 User：{}", id);
    return jpa.findById(id);
  }

  @Override
  public Optional<User> findByUsername(Username username) {
    // 用户名是登录的账号，不写进日志（CLAUDE.md）
    return jpa.findByUsername(username.value());
  }
}
