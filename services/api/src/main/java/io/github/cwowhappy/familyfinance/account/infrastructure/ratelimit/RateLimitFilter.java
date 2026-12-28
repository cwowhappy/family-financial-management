package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import io.github.cwowhappy.familyfinance.shared.api.RequestPaths;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 限流的过滤器（安全设计第 11 章，设计 2.4 节第 1 个）：按客户端地址给注册、登录和邀请的查看、接受限流，超限时写出 429、{@code Retry-After} 和统一的错误正文。
 * 注册、登录和邀请各用 {@link InProcessRateLimiter} 的一个实例，“地址加接口”的键落在各自的实例里（查看和接受邀请共用一个实例，F-004 决策 13）；地址取
 * {@code request.getRemoteAddr()}，反向代理后面的值由 Tomcat 从 {@code X-Forwarded-For} 还原。
 *
 * <p>只管 {@code POST /api/v1/auth/login}、{@code POST /api/v1/auth/register}、{@code POST
 * /api/v1/invitations/check} 和 {@code POST /api/v1/invitations/accept} 四条路径（三个限流器），方法和路径都匹配——路径按
 * Spring MVC 路由用的口径取（每一段解码之后、去掉路径参数，见 {@link RequestPaths}），不然百分号编码的路径会绕过限流 （整条分支评审的问题
 * 2）。其余的请求不在这里管。
 *
 * <p>它排在 {@code ExceptionTranslationFilter} 的上游，抛出的异常没有人接，所以拒绝时由过滤器自己写出响应、不往下传。
 */
public class RateLimitFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

  static final String RETRY_AFTER_HEADER = "Retry-After";

  private static final String PATH_LOGIN = "/api/v1/auth/login";

  private static final String PATH_REGISTER = "/api/v1/auth/register";

  private static final String PATH_INVITATION_ACCEPT = "/api/v1/invitations/accept";

  private static final String PATH_INVITATION_CHECK = "/api/v1/invitations/check";

  private final InProcessRateLimiter loginLimiter;

  private final InProcessRateLimiter registerLimiter;

  private final InProcessRateLimiter joinLimiter;

  private final RestApiErrorWriter errorWriter;

  public RateLimitFilter(
      InProcessRateLimiter loginLimiter,
      InProcessRateLimiter registerLimiter,
      InProcessRateLimiter joinLimiter,
      RestApiErrorWriter errorWriter) {
    this.loginLimiter = loginLimiter;
    this.registerLimiter = registerLimiter;
    this.joinLimiter = joinLimiter;
    this.errorWriter = errorWriter;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    // 限流的判定包在 try 里：过滤器排在 ExceptionTranslationFilter 的上游，自身抛出的预料之外的异常没有人接，
    // 会漏出容器的错误页；在这里按统一的错误结构写出 500（口径和 GlobalExceptionHandler 的未知异常一致）。
    // filterChain 里的异常不属于这里，放在 try 外面照常上抛，由 GlobalExceptionHandler 处理。
    InProcessRateLimiter limiter = null;
    boolean limited = false;
    try {
      limiter = limiterFor(request);
      String clientAddress = request.getRemoteAddr();
      limited = limiter != null && !limiter.tryAcquire(clientAddress);
      if (limited) {
        // 先设 Retry-After（窗口剩余的秒数，向上取整，至少 1 秒），再写 429 和统一的错误正文
        response.setHeader(
            RETRY_AFTER_HEADER, String.valueOf(limiter.retryAfter(clientAddress).toSeconds()));
        errorWriter.write(
            response,
            HttpStatus.TOO_MANY_REQUESTS,
            GlobalErrorCode.RATE_LIMITED.code(),
            "请求太频繁，请稍后再试",
            List.of());
      }
    } catch (RuntimeException ex) {
      log.error("限流的过滤器出了预料之外的错", ex);
      errorWriter.writeInternalError(response);
      return;
    }
    if (!limited) {
      filterChain.doFilter(request, response);
    }
  }

  /** 这个请求归哪个限流器管：注册、登录和邀请的查看、接受的 POST，路径按路由用的口径匹配（解码之后、去掉路径参数）；其余的请求返回 null，不限流。 */
  private InProcessRateLimiter limiterFor(HttpServletRequest request) {
    if (!"POST".equals(request.getMethod())) {
      return null;
    }
    // 不用 getRequestURI()：它不解码（Servlet 规范），编码的登录/注册路径会绕过限流
    String path = RequestPaths.routingPath(request);
    if (PATH_LOGIN.equals(path)) {
      return loginLimiter;
    }
    if (PATH_REGISTER.equals(path)) {
      return registerLimiter;
    }
    // 查看和接受邀请共用一个限流器（决策 13）：同一个地址的两种请求挤同一个窗口
    if (PATH_INVITATION_ACCEPT.equals(path) || PATH_INVITATION_CHECK.equals(path)) {
      return joinLimiter;
    }
    return null;
  }
}
