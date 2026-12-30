package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.RequestPaths;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 账号操作的限流过滤器（F-006 决策 10，设计 5.6 节）：按用户给绑定、解绑手机号/微信和发起微信授权的五条登录态写路径限流，
 * 五条路径共用一个每用户每分钟的限流器，键是用户的标识。超限时写出 429、{@code Retry-After} 和统一的错误正文 （写出的那一段与按地址的 {@code
 * RateLimitFilter} 共用 {@code RateLimitResponses}，不逐字复制）。
 *
 * <p>它不能并进 {@code RateLimitFilter}：那个过滤器排在认证之前（拿不到用户），本过滤器插在会话认证之后、 “必须先改密码”之前（SecurityConfig
 * 里同一个锚按加入次序调用）——认证之后先限流，处在“必须先改密码”状态的 用户刷这些接口也照常计数、超限先见 429。没登录的请求直接放行（后面的授权返回 401），没登录就没有键可计。 只管
 * POST、且路径是五条之一（路径按路由用的口径取，见 {@link RequestPaths}），其余的请求不在这里管。
 *
 * <p>它排在 {@code ExceptionTranslationFilter} 的上游，抛出的异常没有人接，所以拒绝时由过滤器自己写出响应、不往下传； 自身预料之外的异常按统一的错误结构写出
 * 500（口径和 {@code RateLimitFilter} 一致）。
 */
public class AccountActionRateLimitFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(AccountActionRateLimitFilter.class);

  /** 发绑定验证码（F-006 设计 2.2 节）。 */
  static final String PATH_PHONE_CODE = "/api/v1/users/me/phone/code";

  /** 绑定手机号。 */
  static final String PATH_PHONE = "/api/v1/users/me/phone";

  /** 解绑手机号（决策 15 的动作子路径）。 */
  static final String PATH_PHONE_UNBIND = "/api/v1/users/me/phone/unbind";

  /** 发起微信授权（Task 4 的控制器才有端点；常量一次写全，过滤器不依赖控制器）。 */
  static final String PATH_WECHAT_AUTHORIZATIONS = "/api/v1/users/me/wechat/authorizations";

  /** 解绑微信（同上，Task 4）。 */
  static final String PATH_WECHAT_UNBIND = "/api/v1/users/me/wechat/unbind";

  private static final List<String> ACCOUNT_ACTION_PATHS =
      List.of(
          PATH_PHONE_CODE,
          PATH_PHONE,
          PATH_PHONE_UNBIND,
          PATH_WECHAT_AUTHORIZATIONS,
          PATH_WECHAT_UNBIND);

  private final InProcessRateLimiter accountActionLimiter;

  private final RestApiErrorWriter errorWriter;

  public AccountActionRateLimitFilter(
      InProcessRateLimiter accountActionLimiter, RestApiErrorWriter errorWriter) {
    this.accountActionLimiter = accountActionLimiter;
    this.errorWriter = errorWriter;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // 只管五条账号安全写路径的 POST：其余的请求（包括 GET /users/me、GET 取码）不计数
    return !"POST".equals(request.getMethod())
        || !ACCOUNT_ACTION_PATHS.contains(RequestPaths.routingPath(request));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    boolean limited = false;
    try {
      Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
      if (authentication == null
          || !(authentication.getPrincipal() instanceof CurrentUser currentUser)) {
        // 没登录直接放行：限流的键是用户，没有用户就没有键可计（后面的授权返回 401）
        filterChain.doFilter(request, response);
        return;
      }
      String key = currentUser.userId().toString();
      limited = !accountActionLimiter.tryAcquire(key);
      if (limited) {
        // 先设 Retry-After（窗口剩余的秒数，向上取整，至少 1 秒），再写 429 和统一的错误正文
        RateLimitResponses.writeTooManyRequests(response, accountActionLimiter, key, errorWriter);
      }
    } catch (RuntimeException ex) {
      log.error("账号操作的限流过滤器出了预料之外的错", ex);
      errorWriter.writeInternalError(response);
      return;
    }
    if (!limited) {
      filterChain.doFilter(request, response);
    }
  }
}
