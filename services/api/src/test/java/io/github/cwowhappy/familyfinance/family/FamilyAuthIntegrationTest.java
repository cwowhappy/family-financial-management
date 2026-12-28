package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 设计 2.1 到 2.3 节的 18 个接口在登录状态和同源校验上的汇总表：没有登录都是 401（PER-I01）， 必须先改密码都是 403、{@code
 * ACC_PASSWORD_CHANGE_REQUIRED}（PER-I02）， 带 {@code Sec-Fetch-Site: cross-site} 的 14 个写请求都是
 * 403、{@code FORBIDDEN}，四张家庭表一行都没有多（PER-I03）， 见 test-cases/账本与权限.md 第 2.1 节和 test-cases/家庭.md 第 3.1
 * 节的 FAM-I03。
 *
 * <p>FAM-I03（带外站 {@code Origin}、没有 {@code Sec-Fetch-Site} 的那一半）在 {@code
 * FamilyEndpointsIntegrationTest} 的 {@code crossSiteWritesAreRejected}：Task 5 到 8 的四段合起来恰好是这 14
 * 个写接口，这里不重写。 查看和接受邀请的限流（同一个限流器，每址每分钟 10 次）不拦这三条： 每条用例对这两条路径各发一个请求，同一个地址合计 6 次，不需要单独的客户端地址。
 * 每条用例各造自己的账号（用户名加随机后缀），路径里的标识用随机 UUID。
 */
@IntegrationTest
class FamilyAuthIntegrationTest extends AbstractIntegrationTest {

  /** 外站的 Origin（跨站的用例用，和 {@code FamilyEndpointsIntegrationTest} 一致）。 */
  private static final String EVIL_ORIGIN = "https://evil.example";

  private static final String JSON_CONTENT_TYPE = "application/json";

  /**
   * 18 个接口：方法、路径、写的合法正文（设计 2.1 到 2.3 节的次序）。 GET 的四个（当前家庭、成员列表、有效邀请、档案列表）之外都是写接口，共 14 个。 路径和正文里的
   * {@code {membershipId}}、{@code {profileId}} 在发请求时换成随机 UUID。
   */
  private static final List<Endpoint> ENDPOINTS =
      List.of(
          new Endpoint("POST", "/api/v1/families", "{\"name\":\"张家\"}"),
          new Endpoint("GET", "/api/v1/families/current", null),
          new Endpoint("PUT", "/api/v1/families/current", "{\"name\":\"新张家\"}"),
          new Endpoint("GET", "/api/v1/families/current/memberships", null),
          new Endpoint("DELETE", "/api/v1/families/current/memberships/{membershipId}", null),
          new Endpoint("DELETE", "/api/v1/families/current/memberships/me", null),
          new Endpoint(
              "PUT", "/api/v1/families/current/admin", "{\"membershipId\":\"{membershipId}\"}"),
          new Endpoint("POST", "/api/v1/families/current/invitations", null),
          new Endpoint("GET", "/api/v1/families/current/invitations/active", null),
          new Endpoint("POST", "/api/v1/families/current/dissolve", "{\"name\":\"任意\"}"),
          new Endpoint("POST", "/api/v1/invitations/check", "{\"code\":\"ABCDEFGH\"}"),
          new Endpoint(
              "POST",
              "/api/v1/invitations/accept",
              "{\"code\":\"ABCDEFGH\",\"newProfile\":{\"name\":\"任意\"}}"),
          new Endpoint("GET", "/api/v1/families/current/member-profiles", null),
          new Endpoint("POST", "/api/v1/families/current/member-profiles", "{\"name\":\"小张\"}"),
          new Endpoint(
              "PUT", "/api/v1/families/current/member-profiles/{profileId}", "{\"name\":\"小张\"}"),
          new Endpoint(
              "POST", "/api/v1/families/current/member-profiles/{profileId}/archive", null),
          new Endpoint(
              "POST", "/api/v1/families/current/member-profiles/{profileId}/unarchive", null),
          new Endpoint("DELETE", "/api/v1/families/current/member-profiles/{profileId}", null));

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @Test
  @DisplayName("没有登录时 18 个接口都是 401（PER-I01）")
  void allEndpointsRequireLogin() throws Exception {
    List<HttpResponse<String>> responses = new ArrayList<>();
    for (Endpoint endpoint : ENDPOINTS) {
      responses.add(send(endpoint, null, false));
    }

    for (int i = 0; i < ENDPOINTS.size(); i++) {
      assertErrorOf(ENDPOINTS.get(i), responses.get(i), 401, "UNAUTHORIZED");
    }
  }

  @Test
  @DisplayName("必须先改密码时 18 个接口都是 403、ACC_PASSWORD_CHANGE_REQUIRED（PER-I02）")
  void passwordChangeRequiredBlocksAllEndpoints() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("famau" + suffix(), true);

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (Endpoint endpoint : ENDPOINTS) {
      responses.add(send(endpoint, account.token(), false));
    }

