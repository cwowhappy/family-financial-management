package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.github.cwowhappy.familyfinance.account.application.UserService;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import io.github.cwowhappy.familyfinance.support.TestSessions;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 当前用户和修改密码的接口（设计 2.2 节）。用例是 ACC-I30 到 ACC-I39、ACC-D05 和 ACC-I59 的修改密码一段， 见 test-cases/账号安全.md。
 *
 * <p>已登录的账号用 {@link TestAccounts} 造（口令已知），要“必须先改密码”的状态用 {@code create(username, true)}。 时间用 {@code
 * TestClock} 拨（ACC-D05 要把时间拨到会话过期之后）；客户端的地址用 {@link TestClients} 每条用例分配一个， 登录的限流计数不会在用例之间串。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class UserEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 当前用户（设计 2.2 节）。 */
  private static final String PATH_ME = "/api/v1/users/me";

  /** 修改密码（设计 2.2 节）。 */
  private static final String PATH_PASSWORD = "/api/v1/users/me/password";

  /** 账本列表：ACC-I35 用它确认不再被“必须先改密码”拦住。 */
  private static final String PATH_LEDGERS = "/api/v1/ledgers";

  /** ACC-I59 断言里连散列值的格式也不许出现（安全与隐私规范第 6 章）。 */
  private static final String ARGON2_PREFIX = "$argon2";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private SessionRepository sessionRepository;

  @Autowired private UserService userService;

  @Autowired private Clock clock;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  private TestSessions testSessions;

  /** 这条用例自己的客户端地址：登录的限流计数不会在用例之间串。 */
  private String address;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
    testSessions = new TestSessions(jdbcTemplate);
    address = TestClients.clientIp();
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("没有登录时当前用户是 401、UNAUTHORIZED，正文只有统一的错误格式（ACC-I30）")
  void meRequiresLogin() throws Exception {
    HttpResponse<String> response = requests.getWithCookie(PATH_ME, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
    // 正文只有错误格式：键恰好是统一的四个，requestId 和响应头里的一致（接口设计 5.1 节）
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    assertThat(body.keySet()).containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(ErrorResponseAssert.parse(response, objectMapper).requestId())
        .isEqualTo(response.headers().firstValue(RequestIdFilter.HEADER).orElse(null));
  }

  @Test
  @DisplayName("按标识批量读用户：存在的返回昵称和用户名、随机的标识不在结果里，空集合返回空列表（F-004 Task 1，成员列表的前置）")
  void listByIdsReturnsExistingUsersOnlyAndEmptyListForEmptyCollection() {
    // F-004（设计 1.6 节）：成员列表一次取齐昵称和用户名；返回的次序不做保证，调用方自己排
    TestAccounts.TestAccount first = testAccounts.create("lid" + TestNames.randomSuffix());
    TestAccounts.TestAccount second = testAccounts.create("lid" + TestNames.randomSuffix());

    List<UserResponse> found =
        userService.listByIds(List.of(first.userId(), second.userId(), UUID.randomUUID()));

    assertThat(found).hasSize(2);
    assertThat(found)
        .extracting(UserResponse::id)
        .containsExactlyInAnyOrder(first.userId(), second.userId());
    assertThat(found)
        .extracting(UserResponse::username)
        .containsExactlyInAnyOrder(first.username(), second.username());
    assertThat(found)
        .allSatisfy(user -> assertThat(user.nickname()).isEqualTo(defaultNickname(user.id())));

    // 空集合不发查询，直接返回空列表
    assertThat(userService.listByIds(List.of())).isEmpty();
  }

  @Test
  @DisplayName("当前用户返回自己的资料：标识、用户名、默认昵称、不必先改密码（ACC-I31）")
  void meReturnsCurrentUser() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("me" + TestNames.randomSuffix());

    HttpResponse<String> response = requests.getWithCookie(PATH_ME, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.id()).isEqualTo(account.userId());
    assertThat(user.username()).isEqualTo(account.username());
    assertThat(user.nickname()).isEqualTo(defaultNickname(account.userId()));
    assertThat(user.mustChangePassword()).isFalse();
    assertThat(user.createdAt()).isNotNull();
  }

  @Test
  @DisplayName("用临时密码登录后：当前用户的 mustChangePassword 是 true（ACC-I32）")
  void meShowsMustChangePassword() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tmp" + TestNames.randomSuffix(), true);

    HttpResponse<String> response = requests.getWithCookie(PATH_ME, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.mustChangePassword()).isTrue();
  }

  @Test
  @DisplayName("会话在别处被结束之后：用它请求当前用户是 401、UNAUTHORIZED（ACC-I33）")
  void endedSessionGets401() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("end" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);
    // 会话 B 在别处被结束：直接撤销它
    Session session =
        sessionRepository.findByIdAndUserId(sessionB.sessionId(), account.userId()).orElseThrow();
    session.revoke(Instant.now(clock));
    sessionRepository.save(session);

    HttpResponse<String> response = requests.getWithCookie(PATH_ME, sessionB.token());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    assertThat(body.keySet()).containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("没有登录时修改密码是 401（ACC-I34）")
  void passwordChangeRequiresLogin() throws Exception {
    HttpResponse<String> response =
        requests.putJson(
            PATH_PASSWORD, null, requests.changePasswordBody("whatever-1", "New-password-9"));

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
  }

  @Test
  @DisplayName("临时密码改成新密码：200、不再必须先改密码，当前会话有效，账本接口不再被拦（ACC-I35）")
  void tempPasswordUserCanChangePasswordAndIsNoLongerBlocked() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("chg" + TestNames.randomSuffix(), true);
    String newPassword = "New-password-9";

    HttpResponse<String> response =
        requests.putJson(
            PATH_PASSWORD,
            account.token(),
            requests.changePasswordBody(account.password(), newPassword));

    assertThat(response.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.id()).isEqualTo(account.userId());
    assertThat(user.mustChangePassword()).isFalse();
    // 当前会话仍有效（撤销的是其它会话）
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(200);
    // 不再被“必须先改密码”拦住：账本列表是 200
    assertThat(requests.getWithCookie(PATH_LEDGERS, account.token()).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("当前密码不对：422、ACC_WRONG_CURRENT_PASSWORD，密码没有变，有一条修改密码失败的审计（ACC-I36）")
  void wrongCurrentPasswordKeepsPassword() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("wrp" + TestNames.randomSuffix());
    assertThat(actionCount(account.userId(), "PASSWORD_CHANGE")).isZero();

    HttpResponse<String> response =
        requests.putJson(
            PATH_PASSWORD,
            account.token(),
            requests.changePasswordBody("wrong-current-1", "New-password-9"));

    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_WRONG_CURRENT_PASSWORD");
    assertThat(error.message()).isEqualTo("当前密码不对");
    // 密码没有变：用原来的密码登录成功
    HttpResponse<String> login =
        requests.postJson(
            address,
            "/api/v1/auth/login",
            requests.loginBody(account.username(), account.password()));
    assertThat(login.statusCode()).isEqualTo(200);
    // 有一条“修改密码”、结果失败的审计日志
    assertThat(actionCount(account.userId(), "PASSWORD_CHANGE")).isEqualTo(1);
    assertThat(failedPasswordChangeCount(account.userId())).isEqualTo(1);
  }

  @Test
  @DisplayName("新密码是常见弱口令：422、ACC_PASSWORD_WEAK，两个会话都还有效（ACC-I37）")
  void weakNewPasswordKeepsSessions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("wkp" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);

    HttpResponse<String> response =
        requests.putJson(
            PATH_PASSWORD,
            account.token(),
            requests.changePasswordBody(account.password(), "password"));

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("ACC_PASSWORD_WEAK");
    // 两个会话都还有效
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(200);
    assertThat(requests.getWithCookie(PATH_ME, sessionB.token()).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("修改成功撤销其它会话、留下当前的：B 是 401、A 是 200，B 的撤销时间有值，审计成功，旧密码登录失败新密码成功（ACC-I38）")
  void changeRevokesOtherSessionsKeepsCurrent() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("rvo" + TestNames.randomSuffix());
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);
    String newPassword = "New-password-9";

    HttpResponse<String> response =
        requests.putJson(
            PATH_PASSWORD,
            account.token(),
            requests.changePasswordBody(account.password(), newPassword));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(response.body(), UserResponse.class).mustChangePassword())
        .isFalse();
    // 用 B 请求是 401，用 A 是 200
    assertThat(requests.getWithCookie(PATH_ME, sessionB.token()).statusCode()).isEqualTo(401);
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(200);
    // sessions 里 B 的 revoked_at 有值，A 没有
    assertThat(testSessions.revokedAt(sessionB.sessionId())).isNotNull();
    assertThat(testSessions.revokedAt(account.sessionId())).isNull();
    // 审计日志“修改密码”成功
    assertThat(actionCount(account.userId(), "PASSWORD_CHANGE")).isEqualTo(1);
    assertThat(failedPasswordChangeCount(account.userId())).isZero();
    // 旧密码登录失败，新密码登录成功
    HttpResponse<String> oldPasswordLogin =
        requests.postJson(
            address,
            "/api/v1/auth/login",
            requests.loginBody(account.username(), account.password()));
    assertThat(oldPasswordLogin.statusCode()).isEqualTo(422);
    HttpResponse<String> newPasswordLogin =
        requests.postJson(
            address, "/api/v1/auth/login", requests.loginBody(account.username(), newPassword));
    assertThat(newPasswordLogin.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("跨站的和同源但不是 JSON 的修改密码都是 403，密码没有变（ACC-I39）")
  void crossSiteOrNonJsonChangeIs403() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("csf" + TestNames.randomSuffix());
    String body = requests.changePasswordBody(account.password(), "New-password-9");

    HttpResponse<String> crossSite =
        requests.put(
            PATH_PASSWORD,
            account.token(),
            body,
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
    HttpResponse<String> nonJson =
        requests.put(
            PATH_PASSWORD,
            account.token(),
            body,
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    assertThat(crossSite.statusCode()).isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(crossSite, objectMapper)).isEqualTo("FORBIDDEN");
    assertThat(nonJson.statusCode()).isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(nonJson, objectMapper)).isEqualTo("FORBIDDEN");
    // 密码没有变：用原来的密码登录成功
    HttpResponse<String> login =
        requests.postJson(
            address,
            "/api/v1/auth/login",
            requests.loginBody(account.username(), account.password()));
    assertThat(login.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("会话过期之后：用它请求当前用户是 401（ACC-D05）")
  void expiredSessionGets401() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("exp" + TestNames.randomSuffix());

    // 把时间拨到过期时刻之后：会话不再可用
    TestClock.advance(Duration.ofDays(30).plusSeconds(1));
    HttpResponse<String> response = requests.getWithCookie(PATH_ME, account.token());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("UNAUTHORIZED");
  }

  @Test
  @DisplayName("注册、登录失败、修改密码各用一个不同的密码，日志里没有出现任何一个密码，也没有散列值（ACC-I59 的修改密码一段）")
  void passwordsNeverAppearInLogsOnPasswordChange() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("log" + TestNames.randomSuffix());
    String wrongCurrent = "Wrong-current-1";
    String newPassword = "New-password-2";
    HttpResponse<String> failedChange;
    HttpResponse<String> changed;
    List<ILoggingEvent> logs;
    try (TestLogs captured = TestLogs.capturing()) {
      // 当前密码不对：审计失败，抛 WrongCurrentPasswordException
      failedChange =
          requests.putJson(
              PATH_PASSWORD,
              account.token(),
              requests.changePasswordBody(wrongCurrent, newPassword));
      // 修改成功
      changed =
          requests.putJson(
              PATH_PASSWORD,
              account.token(),
              requests.changePasswordBody(account.password(), newPassword));
      logs = captured.events();
    }

    assertThat(failedChange.statusCode()).isEqualTo(422);
    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(logs).isNotEmpty();
    for (String secret : List.of(account.password(), wrongCurrent, newPassword, ARGON2_PREFIX)) {
      assertThat(logs)
          .as("日志里没有 %s", secret)
          .allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(secret));
    }
  }

  /** 默认昵称：“用户”加标识字符串的后四位（Q-36 默认处理第 5 条）。 */
  private static String defaultNickname(UUID userId) {
    String idString = userId.toString();
    return "用户" + idString.substring(idString.length() - 4);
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

  /** 用户修改密码失败（结果 FAILURE）的审计日志行数。 */
  private int failedPasswordChangeCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'PASSWORD_CHANGE' AND result = 'FAILURE'",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }
}
