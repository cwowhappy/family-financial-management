package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import io.github.cwowhappy.familyfinance.shared.api.RequestPaths;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 限流的过滤器（安全设计第 11 章，设计 2.4 节第 1 个；F-006 设计 5.6 节）：按客户端地址给注册、登录、 邀请的查看和接受、找回密码的发码与提交限流，超限时写出
 * 429、{@code Retry-After} 和统一的错误正文。 注册、登录、邀请和找回密码的两条路径各用 {@link InProcessRateLimiter}
 * 的一个实例，“地址加接口”的键落在各自的实例里（查看和接受邀请共用一个实例，F-004 决策 13）；地址取 {@code request.getRemoteAddr()}，反向代理后面的值由
 * Tomcat 从 {@code X-Forwarded-For} 还原。
 *
 * <p>只管 {@code POST /api/v1/auth/login}、{@code POST /api/v1/auth/register}、{@code POST
 * /api/v1/invitations/check}、{@code POST /api/v1/invitations/accept}、{@code POST
 * /api/v1/auth/password-reset/code} 和 {@code POST /api/v1/auth/password-reset}
 * 六条路径（五个限流器），方法和路径都匹配——路径按 Spring MVC 路由用的口径取（每一段解码之后、去掉路径参数，见 {@link
 * RequestPaths}），不然百分号编码的路径会绕过限流 （整条分支评审的问题 2）。其余的请求不在这里管。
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

  private static final String PATH_PASSWORD_RESET_CODE = "/api/v1/auth/password-reset/code";

  private static final String PATH_PASSWORD_RESET_SUBMIT = "/api/v1/auth/password-reset";

  private final InProcessRateLimiter loginLimiter;

  private final InProcessRateLimiter registerLimiter;

  private final InProcessRateLimiter joinLimiter;

  private final InProcessRateLimiter passwordResetCodeLimiter;

  private final InProcessRateLimiter passwordResetSubmitLimiter;

  private final RestApiErrorWriter errorWriter;

  public RateLimitFilter(
      InProcessRateLimiter loginLimiter,
      InProcessRateLimiter registerLimiter,
      InProcessRateLimiter joinLimiter,
      InProcessRateLimiter passwordResetCodeLimiter,
      InProcessRateLimiter passwordResetSubmitLimiter,
      RestApiErrorWriter errorWriter) {
    this.loginLimiter = loginLimiter;
    this.registerLimiter = registerLimiter;
    this.joinLimiter = joinLimiter;
    this.passwordResetCodeLimiter = passwordResetCodeLimiter;
    this.passwordResetSubmitLimiter = passwordResetSubmitLimiter;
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
        // （写出的那一段与按用户的 AccountActionRateLimitFilter 共用 RateLimitResponses）
        RateLimitResponses.writeTooManyRequests(response, limiter, clientAddress, errorWriter);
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

  /** 这个请求归哪个限流器管：注册、登录、邀请的查看与接受、找回密码的发码与提交的 POST，路径按路由用的口径匹配（解码之后、去掉路径参数）；其余的请求返回 null，不限流。 */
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
    // 找回密码的两条各一个限流器（F-006 设计 5.6 节）：发码和提交不挤同一个窗口
    if (PATH_PASSWORD_RESET_CODE.equals(path)) {
      return passwordResetCodeLimiter;
    }
    if (PATH_PASSWORD_RESET_SUBMIT.equals(path)) {
      return passwordResetSubmitLimiter;
    }
    return null;
  }
}
