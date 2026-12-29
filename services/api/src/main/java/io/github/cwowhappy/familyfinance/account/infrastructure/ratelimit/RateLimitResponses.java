package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * 限流超限的统一写出（安全设计第 11 章）：先设 {@code Retry-After}（窗口剩余的秒数，向上取整，至少 1 秒）， 再写 429 和统一的错误正文。两个限流的过滤器 （按地址的
 * {@code RateLimitFilter}、按用户的 {@code AccountActionRateLimitFilter}）共用这一段， 不逐字复制；包私有，给同包的过滤器用。
 */
final class RateLimitResponses {

  private RateLimitResponses() {}

  /**
   * 写出 429、{@code Retry-After} 和统一的错误正文。
   *
   * @param response 响应
   * @param limiter 计数的限流器（窗口剩余的时长从它取）
   * @param key 这个请求的限流键（客户端地址或用户标识）
   * @param errorWriter 统一的错误写出
   */
  static void writeTooManyRequests(
      HttpServletResponse response,
      InProcessRateLimiter limiter,
      String key,
      RestApiErrorWriter errorWriter)
      throws IOException {
    response.setHeader(
        RateLimitFilter.RETRY_AFTER_HEADER, String.valueOf(limiter.retryAfter(key).toSeconds()));
    errorWriter.write(
        response,
        HttpStatus.TOO_MANY_REQUESTS,
        GlobalErrorCode.RATE_LIMITED.code(),
        "请求太频繁，请稍后再试",
        List.of());
  }
}
