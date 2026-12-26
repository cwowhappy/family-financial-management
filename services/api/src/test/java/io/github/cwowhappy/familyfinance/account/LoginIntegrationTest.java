package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 登录接口在整条主过滤链上的行为（校验、锁定、限流、审计、Cookie）。用例是 ACC-I14 到 ACC-I26、ACC-I61 到 ACC-I63、SEC-I05、SEC-I06
 * 和“必须先改密码 不能登录”（补充说明第 3 条），见 test-cases/账号安全.md。
 *
 * <p>已注册的用户用 {@link TestAccounts} 造（口令是已知的）；不存在 的用户名直接登录。客户端的地址用 {@link TestClients}
 * 每条用例分配一个，限流的计数不会在用例之间串。时间的推移用 {@code TestClock} 拨。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class LoginIntegrationTest extends AbstractIntegrationTest {

  /** 文档里需要登录的地址：主链上的接口文档。 */
  private static final String PROTECTED_PATH = "/v3/api-docs";

  /** 限流的窗口：60 秒（设计 5.2 节）。 */
  private static final Duration RATE_LIMIT_WINDOW = Duration.ofSeconds(60);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private final HttpClient client = HttpClient.newHttpClient();

  /** 这条用例自己的客户端地址：限流的计数不会在用例之间串。 */
  private String address;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("用户名不分大小写：用大写登录，返回的用户名是小写的（ACC-I14）")
  void usernameIsCaseInsensitive() throws Exception {
    address = TestClients.clientIp();
    String username = "case" + suffix();
    TestAccounts.TestAccount account = testAccounts.create(username);

    HttpResponse<String> response = login(username.toUpperCase(), account.password());

    assertThat(response.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.username()).isEqualTo(username);
    assertThat(user.id()).isEqualTo(account.userId());
  }

  @Test
  @DisplayName("登录成功：200、用户对象、新的 Cookie，sessions 多一行，有一条登录成功的审计（ACC-I15）")
  void loginSetsCookieAndAuditsSuccess() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("succ" + suffix());
    assertThat(sessionCount(account.userId())).isEqualTo(1);
    assertThat(actionCount(account.userId(), "LOGIN_SUCCESS")).isZero();

    HttpResponse<String> response = login(account.username(), account.password());

    assertThat(response.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.id()).isEqualTo(account.userId());
    assertThat(user.mustChangePassword()).isFalse();
    List<String> cookies = response.headers().allValues(HttpHeaders.SET_COOKIE);
    assertThat(cookies).hasSize(1);
    assertThat(cookies.get(0)).startsWith(SessionCookies.NAME + "=");
    assertThat(sessionCount(account.userId())).isEqualTo(2);
    assertThat(actionCount(account.userId(), "LOGIN_SUCCESS")).isEqualTo(1);
  }

  @Test
  @DisplayName("用户名不存在：422、ACC_INVALID_CREDENTIALS，审计一条登录失败（用户为空、对象是输入的用户名、带地址）（ACC-I16）")
  void unknownUsernameGivesGenericErrorAndAudits() throws Exception {
    address = TestClients.clientIp();
    String username = "nobody" + suffix();

    HttpResponse<String> response = login(username, "whatever-1");

    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_INVALID_CREDENTIALS");
    assertThat(error.message()).isEqualTo("用户名或密码错误");
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            """
            SELECT user_id, action, target, result, ip_address FROM audit_logs
            WHERE user_id IS NULL AND target = ? AND action = 'LOGIN_FAILURE'
            """,
            username);
    assertThat(audit.get("result")).isEqualTo("FAILURE");
    assertThat(audit.get("ip_address")).isEqualTo(address);
  }

  @Test
  @DisplayName("口令错误和用户名不存在是同一个错误（除 requestId 外完全一样），审计的用户是账号本身（ACC-I17）")
  void wrongPasswordGivesSameErrorAsUnknownUsername() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("wrng" + suffix());

    HttpResponse<String> wrongPassword = login(account.username(), "not-the-password-1");
    HttpResponse<String> unknownUser = login("ghost" + suffix(), "not-the-password-1");

    assertThat(wrongPassword.statusCode()).isEqualTo(422);
    assertThat(unknownUser.statusCode()).isEqualTo(422);
    ErrorResponseAssert wrongError = new ErrorResponseAssert(wrongPassword, objectMapper);
    ErrorResponseAssert unknownError = new ErrorResponseAssert(unknownUser, objectMapper);
    assertThat(wrongError.code()).isEqualTo(unknownError.code());
    assertThat(wrongError.message()).isEqualTo(unknownError.message());
    assertThat(wrongError.details()).isEqualTo(unknownError.details());
    // 审计日志的用户是这个账号
    Integer audits =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'LOGIN_FAILURE'",
            Integer.class,
            account.userId().toString());
    assertThat(audits).isEqualTo(1);
  }

  @Test
  @DisplayName("连续 5 次口令错之后锁定：第 6 次口令对也是 422、ACC_ACCOUNT_LOCKED，说明里有 15，没有新会话，审计 6 条登录失败（ACC-I18）")
  void fiveFailuresLockEvenWithCorrectPassword() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("lock" + suffix());

    for (int i = 0; i < 5; i++) {
      HttpResponse<String> response = login(account.username(), "wrong-" + i);
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
      assertThat(new ErrorResponseAssert(response, objectMapper).code())
          .as("第 %d 次", i + 1)
          .isEqualTo("ACC_INVALID_CREDENTIALS");
    }
    HttpResponse<String> locked = login(account.username(), account.password());

    assertThat(locked.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(locked, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_ACCOUNT_LOCKED");
    assertThat(error.message()).contains("15");
    assertThat(sessionCount(account.userId())).isEqualTo(1);
    assertThat(actionCount(account.userId(), "LOGIN_FAILURE")).isEqualTo(6);
  }

  @Test
  @DisplayName("锁定 15 分钟后解除：用正确的口令登录成功，失败的计数清零（ACC-I19）")
  void lockExpiresAfterFifteenMinutes() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("expir" + suffix());
    for (int i = 0; i < 5; i++) {
      login(account.username(), "wrong-" + i);
    }

    TestClock.advance(Duration.ofMinutes(15));
    HttpResponse<String> unlocked = login(account.username(), account.password());

    assertThat(unlocked.statusCode()).isEqualTo(200);
    // 计数清零：再来一次口令错，还是“用户名或密码错误”，不是锁定
    HttpResponse<String> nextFailure = login(account.username(), "wrong-again");
    assertThat(nextFailure.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(nextFailure, objectMapper).code())
        .isEqualTo("ACC_INVALID_CREDENTIALS");
  }

  @Test
  @DisplayName("不存在的用户名锁定方式相同：第 6 次也是 422、ACC_ACCOUNT_LOCKED、说明里有 15（ACC-I20）")
  void unknownUsernameLocksTheSameWay() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + suffix();

    for (int i = 0; i < 5; i++) {
      HttpResponse<String> response = login(username, "wrong-" + i);
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
      assertThat(new ErrorResponseAssert(response, objectMapper).code())
          .as("第 %d 次", i + 1)
          .isEqualTo("ACC_INVALID_CREDENTIALS");
    }
    HttpResponse<String> locked = login(username, "wrong-5");

    assertThat(locked.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(locked, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_ACCOUNT_LOCKED");
    assertThat(error.message()).contains("15");
  }

  @Test
  @DisplayName("登录成功清零失败的计数：成功之后从第 5 次失败才锁定（ACC-I21）")
  void successResetsFailureCount() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("reset" + suffix());

    for (int i = 0; i < 3; i++) {
      login(account.username(), "wrong-" + i);
    }
    HttpResponse<String> success = login(account.username(), account.password());
    assertThat(success.statusCode()).isEqualTo(200);

    // 重新数：前 4 次（计数 0 到 4）都是“用户名或密码错误”；和 ACC-I18 的次序一致，
    // 第 5 次失败本身也是 INVALID_CREDENTIALS（它在这次尝试里把计数推到 5 并锁定），再下一次才是锁定
    for (int i = 0; i < 5; i++) {
      HttpResponse<String> response = login(account.username(), "again-" + i);
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
      assertThat(new ErrorResponseAssert(response, objectMapper).code())
          .as("第 %d 次", i + 1)
          .isEqualTo("ACC_INVALID_CREDENTIALS");
    }
    HttpResponse<String> locked = login(account.username(), "again-5");
    assertThat(new ErrorResponseAssert(locked, objectMapper).code())
        .isEqualTo("ACC_ACCOUNT_LOCKED");
  }

  @Test
  @DisplayName("登录限到每个地址每分钟 20 次：前 20 次不被限流拒绝，第 21 次 429、RATE_LIMITED、带 Retry-After（ACC-I22）")
  void loginIsLimitedToTwentyPerMinutePerAddress() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + suffix();

    for (int i = 0; i < 20; i++) {
      HttpResponse<String> response = login(username, "wrong");
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
    }
    HttpResponse<String> limited = login(username, "wrong");

    assertThat(limited.statusCode()).isEqualTo(429);
    assertThat(new ErrorResponseAssert(limited, objectMapper).code()).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);
  }

  @Test
  @DisplayName("限流按客户端地址各算各的：一个地址超限了，另一个地址照常登录（ACC-I23）")
  void limitsArePerClientAddress() throws Exception {
    String exhaustedAddress = TestClients.clientIp();
    String username = "ghost" + suffix();
    for (int i = 0; i <= 20; i++) {
      postFrom(
          exhaustedAddress,
          loginBody(username, "wrong"),
          Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    }

    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("fresh" + suffix());

    HttpResponse<String> response = login(account.username(), account.password());

    assertThat(response.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("限流的窗口过了重新起算：超限的地址过了 60 秒就不再 429（ACC-I24）")
  void limitWindowRestartsAfterSixtySeconds() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + suffix();
    for (int i = 0; i <= 20; i++) {
      login(username, "wrong");
    }
    HttpResponse<String> stillLimited = login(username, "wrong");
    assertThat(stillLimited.statusCode()).isEqualTo(429);

    TestClock.advance(RATE_LIMIT_WINDOW.plusSeconds(1));
    HttpResponse<String> restarted = login(username, "wrong");

    // 同一个用户名还在计数的锁定期里，所以是 422 的锁定，不是 429 的限流
    assertThat(restarted.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(restarted, objectMapper).code())
        .isEqualTo("ACC_ACCOUNT_LOCKED");
  }

  @Test
  @DisplayName("限流先于同源的检查：额度耗尽的地址上发跨站的登录，是 429 而不是 403")
  void rateLimitPrecedesSameOriginCheck() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + suffix();
    for (int i = 0; i <= 20; i++) {
      login(username, "wrong");
    }

    HttpResponse<String> crossSite =
        postWithHeaders(
            loginBody(username, "wrong"),
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));

    // 限流的过滤器排在同源的检查之前：先撞上的是限流
    assertThat(crossSite.statusCode()).isEqualTo(429);
    assertThat(new ErrorResponseAssert(crossSite, objectMapper).code()).isEqualTo("RATE_LIMITED");
  }

  @Test
  @DisplayName("令牌不进正文也不进日志：登录的正文里没有 Cookie 里那串，这期间的日志里也没有（ACC-I25）")
  void tokenNeverAppearsInBodyOrLogs() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("tokn" + suffix());
    List<ILoggingEvent> logs = new ArrayList<>();
    Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.list = logs;
    appender.start();
    rootLogger.addAppender(appender);
    HttpResponse<String> loginResponse;
    HttpResponse<String> protectedResponse;
    try {
      loginResponse = login(account.username(), account.password());
      // 还没有 GET /users/me，先用要登录的接口文档确认这个会话可用
      protectedResponse = getWithCookie(PROTECTED_PATH, cookieValue(loginResponse));
    } finally {
      rootLogger.detachAppender(appender);
      appender.stop();
    }

    String token = cookieValue(loginResponse);
    assertThat(loginResponse.statusCode()).isEqualTo(200);
    assertThat(loginResponse.body()).doesNotContain(token);
    assertThat(protectedResponse.statusCode()).isEqualTo(200);
    assertThat(logs).isNotEmpty();
    assertThat(logs).allSatisfy(event -> assertThat(textOf(event)).doesNotContain(token));
  }

  @Test
  @DisplayName("跨站的和同源但不是 JSON 的登录都是 403，没有新会话（ACC-I26）")
  void crossSiteOrNonJsonLoginIs403() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("csrf" + suffix());
    Map<String, String> json = Map.of(HttpHeaders.CONTENT_TYPE, "application/json");

    HttpResponse<String> crossSite =
        postWithHeaders(
            loginBody(account.username(), account.password()),
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));
    HttpResponse<String> nonJson =
        postWithHeaders(
            loginBody(account.username(), account.password()),
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    assertThat(crossSite.statusCode()).isEqualTo(403);
    assertThat(new ErrorResponseAssert(crossSite, objectMapper).code()).isEqualTo("FORBIDDEN");
    assertThat(nonJson.statusCode()).isEqualTo(403);
    assertThat(new ErrorResponseAssert(nonJson, objectMapper).code()).isEqualTo("FORBIDDEN");
    assertThat(sessionCount(account.userId())).isEqualTo(1);
  }

  @Test
  @DisplayName("登录的必填字段缺失是 422、VALIDATION_FAILED，明细的字段和 NOT_BLANK 一一对应（ACC-I61）")
  void malformedLoginFailsValidation() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> noUsername = postJson(loginBody(null, "whatever-1"));
    HttpResponse<String> emptyPassword = postJson(loginBody("someone" + suffix(), ""));
    HttpResponse<String> bothMissing = postJson("{}");

    ErrorResponseAssert noUsernameError = new ErrorResponseAssert(noUsername, objectMapper);
    assertThat(noUsername.statusCode()).isEqualTo(422);
    assertThat(noUsernameError.code()).isEqualTo("VALIDATION_FAILED");
    assertThat(noUsernameError.fields()).containsOnly("username");
    assertThat(noUsernameError.codes()).containsExactly("NOT_BLANK");

    ErrorResponseAssert emptyPasswordError = new ErrorResponseAssert(emptyPassword, objectMapper);
    assertThat(emptyPassword.statusCode()).isEqualTo(422);
    assertThat(emptyPasswordError.fields()).containsOnly("password");
    assertThat(emptyPasswordError.codes()).containsExactly("NOT_BLANK");

    ErrorResponseAssert bothError = new ErrorResponseAssert(bothMissing, objectMapper);
    assertThat(bothMissing.statusCode()).isEqualTo(422);
    assertThat(bothError.fields()).containsExactlyInAnyOrder("username", "password");
    assertThat(bothError.codes()).containsOnly("NOT_BLANK");
  }

  @Test
  @DisplayName("登录的正文不是合法的 JSON 是 400、BAD_REQUEST（ACC-I62）")
  void unreadableLoginBodyIs400() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> response = postJson("{not json");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(new ErrorResponseAssert(response, objectMapper).code()).isEqualTo("BAD_REQUEST");
  }

  @Test
  @DisplayName("格式不合法的用户名当作不存在：统一 422、ACC_INVALID_CREDENTIALS，不报校验错也不报 500（ACC-I63）")
  void invalidUsernameFormatIsGenericError() throws Exception {
    address = TestClients.clientIp();
    List<String> usernames = List.of(" zhang", "1abc", "a".repeat(200));

    for (String username : usernames) {
      HttpResponse<String> response = login(username, "whatever-1");

      assertThat(response.statusCode()).as("用户名 %s", describe(username)).isEqualTo(422);
      ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
      assertThat(error.code())
          .as("用户名 %s", describe(username))
          .isEqualTo("ACC_INVALID_CREDENTIALS");
    }
  }

  @Test
  @DisplayName("Cookie 的名字和属性：只有一个 ffm_session，HttpOnly、SameSite=Lax、Path=/、Max-Age=30 天（SEC-I06）")
  void cookieHasExpectedNameAndAttributes() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("cooki" + suffix());

    HttpResponse<String> response = login(account.username(), account.password());

    List<String> cookies = response.headers().allValues(HttpHeaders.SET_COOKIE);
    assertThat(cookies).hasSize(1);
    assertThat(cookies.get(0))
        .startsWith(SessionCookies.NAME + "=")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Path=/")
        .contains("Max-Age=2592000")
        .doesNotContain("Secure");
  }

  @Test
  @DisplayName("Cookie 的 Secure 只在 HTTPS 上有：明文的登录没有，X-Forwarded-Proto 是 https 的有（SEC-I05）")
  void secureCookieOnlyOverHttps() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("secur" + suffix());

    HttpResponse<String> plain = login(account.username(), account.password());
    HttpResponse<String> viaHttps = loginViaHttpsProxy(account.username(), account.password());

    assertThat(plain.statusCode()).isEqualTo(200);
    assertThat(plain.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow())
        .doesNotContain("Secure");
    assertThat(viaHttps.statusCode()).isEqualTo(200);
    assertThat(viaHttps.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow())
        .contains("Secure");
  }

  @Test
  @DisplayName("必须先改密码的用户带着会话访问登录接口是 403、ACC_PASSWORD_CHANGE_REQUIRED（补充说明第 3 条，设计 2.2 节）")
  void mustChangePasswordBlocksLogin() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("pending" + suffix(), true);

    // 带着这个用户的会话 Cookie：认证之后落在“必须先改密码”的状态，登录不在放行之列；
    // 不带 Cookie 的登录（用临时密码重新登录）照样放行，不然这类用户永远进不来
    HttpResponse<String> response =
        loginWithCookie(account, account.username(), account.password());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(new ErrorResponseAssert(response, objectMapper).code())
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
  }

  /** 从这条用例的地址发一个登录请求。 */
  private HttpResponse<String> login(String username, String password) throws Exception {
    return postJson(loginBody(username, password));
  }

  /** 带着已有的会话 Cookie 发登录请求（认证之后的拦截用例用）。 */
  private HttpResponse<String> loginWithCookie(
      TestAccounts.TestAccount account, String username, String password) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri("/api/v1/auth/login"))
            .header("X-Forwarded-For", address)
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + account.token())
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(loginBody(username, password)))
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个 JSON 的 POST，从这条用例自己的地址（限流按地址计数，用例之间不串）。 */
  private HttpResponse<String> postJson(String jsonBody) throws Exception {
    return postWithHeaders(jsonBody, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 发一个 POST，请求头由用例指定，从这条用例自己的地址。 */
  private HttpResponse<String> postWithHeaders(String body, Map<String, String> headers)
      throws Exception {
    return postFrom(address, body, headers);
  }

  /** 从给定的客户端地址发一个 POST（地址进 X-Forwarded-For，接口服务还原成客户端地址）。 */
  private HttpResponse<String> postFrom(
      String fromAddress, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri("/api/v1/auth/login"))
            .header("X-Forwarded-For", fromAddress)
            .POST(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** 反向代理转发过来的 HTTPS 登录：地址和协议都在 X-Forwarded-* 里。 */
  private HttpResponse<String> loginViaHttpsProxy(String username, String password)
      throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri("/api/v1/auth/login"))
            .header("X-Forwarded-For", TestClients.clientIp())
            .header("X-Forwarded-Proto", "https")
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(loginBody(username, password)))
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个带会话 Cookie 的 GET。 */
  private HttpResponse<String> getWithCookie(String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token)
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 响应里 ffm_session 的值。 */
  private static String cookieValue(HttpResponse<String> response) {
    String cookie = response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow();
    return cookie.substring(SessionCookies.NAME.length() + 1, cookie.indexOf(';'));
  }

  /** 组登录的请求体：传 null 的字段不出现在 JSON 里（等价于字段缺失）。 */
  private String loginBody(String username, String password) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (username != null) {
      body.put("username", username);
    }
    if (password != null) {
      body.put("password", password);
    }
    return objectMapper.writeValueAsString(body);
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  /** 用户的会话行数。 */
  private int sessionCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM sessions WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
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

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  /** 断言消息里用的值描述：长的截短，空格可见。 */
  private static String describe(String value) {
    if (value.length() > 12) {
      return value.substring(0, 12) + "…";
    }
    return value.replace(" ", "␣");
  }

  /** 日志事件的内容：消息和异常的文字。 */
  private static String textOf(ILoggingEvent event) {
    StringBuilder text = new StringBuilder(event.getFormattedMessage());
    IThrowableProxy throwable = event.getThrowableProxy();
    if (throwable != null) {
      text.append(throwable.getClassName()).append(throwable.getMessage());
    }
    return text.toString();
  }

  /** 错误响应的断言辅助：解析正文，读出码、说明和明细。 */
  private static final class ErrorResponseAssert {

    private final String code;

    private final String message;

    private final String details;

    private final List<String> codes;

    private final List<String> fields;

    ErrorResponseAssert(HttpResponse<String> response, ObjectMapper objectMapper) {
      Map<String, Object> body =
          objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
      Object codeValue = body.get("code");
      this.code = codeValue == null ? null : codeValue.toString();
      Object messageValue = body.get("message");
      this.message = messageValue == null ? null : messageValue.toString();
      Object detailsValue = body.get("details");
      this.details = detailsValue == null ? null : detailsValue.toString();
      List<String> detailCodes = new ArrayList<>();
      List<String> detailFields = new ArrayList<>();
      if (detailsValue instanceof List<?> detailList) {
        for (Object detail : detailList) {
          if (detail instanceof Map<?, ?> item) {
            Object itemCode = item.get("code");
            if (itemCode != null) {
              detailCodes.add(itemCode.toString());
            }
            Object itemField = item.get("field");
            if (itemField != null) {
              detailFields.add(itemField.toString());
            }
          }
        }
      }
      this.codes = List.copyOf(detailCodes);
      this.fields = List.copyOf(detailFields);
    }

    String code() {
      return code;
    }

    String message() {
      return message;
    }

    String details() {
      return details;
    }

    List<String> codes() {
      return codes;
    }

    List<String> fields() {
      return fields;
    }
  }
}
