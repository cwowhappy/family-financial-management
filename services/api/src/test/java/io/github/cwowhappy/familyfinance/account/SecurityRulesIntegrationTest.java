package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.OffsetDateTime;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 跨接口的安全规则（安全设计 3.2 节）：对三个改状态的接口（退出登录、修改密码、结束会话）各跑一遍。 用例是 SEC-I01 到 SEC-I04、ACC-I39、ACC-I50 和
 * ACC-I55 的接口层核对，见 test-cases/账号安全.md。
 *
 * <p>同源的检查排在会话认证之前：拒绝发生在过滤器里，改状态的数据不动。已登录的账号用 {@link TestAccounts} 造，用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class SecurityRulesIntegrationTest extends AbstractIntegrationTest {

  /** 退出登录（公开，设计 2.1 节）。 */
  private static final String PATH_LOGOUT = "/api/v1/auth/logout";

  /** 修改密码（设计 2.2 节）。 */
  private static final String PATH_PASSWORD = "/api/v1/users/me/password";

  /** 结束会话的前缀（设计 2.2 节），后面接会话的标识。 */
  private static final String PATH_SESSION = "/api/v1/auth/sessions/";

  /** 当前用户：SEC-I01 的最后一段用它确认 GET 不做同源的检查。 */
  private static final String PATH_ME = "/api/v1/users/me";

  /** 修改密码要改成的新口令（合规的口令，真改成功时用得上）。 */
  private static final String NEW_PASSWORD = "New-password-9";

  /** 改状态的三个接口，SEC-I01 到 SEC-I04 各自的表都对它们跑一遍。 */
  private enum StateChanging {
    LOGOUT,
    PASSWORD,
    REVOKE_OTHER_SESSION
  }

  /** SEC-I03 的表：同源但不是 JSON 的内容类型。 */
  private static final List<String> NON_JSON_CONTENT_TYPES =
      List.of("text/plain", "application/x-www-form-urlencoded", "multipart/form-data");

  /** ACC-I55 的表：空串、含不是 base64url 的字符、解码后不是 32 个字节、超过 200 个字符的乱码。 */
  private static final List<String> MALFORMED_TOKENS =
      List.of("", "$$not-base64url$$", "A".repeat(40), "garbage!".repeat(30));

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @Test
  @DisplayName("跨站和同站的改状态请求都是 403、FORBIDDEN，数据没有变；GET 不检查（SEC-I01、ACC-I39、ACC-I50）")
  void crossSiteAndSameSiteStateChangingRequestsAre403() throws Exception {
    for (StateChanging endpoint : StateChanging.values()) {
      TestAccounts.TestAccount account = testAccounts.create("sec" + TestNames.randomSuffix());
      TestAccounts.TestAccount targetSession =
          endpoint == StateChanging.REVOKE_OTHER_SESSION ? testAccounts.newSession(account) : null;
      String passwordBefore = passwordHash(account.userId());

      for (String fetchSite : List.of("cross-site", "same-site")) {
        HttpResponse<String> response =
            sendStateChanging(
                endpoint,
                account,
                targetSession,
                account.password(),
                Map.of("Sec-Fetch-Site", fetchSite));
        assertThat(response.statusCode()).as("%s %s", endpoint, fetchSite).isEqualTo(403);
        assertThat(errorCode(response)).as("%s %s", endpoint, fetchSite).isEqualTo("FORBIDDEN");
      }
      // 同时验数据没变：会话没有被退出或结束、密码没有改
      assertThat(revokedAt(account.sessionId())).as("%s 会话仍有效", endpoint).isNull();
      if (targetSession != null) {
        assertThat(revokedAt(targetSession.sessionId())).as("%s 会话 B 仍有效", endpoint).isNull();
      }
      if (endpoint == StateChanging.PASSWORD) {
        assertThat(passwordHash(account.userId()))
            .as("%s 密码没变", endpoint)
            .isEqualTo(passwordBefore);
      }
    }

    // SEC-I01 的最后一段：GET 不做同源的检查，带 cross-site 的 GET /users/me 是 200
    TestAccounts.TestAccount account = testAccounts.create("secg" + TestNames.randomSuffix());
    HttpRequest request =
        requests
            .builder(PATH_ME)
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + account.token())
            .header("Sec-Fetch-Site", "cross-site")
            .GET()
            .build();
    HttpResponse<String> response = requests.send(request);
    assertThat(response.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("不带 Sec-Fetch-Site 时检查 Origin：请求自己的 Origin 放行、别的站点 403、不带 Origin 放行（SEC-I02）")
  void originIsCheckedWhenFetchSiteIsAbsent() throws Exception {
    String ownOrigin = "http://localhost:" + port;
    for (StateChanging endpoint : StateChanging.values()) {
      TestAccounts.TestAccount account = testAccounts.create("org" + TestNames.randomSuffix());
      TestAccounts.TestAccount targetSession =
          endpoint == StateChanging.REVOKE_OTHER_SESSION ? testAccounts.newSession(account) : null;
      String currentPassword = account.password();

      HttpResponse<String> sameOrigin =
          sendStateChanging(
              endpoint,
              account,
              targetSession,
              currentPassword,
              Map.of(HttpHeaders.ORIGIN, ownOrigin));
      assertThat(sameOrigin.statusCode())
          .as("%s 同源的 Origin", endpoint)
          .isEqualTo(successStatus(endpoint));
      // 改密码的那一遍真的改成功了：之后的尝试用新口令作当前口令
      if (endpoint == StateChanging.PASSWORD) {
        assertThat(
                objectMapper.readValue(sameOrigin.body(), UserResponse.class).mustChangePassword())
            .isFalse();
        currentPassword = NEW_PASSWORD;
      }

      HttpResponse<String> evil =
          sendStateChanging(
              endpoint,
              account,
              targetSession,
              currentPassword,
              Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
      assertThat(evil.statusCode()).as("%s 别的站点", endpoint).isEqualTo(403);
      assertThat(errorCode(evil)).as("%s 别的站点", endpoint).isEqualTo("FORBIDDEN");

      HttpResponse<String> absent =
          sendStateChanging(endpoint, account, targetSession, currentPassword, Map.of());
      assertThat(absent.statusCode())
          .as("%s 不带 Origin", endpoint)
          .isEqualTo(successStatus(endpoint));
    }
  }

  @Test
  @DisplayName("同源但不是 JSON 的内容类型都是 403、FORBIDDEN，数据没有变（SEC-I03）")
  void nonJsonContentTypesAre403() throws Exception {
    for (StateChanging endpoint : StateChanging.values()) {
      TestAccounts.TestAccount account = testAccounts.create("typ" + TestNames.randomSuffix());
      TestAccounts.TestAccount targetSession =
          endpoint == StateChanging.REVOKE_OTHER_SESSION ? testAccounts.newSession(account) : null;
      String passwordBefore = passwordHash(account.userId());

      for (String contentType : NON_JSON_CONTENT_TYPES) {
        HttpResponse<String> response =
            sendStateChanging(
                endpoint,
                account,
                targetSession,
                account.password(),
                Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, contentType));
        assertThat(response.statusCode()).as("%s %s", endpoint, contentType).isEqualTo(403);
        assertThat(errorCode(response)).as("%s %s", endpoint, contentType).isEqualTo("FORBIDDEN");
      }
      // 数据没有变
      assertThat(revokedAt(account.sessionId())).as("%s 会话仍有效", endpoint).isNull();
      if (targetSession != null) {
        assertThat(revokedAt(targetSession.sessionId())).as("%s 会话 B 仍有效", endpoint).isNull();
      }
      if (endpoint == StateChanging.PASSWORD) {
        assertThat(passwordHash(account.userId()))
            .as("%s 密码没变", endpoint)
            .isEqualTo(passwordBefore);
      }
    }
  }

  @Test
  @DisplayName("application/json; charset=utf-8 的请求放行：退出 200、修改密码 200、结束会话 204（SEC-I04）")
  void jsonWithCharsetIsAccepted() throws Exception {
    String jsonWithCharset = "application/json; charset=utf-8";
    for (StateChanging endpoint : StateChanging.values()) {
      TestAccounts.TestAccount account = testAccounts.create("chs" + TestNames.randomSuffix());
      TestAccounts.TestAccount targetSession =
          endpoint == StateChanging.REVOKE_OTHER_SESSION ? testAccounts.newSession(account) : null;

      HttpResponse<String> response =
          sendStateChanging(
              endpoint,
              account,
              targetSession,
              account.password(),
              Map.of(HttpHeaders.CONTENT_TYPE, jsonWithCharset));

      assertThat(response.statusCode()).as("%s", endpoint).isEqualTo(successStatus(endpoint));
      if (endpoint == StateChanging.PASSWORD) {
        assertThat(objectMapper.readValue(response.body(), UserResponse.class).mustChangePassword())
            .isFalse();
      }
    }
  }

  @Test
  @DisplayName("畸形的令牌：要登录的修改密码和结束会话是 401、UNAUTHORIZED，不是 500；公开的退出是 200（ACC-I55 的接口层核对）")
  void malformedTokenGets401() throws Exception {
    for (String token : MALFORMED_TOKENS) {
      HttpResponse<String> change =
          requests.putJson(
              PATH_PASSWORD, token, requests.changePasswordBody("whatever-1", NEW_PASSWORD));
      assertThat(change.statusCode()).as("改密码 令牌「%s」", token).isEqualTo(401);
      assertThat(errorCode(change)).as("改密码 令牌「%s」", token).isEqualTo("UNAUTHORIZED");

      HttpResponse<String> revoke =
          requests.deleteNoBody(PATH_SESSION + UUID.randomUUID(), token, Map.of());
      assertThat(revoke.statusCode()).as("结束会话 令牌「%s」", token).isEqualTo(401);
      assertThat(errorCode(revoke)).as("结束会话 令牌「%s」", token).isEqualTo("UNAUTHORIZED");

      // 退出登录是公开的接口：畸形的 Cookie 等于没登录，是 200、空对象（ACC-I28），也不是 500
      HttpResponse<String> logout = requests.postNoBody(PATH_LOGOUT, token);
      assertThat(logout.statusCode()).as("退出登录 令牌「%s」", token).isEqualTo(200);
      assertThat(logout.body()).isEqualTo("{}");
    }
  }

  /**
   * 给一个接口发一个改状态的请求，请求头由用例指定。修改密码的正文用 {@code currentPassword} 作当前口令、 {@code NEW_PASSWORD} 作新口令，并带
   * application/json 的 Content-Type（用例显式给了别的 Content-Type 时以它为准）； 退出和结束会话没有正文。
   */
  private HttpResponse<String> sendStateChanging(
      StateChanging endpoint,
      TestAccounts.TestAccount account,
      TestAccounts.TestAccount targetSession,
      String currentPassword,
      Map<String, String> headers)
      throws Exception {
    return switch (endpoint) {
      case LOGOUT -> requests.postNoBody(PATH_LOGOUT, account.token(), headers);
      case PASSWORD -> {
        Map<String, String> withContentType = new LinkedHashMap<>();
        withContentType.put(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        withContentType.putAll(headers);
        yield requests.put(
            PATH_PASSWORD,
            account.token(),
            requests.changePasswordBody(currentPassword, NEW_PASSWORD),
            withContentType);
      }
      case REVOKE_OTHER_SESSION ->
          requests.deleteNoBody(PATH_SESSION + targetSession.sessionId(), account.token(), headers);
    };
  }

  /** 接口成功时的状态码：结束会话是 204，退出登录和修改密码是 200（接口设计第 1 章）。 */
  private static int successStatus(StateChanging endpoint) {
    return endpoint == StateChanging.REVOKE_OTHER_SESSION ? 204 : 200;
  }

  /** 解析错误响应里的错误码。 */
  private String errorCode(HttpResponse<String> response) throws Exception {
    return new ErrorResponseAssert(response, objectMapper).code();
  }

  /** 会话的撤销时间，没撤销时为 null。 */
  private Instant revokedAt(UUID sessionId) {
    return jdbcTemplate.queryForObject(
        "SELECT revoked_at FROM sessions WHERE id = ?::uuid",
        (rs, rowNum) ->
            rs.getObject("revoked_at", OffsetDateTime.class) == null
                ? null
                : rs.getObject("revoked_at", OffsetDateTime.class).toInstant(),
        sessionId.toString());
  }

  /** 用户口令的散列值：断言“密码没有变”用。 */
  private String passwordHash(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT password_hash FROM users WHERE id = ?::uuid", String.class, userId.toString());
  }
}
