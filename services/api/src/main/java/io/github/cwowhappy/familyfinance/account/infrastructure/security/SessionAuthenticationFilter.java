package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.SessionService;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 会话认证的过滤器（决策 01）：从 Cookie 里取令牌，按散列值查会话；会话可用时把当前用户放进安全上下文， 满 1 分钟时顺延并续 Cookie（安全设计 3.1，设计 2.4 节）。
 *
 * <p>令牌解不出来、会话不可用或者用户不存在时什么都不放，交给后面的授权返回 401。 Spring Security 7 默认要求显式保存安全上下文，认证通过时用 {@link
 * RequestAttributeSecurityContextRepository#saveContext} 存进请求的属性。
 *
 * <p>认证自己出了预料之外的错（例如数据库不可用）时，由过滤器写出统一的 500——它排在 {@code ExceptionTranslationFilter}
 * 的上游，抛出的异常没有人接，不写出来就会漏出容器的错误页；写完不再往下走。 {@code filterChain} 里的异常不属于这里，照常上抛。
 *
 * <p>日志里不出现令牌（CLAUDE.md）：令牌的值只在 Cookie 和续期的响应头里，查询用的是散列值。
 */
@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(SessionAuthenticationFilter.class);

  private final SessionRepository sessions;

  private final UserRepository users;

  private final SessionService sessionService;

  private final Clock clock;

  private final RestApiErrorWriter errorWriter;

  private final RequestAttributeSecurityContextRepository securityContextRepository =
      new RequestAttributeSecurityContextRepository();

  public SessionAuthenticationFilter(
      SessionRepository sessions,
      UserRepository users,
      SessionService sessionService,
      Clock clock,
      RestApiErrorWriter errorWriter) {
    this.sessions = sessions;
    this.users = users;
    this.sessionService = sessionService;
    this.clock = clock;
    this.errorWriter = errorWriter;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      readCookie(request)
          .flatMap(SessionToken::fromCookie)
          .ifPresent(token -> authenticate(token, request, response));
    } catch (RuntimeException ex) {
      log.error("会话认证出了预料之外的错", ex);
      errorWriter.writeInternalError(response);
      return;
    }
    filterChain.doFilter(request, response);
  }

  /** 认证通过时构造当前用户，放进安全上下文并显式保存；满 1 分钟时顺延，顺延成功就续 Cookie。 */
  private void authenticate(
      SessionToken token, HttpServletRequest request, HttpServletResponse response) {
    Instant now = Instant.now(clock);
    // 会话不存在或不可用：什么都不放，交给后面的授权返回 401
    Session session =
        sessions
            .findByTokenHash(token.hash())
            .filter(candidate -> candidate.isUsableAt(now))
            .orElse(null);
    if (session == null) {
      return;
    }
    Optional<User> user = users.findById(session.getUserId());
    if (user.isEmpty()) {
      return;
    }
    CurrentUser currentUser =
        new CurrentUser(
            session.getUserId(), session.getId(), user.get().isPasswordChangeRequired());
    UsernamePasswordAuthenticationToken authentication =
        UsernamePasswordAuthenticationToken.authenticated(currentUser, null, List.of());
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);
    // 满 1 分钟才顺延（设计 1.2 节）：顺延写库成功就用原来的令牌续 Cookie，浏览器把有效期也往后推
    if (session.shouldExtend(now) && sessionService.touch(session.getId(), now) == 1) {
      SessionCookies.set(response, token.value(), request.isSecure());
    }
  }

  /** 请求里的会话 Cookie，没带时为空。 */
  private static Optional<String> readCookie(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return Optional.empty();
    }
    return Arrays.stream(cookies)
        .filter(cookie -> SessionCookies.NAME.equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst();
  }
}
