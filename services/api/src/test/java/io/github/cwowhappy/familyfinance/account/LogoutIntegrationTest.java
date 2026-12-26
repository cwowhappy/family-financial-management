package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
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
 * 退出登录的接口。用例是 ACC-I27 到 ACC-I29 和 ACC-I60（安全设计 3.1 第 4 条、补充说明第 3 条），见 test-cases/账号安全.md。
 *
 * <p>退出是公开的接口：没带或 Cookie 已失效也返回 200（设计 2.1 节）；必须先改密码的用户也放行（设计 2.2 节）。还没有 {@code GET
 * /users/me}，“再用原来的 Cookie 请求”先用在 test 配置下要登录的 {@code /v3/api-docs}。
 */
@IntegrationTest
class LogoutIntegrationTest extends AbstractIntegrationTest {

  /** 文档里需要登录的地址：主链上的接口文档。 */
  private static final String PROTECTED_PATH = "/v3/api-docs";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private SessionRepository sessionRepository;

  @Autowired private Clock clock;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @Test
  @DisplayName("退出登录：200、空对象，Cookie 清掉，sessions 的撤销时间有值，有一条退出登录的审计，原来的 Cookie 变成 401（ACC-I27）")
  void logoutRevokesSessionClearsCookieAndAudits() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("out" + TestNames.randomSuffix());
    assertThat(actionCount(account.userId(), "LOGOUT")).isZero();

    HttpResponse<String> response = logout(account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{}");
    // Set-Cookie 把 ffm_session 清掉：值为空、Max-Age=0
    String clearCookie = response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow();
    assertThat(clearCookie).startsWith(SessionCookies.NAME + "=;");
    assertThat(clearCookie).contains("Max-Age=0");
    // 会话被撤销
    assertThat(revokedAt(account.sessionId())).isNotNull();
    // 有一条“退出登录”的审计日志
    assertThat(actionCount(account.userId(), "LOGOUT")).isEqualTo(1);
    // 再用原来的 Cookie 请求要登录的接口是 401
    HttpResponse<String> afterLogout = requests.getWithCookie(PROTECTED_PATH, account.token());
    assertThat(afterLogout.statusCode()).isEqualTo(401);
    assertThat(afterLogout.body()).contains("\"code\":\"UNAUTHORIZED\"");
  }

  @Test
  @DisplayName("没有登录也能退出：200、空对象（ACC-I28）")
  void logoutWithoutLoginIs200() throws Exception {
    HttpResponse<String> response = logout(null);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{}");
  }

  @Test
  @DisplayName("Cookie 里是已撤销的会话：也是 200、空对象，不写审计（ACC-I29）")
  void logoutWithRevokedCookieIs200() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("revk" + TestNames.randomSuffix());
    Session session =
        sessionRepository.findByIdAndUserId(account.sessionId(), account.userId()).orElseThrow();
    session.revoke(Instant.now(clock));
    sessionRepository.save(session);

    HttpResponse<String> response = logout(account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{}");
    // 会话已经撤销过：没有新写“退出登录”的审计
    assertThat(actionCount(account.userId(), "LOGOUT")).isZero();
  }

  @Test
  @DisplayName("必须先改密码的用户也能退出登录：200、Cookie 清掉、会话撤销，原来的 Cookie 变成 401（ACC-I60）")
  void mustChangePasswordUserCanStillLogOut() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("pend" + TestNames.randomSuffix(), true);

    HttpResponse<String> response = logout(account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{}");
    assertThat(response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow())
        .startsWith(SessionCookies.NAME + "=;")
        .contains("Max-Age=0");
    assertThat(revokedAt(account.sessionId())).isNotNull();
    HttpResponse<String> afterLogout = requests.getWithCookie(PROTECTED_PATH, account.token());
    assertThat(afterLogout.statusCode()).isEqualTo(401);
    assertThat(afterLogout.body()).contains("\"code\":\"UNAUTHORIZED\"");
  }

  /** 发一个退出登录的请求；token 为空时不带 Cookie。 */
  private HttpResponse<String> logout(String token) throws Exception {
    return requests.postNoBody("/api/v1/auth/logout", token);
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

  /** 用户某个动作的审计日志行数。 */
  private int actionCount(UUID userId, String action) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = ?",
            Integer.class,
            userId.toString(),
            action);
    return count == null ? 0 : count;
  }
}
