package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.User;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaUsers extends JpaRepository<User, UUID> {

  Optional<User> findByUsername(String username);

  /** 方法名派生（设计 1.8 节）：绑定和找回的发码按盲索引查重。 */
  Optional<User> findByPhoneBlindIndex(String phoneBlindIndex);

  /** 方法名派生：微信回调核对“这个微信是否已被其它账号绑定”。 */
  Optional<User> findByWechatOpenid(String wechatOpenid);
}
