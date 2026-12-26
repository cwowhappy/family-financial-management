package io.github.cwowhappy.familyfinance.account.api;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * 会话 Cookie 的写法：名字和属性只在这一处（安全设计 3.1，设计 2.4 节）。
 *
 * <p>{@code ffm_session=令牌; HttpOnly; SameSite=Lax; Path=/; Max-Age=30 天}，请求是 HTTPS 时再加 {@code
 * Secure}。令牌本身不落盘，只进 Cookie；日志里不要打印它（CLAUDE.md）。Controller 写 Cookie 和 认证过滤器续期都经过这里。
 */
public final class SessionCookies {

  /** 会话 Cookie 的名字。 */
  public static final String NAME = "ffm_session";

  /** 有效期 30 天，写在 Cookie 的 Max-Age 上，单位秒。 */
  private static final long MAX_AGE_SECONDS = 30L * 24 * 60 * 60;

  private SessionCookies() {}

  /**
   * 设置会话的 Cookie。令牌的值是 base64url 编码的 32 字节随机数，不需要编码处理。
   *
   * @param secure 请求是 HTTPS 时为真，加上 {@code Secure}
   */
  public static void set(HttpServletResponse response, String token, boolean secure) {
    ResponseCookie cookie =
        ResponseCookie.from(NAME, token)
            .httpOnly(true)
            .sameSite("Lax")
            .path("/")
            .maxAge(MAX_AGE_SECONDS)
            .secure(secure)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  /** 清除会话的 Cookie：同名、值为空、{@code Max-Age=0}，浏览器删掉它。 */
  public static void clear(HttpServletResponse response) {
    ResponseCookie cookie =
        ResponseCookie.from(NAME, "").httpOnly(true).sameSite("Lax").path("/").maxAge(0).build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }
}
