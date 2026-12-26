package io.github.cwowhappy.familyfinance.account.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * 登录失败计数的端口：输入的用户名不存在时，失败的计数放在这张表里（决策 02）。
 *
 * <p>规则和 {@code User#recordLoginFailure} 的相同（设计 1.2 节）：连续失败到第 5 次锁定 15 分钟，锁定期里的失败不延长。这样输入了
 * 不存在的用户名时，响应和真实账号被锁定时一样。有状态的实现在基础设施层（代码规范 3.7 第 8 条要求领域服务无状态）。
 */
public interface LoginFailureGateway {

  /** 记一次登录失败：连续失败到第 5 次锁定 15 分钟（FS-ACC-01 异常第 5 条）。 */
  void recordFailure(String username, Instant now);

  /** 是否在锁定期内（FS-ACC-01 异常第 5 条）。 */
  boolean isLocked(String username, Instant now);

  /** 锁定的剩余时长：锁定期里是到解锁还剩的时长，没锁定（或已解锁）时是零（设计 1.2 节）。 */
  Duration remainingLock(String username, Instant now);
}
