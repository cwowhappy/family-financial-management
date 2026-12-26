package io.github.cwowhappy.familyfinance.account.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 会话的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface SessionRepository {

  /**
   * 保存聚合：没保存过的插入，已经保存过的更新。
   *
   * <p>返回受管实例。更新时返回的是受管副本而不是传入的实例，调用方后续的修改应基于返回值继续。
   */
  Session save(Session session);

  /** 按令牌的散列值查询：登录时拿着 Cookie 里的令牌找会话（安全设计 3.1 第 3 条）。 */
  Optional<Session> findByTokenHash(byte[] tokenHash);

  /** 用户当前可用的会话：没撤销且没过期，按最近使用时间倒序（设置页的会话列表，设计 2.2 节）。 */
  List<Session> findUsableByUserId(UUID userId, Instant now);

  /** 用户自己的会话：结束指定的会话之前用它确认归属（设计 2.2 节）。 */
  Optional<Session> findByIdAndUserId(UUID id, UUID userId);

  /**
   * 撤销用户的全部会话：重置密码之后所有会话失效（安全设计 3.1 第 4 条）。
   *
   * <p>已经撤销的会话保持原来的撤销时间，返回值只计这次新撤销的行数。这是一条更新语句：在同一个事务里先加载了聚合再执行它时， 持久化上下文里还是旧的快照，要重新读取或按需清除。
   */
  int revokeAllByUserId(UUID userId, Instant at);

  /**
   * 撤销用户除指定会话之外的其它会话：修改密码之后当前会话保持有效（安全设计 3.1 第 4 条）。
   *
   * <p>已经撤销的会话保持原来的撤销时间，返回值只计这次新撤销的行数。这是一条更新语句：在同一个事务里先加载了聚合再执行它时， 持久化上下文里还是旧的快照，要重新读取或按需清除。
   */
  int revokeOthers(UUID userId, UUID keepSessionId, Instant at);

  /**
   * 顺延会话：一条更新语句把最近使用时间改成 now、过期时间改成 now 加 30 天，条件是距最近使用满 1 分钟（设计 1.2 节）。 返回更新的行数：不满 1 分钟就是 0。
   *
   * <p>这是一条更新语句：在同一个事务里先加载了聚合再执行它时，持久化上下文里还是旧的快照，要重新读取或按需清除。
   */
  int touch(UUID sessionId, Instant now);

  /** 删除已经结束的会话：过期时间或撤销时间早于阈值的（清理，安全设计 3.1 第 4 条）。返回删除的行数。 */
  int deleteEndedBefore(Instant threshold);
}
