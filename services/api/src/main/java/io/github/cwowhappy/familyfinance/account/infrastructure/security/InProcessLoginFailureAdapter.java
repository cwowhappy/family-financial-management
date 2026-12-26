package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import io.github.cwowhappy.familyfinance.account.domain.LoginFailureGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 登录失败计数表的进程内实现：只记输入的用户名不存在的那些失败（决策 02）。领域层不加 Spring 的注解，端口由 {@code config/AccountConfig}
 * 装配（全局约束的分层一节）。
 *
 * <p>规则和 {@link User#recordLoginFailure} 相同（设计 1.2 节）：连续失败到第 5 次锁定 15 分钟，锁定期里的失败不延长，
 * 锁过期之后的第一次失败重新锁定。表最多 {@value #MAX_TRACKED_USERNAMES} 个用户名，满了淘汰最早写入的，表的大小不随攻击增长。进程重启就清空：计数本来只服务于
 * “输入了不存在的用户名”时的响应，和真实账号的锁定互不影响。
 */
public class InProcessLoginFailureAdapter implements LoginFailureGateway {

  /** 表的上限：最多记这么多个用户名（决策 02）。 */
  static final int MAX_TRACKED_USERNAMES = 10_000;

  /** 一个用户名的计数和锁定时间。 */
  private static final class Attempts {

    private int count;

    private Instant lockedUntil;
  }

  /** 插入序的表：最早写入的用户名在最前面，淘汰时先删它。全部访问都包在监视器里。 */
  private final Map<String, Attempts> failures = new LinkedHashMap<>();

  @Override
  public void recordFailure(String username, Instant now) {
    Objects.requireNonNull(username, "用户名不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    synchronized (failures) {
      Attempts attempts = failures.computeIfAbsent(username, key -> new Attempts());
      attempts.count++;
      boolean inLockPeriod = attempts.lockedUntil != null && now.isBefore(attempts.lockedUntil);
      // 达到 5 次锁定；超过 5 次（锁过期后的第一次失败）重新锁定；锁定期里的失败照旧不延长
      if (attempts.count == User.MAX_FAILED_ATTEMPTS
          || (attempts.count > User.MAX_FAILED_ATTEMPTS && !inLockPeriod)) {
        attempts.lockedUntil = now.plus(User.LOCK_DURATION);
      }
      if (failures.size() > MAX_TRACKED_USERNAMES) {
        evictOldest();
      }
    }
  }

  @Override
  public boolean isLocked(String username, Instant now) {
    Objects.requireNonNull(username, "用户名不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    synchronized (failures) {
      Attempts attempts = failures.get(username);
      return attempts != null && attempts.lockedUntil != null && now.isBefore(attempts.lockedUntil);
    }
  }

  @Override
  public Duration remainingLock(String username, Instant now) {
    Objects.requireNonNull(username, "用户名不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    synchronized (failures) {
      Attempts attempts = failures.get(username);
      if (attempts == null || attempts.lockedUntil == null || !now.isBefore(attempts.lockedUntil)) {
        return Duration.ZERO;
      }
      return Duration.between(now, attempts.lockedUntil);
    }
  }

  /** 淘汰最早写入的用户名（决策 02）：插入序的表，第一个键就是它。 */
  private void evictOldest() {
    Iterator<String> usernames = failures.keySet().iterator();
    usernames.next();
    usernames.remove();
  }
}
