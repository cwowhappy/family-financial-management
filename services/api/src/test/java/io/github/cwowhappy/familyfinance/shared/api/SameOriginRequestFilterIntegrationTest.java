package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.context.WebApplicationContext;

/**
 * 同源请求过滤器的集成测试：在完整上下文里验证真实的安全过滤链和 Servlet 的注册（安全设计 3.2 节，决策 04）。
 *
 * <p>独立环境的 {@link SameOriginRequestFilterTest} 验证不了这两样：现有的接口级测试都走 {@code /api/v1/test/**}
 * 那条单独的测试用过滤链，从来不经过这个过滤器。
 */
@IntegrationTest
class SameOriginRequestFilterIntegrationTest extends AbstractIntegrationTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private WebApplicationContext applicationContext;

  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  @DisplayName("跨站的改状态请求在真实链路上被拒：403、FORBIDDEN")
  void crossSiteStateChangingRequestIsRejectedEndToEnd() throws Exception {
    HttpResponse<String> byFetchSite = post("/v3/api-docs", "Sec-Fetch-Site", "cross-site");
    assertThat(byFetchSite.statusCode()).isEqualTo(403);
    assertThat(byFetchSite.body()).contains("\"code\":\"FORBIDDEN\"");

    HttpResponse<String> byOrigin = post("/v3/api-docs", "Origin", "https://evil.example");
    assertThat(byOrigin.statusCode()).isEqualTo(403);
    assertThat(byOrigin.body()).contains("\"code\":\"FORBIDDEN\"");
  }

  @Test
  @DisplayName("同源或不带 Origin 的改状态请求过了过滤器：没有登录，是 401")
  void sameOriginStateChangingRequestPassesTheFilter() throws Exception {
    HttpResponse<String> sameOrigin = post("/v3/api-docs", "Origin", "http://localhost:" + port);
    assertThat(sameOrigin.statusCode()).isEqualTo(401);
    assertThat(sameOrigin.body()).contains("\"code\":\"UNAUTHORIZED\"");

    HttpResponse<String> withoutOrigin = post("/v3/api-docs", null, null);
    assertThat(withoutOrigin.statusCode()).isEqualTo(401);
    assertThat(withoutOrigin.body()).contains("\"code\":\"UNAUTHORIZED\"");
  }

  @Test
  @DisplayName("过滤器没有作为 Servlet 的过滤器再被注册一遍")
  void filterIsNotRegisteredAsAServletFilter() {
    assertThat(applicationContext.getServletContext()).isNotNull();
    assertThat(applicationContext.getServletContext().getFilterRegistrations())
        .noneSatisfy((name, registration) ->
            assertThat(registration.getClassName())
                .isEqualTo(SameOriginRequestFilter.class.getName()));
  }

  /** 发一个 JSON 的 POST；要带别的请求头时给名字和值，没有就传 null。 */
  private HttpResponse<String> post(String path, String headerName, String headerValue)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"));
    if (headerName != null) {
      builder.header(headerName, headerValue);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }
}
