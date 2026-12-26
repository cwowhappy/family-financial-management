package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import io.github.cwowhappy.familyfinance.account.domain.exception.AccountErrorCode;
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
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 必须先改密码的过滤器：处在“必须先改密码”的状态时，只放行看自己的资料、改密码和退出登录三个接口， 其余的返回 403 和 {@code
 * ACC_PASSWORD_CHANGE_REQUIRED}（FS-ACC-01 找回密码第 11 步，设计 2.4 节）。
 *
 * <p>排在认证之后、授权之前：没有登录的请求不是它管的事（授权返回 401）。它排在 {@code ExceptionTranslationFilter}
 * 的上游，抛出的异常没有人接，所以拒绝时由过滤器自己写出响应。
 */
@Component
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(PasswordChangeRequiredFilter.class);

  /** 这个状态下放行的三个接口（设计 2.2 节）。 */
  private static final String PATH_USERS_ME = "/api/v1/users/me";

  private static final String PATH_PASSWORD = "/api/v1/users/me/password";

  private static final String PATH_LOGOUT = "/api/v1/auth/logout";

  private final RestApiErrorWriter errorWriter;

  public PasswordChangeRequiredFilter(RestApiErrorWriter errorWriter) {
    this.errorWriter = errorWriter;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (isBlocked(request)) {
      log.warn("必须先改密码：{} {}", request.getMethod(), request.getRequestURI());
      errorWriter.write(
          response,
          HttpStatus.FORBIDDEN,
          AccountErrorCode.ACC_PASSWORD_CHANGE_REQUIRED.code(),
          "请先修改密码",
          List.of());
      return;
    }
    filterChain.doFilter(request, response);
  }

  /** 是否要拦下这个请求：当前用户处在“必须先改密码”的状态，而请求不是放行的三个接口之一。 没有登录时不要拦（后面的授权返回 401）。 */
  private boolean isBlocked(HttpServletRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !(authentication.getPrincipal() instanceof CurrentUser currentUser)
        || !currentUser.passwordChangeRequired()) {
      return false;
    }
    return !isAllowed(request);
  }

  /** 放行的三个接口：看自己的资料、改密码、退出登录。路径按路由用的口径匹配（解码之后、去掉路径参数，见 {@link RequestPaths}）。 */
  private static boolean isAllowed(HttpServletRequest request) {
    String method = request.getMethod();
    // 和限流的过滤器取同一个路径：getRequestURI() 不解码（Servlet 规范），合法客户端万一编码了标准字符会被误拦
    String path = RequestPaths.routingPath(request);
    return ("GET".equals(method) && PATH_USERS_ME.equals(path))
        || ("PUT".equals(method) && PATH_PASSWORD.equals(path))
        || ("POST".equals(method) && PATH_LOGOUT.equals(path));
  }
}
