package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Collection;
import java.util.List;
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

  /** 按一批标识读用户：标识对应用户不存在的就不在结果里，返回的次序不做保证。 */
  List<User> findByIds(Collection<UUID> ids);

  /**
   * 按手机号的盲索引查用户（F-006 设计 2.2 节）：绑定和找回的发码按它查重“号码是否已被别的账号绑定”。 索引对 E.164 的规范形式恒等（决策
   * 06），查重和唯一约束用的是同一个值。
   */
  Optional<User> findByPhoneBlindIndex(String phoneBlindIndex);

  /** 按微信的标识查用户（F-006 设计 2.2 节）：微信回调时核对“这个微信是否已被其它账号绑定”（Task 4）。 */
  Optional<User> findByWechatOpenid(String openid);
}
