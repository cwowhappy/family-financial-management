package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Optional;
import java.util.UUID;

/** 用户的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface UserRepository {

  /**
   * 保存聚合：没保存过的插入，已经保存过的更新。
   *
   * <p>返回受管实例。更新时返回的是受管副本而不是传入的实例，调用方后续的修改应基于返回值继续。
   */
  User save(User user);

  Optional<User> findById(UUID id);

  /** 用户名在库里统一是小写，按小写后的值查询即是不区分大小写。 */
  Optional<User> findByUsername(Username username);
}
