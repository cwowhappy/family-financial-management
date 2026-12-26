package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.dto.SessionListResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.SessionResponse;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import io.github.cwowhappy.familyfinance.support.TestSessions;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 会话列表和结束会话的接口（设计 2.2 节）。用例是 ACC-I40 到 ACC-I49，见 test-cases/账号安全.md。 ACC-I60（临时密码的用户也能退出）由
 * LogoutIntegrationTest 覆盖，这里不再重复。
 *
 * <p>已登录的账号用 {@link TestAccounts} 造，“换一个会话”用 {@code newSession}；撤销某个会话做用例的前提时直接用仓储。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class SessionEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 会话列表（设计 2.2 节）。 */
  private static final String PATH_SESSIONS = "/api/v1/auth/sessions";

  /** 结束会话（设计 2.2 节）。 */
  private static final String PATH_SESSION = "/api/v1/auth/sessions/";

  /** 当前用户：确认“另一个会话仍有效”用它（放行的接口，不涉及必须先改密码的拦截）。 */
  private static final String PATH_ME = "/api/v1/users/me";

  /** 列表项恰好这七个字段（ACC-I41，技术设计 2.2 节）。 */
  private static final List<String> SESSION_FIELDS =
      List.of("id", "createdAt", "lastUsedAt", "expiresAt", "ipAddress", "userAgent", "isCurrent");

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private SessionRepository sessionRepository;

  @Autowired private Clock clock;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  private TestSessions testSessions;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
    testSessions = new TestSessions(jdbcTemplate);
  }

  @Test
  @DisplayName("没有登录时会话列表是 401（ACC-I40）")
  void sessionsRequireLogin() throws Exception {
    HttpResponse<String> response = requests.getWithCookie(PATH_SESSIONS, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
  }

  @Test
  @DisplayName("会话列表只有自己的可用会话：zhang 两项、li 的不在，每项恰好七个字段，isCurrent 恰好一项（ACC-I41）")
  void listContainsOnlyOwnUsableSessions() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("zhs" + TestNames.randomSuffix());
    TestAccounts.TestAccount zhangB = testAccounts.newSession(zhang);
    TestAccounts.TestAccount li = testAccounts.create("lis" + TestNames.randomSuffix());

    HttpResponse<String> response = requests.getWithCookie(PATH_SESSIONS, zhang.token());

    assertThat(response.statusCode()).isEqualTo(200);
    SessionListResponse body = objectMapper.readValue(response.body(), SessionListResponse.class);
    // 恰好两项，都是 zhang 的，li 的不在
    assertThat(body.items()).hasSize(2);
    assertThat(body.items())
        .extracting(SessionResponse::id)
        .containsExactlyInAnyOrder(zhang.sessionId(), zhangB.sessionId());
    // 每项恰好那七个字段
    Map<String, Object> raw =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) raw.get("items");
    assertThat(items).hasSize(2);
    assertThat(items)
        .allSatisfy(
            item -> assertThat(item.keySet()).containsExactlyInAnyOrderElementsOf(SESSION_FIELDS));
    // isCurrent 为真的恰好一项，是发这次请求的会话
    assertThat(body.items())
        .extracting(SessionResponse::isCurrent)
        .containsExactlyInAnyOrder(false, true);
    assertThat(body.items())
        .filteredOn(SessionResponse::isCurrent)
        .singleElement()
        .satisfies(current -> assertThat(current.id()).isEqualTo(zhang.sessionId()));
  }

  @Test
  @DisplayName("已撤销的会话不在列表里：只返回没有撤销、没有过期的那个（ACC-I42）")
  void revokedSessionIsNotListed() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("rvl" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);
    Session session =
        sessionRepository.findByIdAndUserId(sessionB.sessionId(), account.userId()).orElseThrow();
    session.revoke(Instant.now(clock));
    sessionRepository.save(session);

    HttpResponse<String> response = requests.getWithCookie(PATH_SESSIONS, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    SessionListResponse body = objectMapper.readValue(response.body(), SessionListResponse.class);
    assertThat(body.items()).hasSize(1);
    assertThat(body.items().get(0).id()).isEqualTo(account.sessionId());
  }

  @Test
  @DisplayName("必须先改密码时，会话列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACC-I43）")
  void mustChangePasswordBlocksSessionList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("bls" + TestNames.randomSuffix(), true);

    HttpResponse<String> response = requests.getWithCookie(PATH_SESSIONS, account.token());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("没有登录时结束会话是 401（ACC-I44）")
  void revokingRequiresLogin() throws Exception {
    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + UUID.randomUUID(), null, Map.of());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
  }

  @Test
  @DisplayName("用 A 结束 B：204，用 B 请求是 401，用 A 是 200（ACC-I45）")
  void revokingOtherSessionInvalidatesIt() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("rvb" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);

    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + sessionB.sessionId(), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    assertThat(requests.getWithCookie(PATH_ME, sessionB.token()).statusCode()).isEqualTo(401);
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("结束当前的会话等同退出登录：204、Set-Cookie 清掉 ffm_session，原来的 Cookie 变成 401（ACC-I46）")
  void revokingCurrentSessionActsAsLogout() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("rvc" + TestNames.randomSuffix());

    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + account.sessionId(), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    String clearCookie = response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow();
    assertThat(clearCookie).startsWith(SessionCookies.NAME + "=;");
    assertThat(clearCookie).contains("Max-Age=0");
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("结束当前的会话也写退出的审计：动作 LOGOUT、结果 SUCCESS、地址是请求的地址；结束别的会话不写（分支评审补充，ACC-I46）")
  void revokingCurrentSessionWritesLogoutAudit() throws Exception {
    // 分支评审补充（轻微问题 4）：结束当前会话和 POST /auth/logout 语义相同（ACC-I46），审计也该一致
    String address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("rva" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);
    assertThat(logoutAudits(account.userId())).isZero();

    // 先结束别人的（自己的另一个）会话：不写退出的审计
    HttpResponse<String> other =
        requests.deleteNoBody(
            PATH_SESSION + sessionB.sessionId(),
            account.token(),
            Map.of("X-Forwarded-For", address));
    assertThat(other.statusCode()).isEqualTo(204);
    assertThat(logoutAudits(account.userId())).isZero();

    HttpResponse<String> current =
        requests.deleteNoBody(
            PATH_SESSION + account.sessionId(),
            account.token(),
            Map.of("X-Forwarded-For", address));

    assertThat(current.statusCode()).isEqualTo(204);
    assertThat(logoutAudits(account.userId())).isEqualTo(1);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            """
            SELECT action, result, ip_address FROM audit_logs
            WHERE user_id = ?::uuid AND action = 'LOGOUT'
            """,
            account.userId().toString());
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
    assertThat(audit.get("ip_address")).isEqualTo(address);
  }

  /** 用户退出登录的审计日志行数。 */
  private int logoutAudits(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'LOGOUT'",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  @Test
  @DisplayName("结束别人的会话是 404、会话不存在，正文只有统一的错误格式，对方的会话仍然有效（ACC-I47）")
  void revokingSomeoneElsesSessionIs404AndLeavesIt() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("zho" + TestNames.randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("lio" + TestNames.randomSuffix());

    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + li.sessionId(), zhang.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(404);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("NOT_FOUND");
    assertThat(error.message()).isEqualTo("会话不存在");
    // 正文只有错误格式：键恰好是统一的四个，requestId 和响应头里的一致（接口设计 5.1 节）
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    assertThat(body.keySet()).containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(ErrorResponseAssert.parse(response, objectMapper).requestId())
        .isEqualTo(response.headers().firstValue(RequestIdFilter.HEADER).orElse(null));
    // X 仍然有效
    assertThat(requests.getWithCookie(PATH_ME, li.token()).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("结束一个不存在的会话是 404：状态码、错误码和结束别人的会话一样（ACC-I48）")
  void revokingUnknownSessionIs404() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("unu" + TestNames.randomSuffix());

    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + UUID.randomUUID(), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(404);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("NOT_FOUND");
    assertThat(error.message()).isEqualTo("会话不存在");
  }

  @Test
  @DisplayName("必须先改密码时，结束会话也是 403、ACC_PASSWORD_CHANGE_REQUIRED，会话没有被结束（ACC-I49）")
  void mustChangePasswordBlocksRevoking() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("blr" + TestNames.randomSuffix(), true);
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);

    HttpResponse<String> response =
        requests.deleteNoBody(PATH_SESSION + sessionB.sessionId(), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
    // 会话 B 没有被结束：用它请求当前用户是 200（放行的接口）
    assertThat(requests.getWithCookie(PATH_ME, sessionB.token()).statusCode()).isEqualTo(200);
    assertThat(testSessions.revokedAt(sessionB.sessionId())).isNull();
  }
}
