package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Optional;
import java.util.UUID;

/** 用户的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface UserRepository {

  User save(User user);

  Optional<User> findById(UUID id);

  /** 用户名在库里统一是小写，按小写后的值查询即是不区分大小写。 */
  Optional<User> findByUsername(Username username);
}
