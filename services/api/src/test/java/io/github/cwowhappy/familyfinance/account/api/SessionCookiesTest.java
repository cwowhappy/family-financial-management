package io.github.cwowhappy.familyfinance.account.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 会话 Cookie 的测试：名字和属性只在这一处（设计 2.4 节）。
 *
 * <p>用独立环境的 Mock servlet 响应，不启动整个服务。
 */
class SessionCookiesTest {

  private static final String TOKEN = "token-value";

  @Test
  @DisplayName("Cookie 的名字和属性正确")
  void setsExpectedAttributes() {
    MockHttpServletResponse response = new MockHttpServletResponse();

    SessionCookies.set(response, TOKEN, false);

    String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
    assertThat(cookie).startsWith("ffm_session=" + TOKEN);
    // HttpOnly、SameSite=Lax、Path=/、Max-Age 30 天；明文连接上没有 Secure
    assertThat(cookie).contains("HttpOnly");
    assertThat(cookie).contains("SameSite=Lax");
    assertThat(cookie).contains("Path=/");
    assertThat(cookie).contains("Max-Age=2592000");
    assertThat(cookie).doesNotContain("Secure");
  }

  @Test
  @DisplayName("请求是 HTTPS 时才带 Secure")
  void addsSecureOnlyOverHttps() {
    MockHttpServletResponse response = new MockHttpServletResponse();

    SessionCookies.set(response, TOKEN, true);

    assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
        .startsWith("ffm_session=" + TOKEN)
        .contains("Secure")
        .contains("HttpOnly")
        .contains("SameSite=Lax");
  }

  @Test
  @DisplayName("清除时是同名、Max-Age 为 0 的 Cookie")
  void clearingExpiresTheCookie() {
    MockHttpServletResponse response = new MockHttpServletResponse();

    SessionCookies.clear(response);

    String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
    assertThat(cookie).startsWith("ffm_session=");
    assertThat(cookie).contains("Max-Age=0");
    assertThat(cookie).doesNotContain("Max-Age=2592000");
  }
}
