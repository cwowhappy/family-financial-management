package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 用户仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(User)} 按聚合自己的“是否已保存”标记区分 persist 和
 * merge。事务的边界仍在应用层（代码规范 3.8）；这里用编程式的事务模板 只是为了在没有外层事务时（集成测试、运维脚本）和 Spring Data 自己的 save
 * 一样能跑，有外层事务时加入它。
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
      } else {
        entityManager.merge(user);
      }
      // 写出（flush）放在 save 的调用点：撞唯一约束（用户名、手机号的盲索引、微信的标识）的违例在调用处
      // 冒出来，落库的应用服务才接得住、翻译成业务异常（设计 1.6 节的并发兜底；违例若拖到提交才冒，
      // 同一个方法里紧跟在保存之后的捕获就够不着了）。同一个事务里提前写出不影响原子性，之后的失败照旧整体回滚。
      entityManager.flush();
      return user;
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

  @Override
  public Optional<User> findByPhoneBlindIndex(String phoneBlindIndex) {
    // 盲索引是 HMAC 的十六进制串，不是敏感明文，可以进调试日志
    log.debug("按手机号盲索引查询 User");
    return jpa.findByPhoneBlindIndex(phoneBlindIndex);
  }

  @Override
  public Optional<User> findByWechatOpenid(String openid) {
    log.debug("按微信标识查询 User");
    return jpa.findByWechatOpenid(openid);
  }

  @Override
  public List<User> findByIds(Collection<UUID> ids) {
    log.debug("按标识批量查询 User：{} 个", ids.size());
    return jpa.findAllById(ids);
  }
}
