package io.github.cwowhappy.familyfinance.support;

import java.net.http.HttpRequest;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 集成测试里客户端地址的分配：接口服务按 {@code server.forward-headers-strategy: native} 还原 {@code X-Forwarded-For}，
 * 来自本机的请求头会被采信（test-cases/账号安全.md）。
 *
 * <p>用例之间互不依赖：每条用例用自己的地址，限流的计数不会在用例之间串。
 */
public final class TestClients {

  /** 计数器：每个没用过的地址对应一个值。 */
  private static final AtomicInteger COUNTER = new AtomicInteger();

  private TestClients() {}

  /**
   * 每次调用返回一个没用过的地址，来自一个原子计数器（整个测试进程共用）。
   *
   * <p>{@code 198.18.0.0/15} 是基准测试用的保留地址段，不会是真实的客户端。计数器到 65536 之前地址都用不完：一个测试进程用不了 这么多地址。
   */
  public static String clientIp() {
    int n = COUNTER.getAndIncrement();
    return "198.18." + (n >>> 8) + "." + (n & 0xFF);
  }

  /** 返回固定的地址 {@code 203.0.113.n}（文档用的保留地址段），给断言明确地址的用例。 */
  public static String fixedIp(int n) {
    return "203.0.113." + n;
  }

  /** 在请求上设 {@code X-Forwarded-For}，返回同一个 builder，可以接着链下去。 */
  public static HttpRequest.Builder withIp(HttpRequest.Builder builder, String ip) {
    return builder.header("X-Forwarded-For", ip);
  }
}
