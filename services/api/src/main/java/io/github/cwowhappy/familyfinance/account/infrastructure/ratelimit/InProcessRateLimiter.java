package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 进程内的固定窗口限流器（设计 5.2 节，安全设计第 11 章）：窗口从某个客户端地址的第一次请求起算，窗口内的请求超过上限就拒绝，过了窗口重新计数。
 * 它是接口边上的技术设施，领域层和应用层都不知道它；服务只有一个实例，先用进程内的实现（安全设计第 11 章第 1 条）。
 *
 * <p>注册和登录各用一个限流器实例，“地址加接口”的键就落在各自的实例里。表最多 {@link #MAX_TRACKED_ADDRESSES}
 * 个地址，满了淘汰最久没用的，窗口过期的键在被访问时清掉，表的大小不随攻击增长。进程重启就清空。过滤器会被并发调用，全部访问都包在监视器里。
 */
public final class InProcessRateLimiter {

  /** 表的上限：最多记这么多个客户端地址（设计 5.2 节），满了淘汰最久没用的。 */
  public static final int MAX_TRACKED_ADDRESSES = 10_000;

  /** 一个地址的窗口：什么时候到期，窗口内已经来了多少个请求。 */
  private static final class Window {

    private Instant expiresAt;

    private int count;

    private Window(Instant startedAt, Duration window) {
      this.expiresAt = startedAt.plus(window);
      this.count = 1;
    }

    /** 窗口过期后从这个请求重新起算。 */
    private void restart(Instant startedAt, Duration window) {
      this.expiresAt = startedAt.plus(window);
      this.count = 1;
    }

    private boolean isActiveAt(Instant now) {
      return now.isBefore(this.expiresAt);
    }
  }

  /** 访问序的表：最久没用的地址在最前面，淘汰时先删它。 */
  private final Map<String, Window> windows = new LinkedHashMap<>(16, 0.75f, true);

  private final int maxPerWindow;

  private final Duration window;

  private final Clock clock;

  private final int maxKeys;

  public InProcessRateLimiter(int maxPerWindow, Duration window, Clock clock, int maxKeys) {
    // 上限配成 0 或负数时绑定不会报错，但限流会静默地什么都不限，构造器自己负责
    if (maxPerWindow < 1) {
      throw new IllegalArgumentException("窗口内允许的请求数 maxPerWindow 不能小于 1：" + maxPerWindow);
    }
    if (maxKeys < 1) {
      throw new IllegalArgumentException("记录的地址数上限 maxKeys 不能小于 1：" + maxKeys);
    }
    this.maxPerWindow = maxPerWindow;
    this.window = Objects.requireNonNull(window, "窗口时长不能为空");
    this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    this.maxKeys = maxKeys;
  }

  /** 这个地址的这个请求是否放行：窗口内没到上限就放行并计数，窗口过期了重新起算。 */
  public boolean tryAcquire(String clientAddress) {
    Objects.requireNonNull(clientAddress, "客户端地址不能为空");
    Instant now = clock.instant();
    synchronized (windows) {
      Window window = windows.get(clientAddress);
      if (window == null) {
        windows.put(clientAddress, new Window(now, this.window));
        if (windows.size() > maxKeys) {
          evictLeastRecentlyUsed();
        }
        return true;
      }
      if (!window.isActiveAt(now)) {
        // 窗口过期的键清掉：窗口从这个请求重新起算
        window.restart(now, this.window);
        return true;
      }
      window.count++;
      return window.count <= maxPerWindow;
    }
  }

  /** 窗口还剩多久，向上取整到秒，至少 1 秒（SEC-I07）。没有有效的窗口时也是 1 秒。 */
  public Duration retryAfter(String clientAddress) {
    Objects.requireNonNull(clientAddress, "客户端地址不能为空");
    Instant now = clock.instant();
    synchronized (windows) {
      Window window = windows.get(clientAddress);
      if (window == null || !window.isActiveAt(now)) {
        return Duration.ofSeconds(1);
      }
      long remainingMillis = Duration.between(now, window.expiresAt).toMillis();
      return Duration.ofSeconds(Math.max(1, (remainingMillis + 999) / 1000));
    }
  }

  /** 淘汰最久没用的地址（设计 5.2 节）：访问序的表，第一个键就是它。 */
  private void evictLeastRecentlyUsed() {
    Iterator<String> addresses = windows.keySet().iterator();
    addresses.next();
    addresses.remove();
  }
}