    for (int i = 0; i < ENDPOINTS.size(); i++) {
      assertErrorOf(ENDPOINTS.get(i), responses.get(i), 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    }
  }

  @Test
  @DisplayName("带外站 Origin、Sec-Fetch-Site: cross-site 的 14 个写请求都是 403，家庭四张表的行数没有变化（PER-I03）")
  void crossSiteWritesWithFetchSiteAreRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("famaw" + suffix());
    int familiesBefore = countOf("families");
    int membershipsBefore = countOf("family_memberships");
    int profilesBefore = countOf("member_profiles");
    int invitationsBefore = countOf("invitations");

    // 写接口是清单里不是 GET 的那 14 个（用例的数）
    List<Endpoint> writes =
        ENDPOINTS.stream().filter(endpoint -> !endpoint.method().equals("GET")).toList();
    assertThat(writes).as("写接口的个数").hasSize(14);

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (Endpoint endpoint : writes) {
      responses.add(send(endpoint, account.token(), true));
    }

    for (int i = 0; i < writes.size(); i++) {
      HttpResponse<String> response = responses.get(i);
      assertErrorOf(writes.get(i), response, 403, "FORBIDDEN");
      // 过滤器自己写的响应：正文里没有任何数据，只有错误的四个键
      assertThat(http.bodyKeys(response))
          .as("%s %s 的响应正文", writes.get(i).method(), resolve(writes.get(i).path()))
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    assertThat(countOf("families")).as("families 的行数没有变化").isEqualTo(familiesBefore);
    assertThat(countOf("family_memberships"))
        .as("family_memberships 的行数没有变化")
        .isEqualTo(membershipsBefore);
    assertThat(countOf("member_profiles")).as("member_profiles 的行数没有变化").isEqualTo(profilesBefore);
    assertThat(countOf("invitations")).as("invitations 的行数没有变化").isEqualTo(invitationsBefore);
  }

  // ---------------------------------------------------------------- 发请求的辅助

  /**
   * 发一个按方法分派的请求：{@code crossSite} 为真时带外站 Origin 和 Sec-Fetch-Site: cross-site（PER-I03），否则不带；带正文的写请求照
   * 浏览器发 JSON 的样子带 JSON 的 Content-Type（同源过滤器对不带内容类型的请求本来就放行，加这个头不是为了过检查）。
   */
  private HttpResponse<String> send(Endpoint endpoint, String token, boolean crossSite)
      throws Exception {
    Map<String, String> headers =
        crossSite
            ? Map.of(HttpHeaders.ORIGIN, EVIL_ORIGIN, "Sec-Fetch-Site", "cross-site")
            : Map.of();
    if (endpoint.body() != null) {
      headers = withJsonContentType(headers);
    }
    String path = resolve(endpoint.path());
    String body = endpoint.body() == null ? null : resolve(endpoint.body());
    return switch (endpoint.method()) {
      case "GET" -> http.get(path, token);
      case "POST" ->
          body == null
              ? http.postNoBody(path, token, headers)
              : http.postRaw(path, token, body, headers);
      case "PUT" -> http.putRaw(path, token, body, headers);
      case "DELETE" -> http.delete(path, token, headers);
      default -> throw new IllegalArgumentException("不支持的方法：" + endpoint.method());
    };
  }

  /** 在请求头里加上 JSON 的 Content-Type（照浏览器发 JSON 的写请求的样子；`java.net.http` 的客户端不会自己补这个头）。 */
  private static Map<String, String> withJsonContentType(Map<String, String> headers) {
    Map<String, String> merged = new LinkedHashMap<>(headers);
    merged.put(HttpHeaders.CONTENT_TYPE, JSON_CONTENT_TYPE);
    return Map.copyOf(merged);
  }

  /** 断言错误的响应，失败时带上接口的方法和路径：错误的正文里没有路径，不带的话分不清 18 个里失败的是哪一个。 */
  private void assertErrorOf(
      Endpoint endpoint, HttpResponse<String> response, int status, String code) {
    try {
      http.assertError(response, status, code);
    } catch (AssertionError e) {
      throw new AssertionError(
          "%s %s：%s".formatted(endpoint.method(), resolve(endpoint.path()), e.getMessage()), e);
    }
  }

  /** 路径和正文里的标识占位换成随机 UUID（用例：路径里的标识用随机 UUID）。 */
  private static String resolve(String template) {
    return template
        .replace("{membershipId}", UUID.randomUUID().toString())
        .replace("{profileId}", UUID.randomUUID().toString());
  }

  /** 一张表的全部行数（跨站的请求一条都不能落库）。 */
  private int countOf(String table) {
    Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    return count == null ? 0 : count;
  }

  /** 一个接口的位置：方法、路径、写的正文（GET 和没有正文的 POST 为空）。 */
  private record Endpoint(String method, String path, String body) {}
}
