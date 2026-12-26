package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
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
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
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
import tools.jackson.databind.ObjectMapper;

/**
 * 登录接口在整条主过滤链上的行为（校验、锁定、限流、审计、Cookie）。用例是 ACC-I14 到 ACC-I26、ACC-I61 到 ACC-I63、SEC-I05、SEC-I06
 * 和“必须先改密码 不能登录”（补充说明第 3 条），见 test-cases/账号安全.md。
 *
 * <p>已注册的用户用 {@link TestAccounts} 造（口令是已知的）；不存在的用户名直接登录。客户端的地址用 {@link TestClients}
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

  private TestRequests requests;

  /** 这条用例自己的客户端地址：限流的计数不会在用例之间串。 */
  private String address;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("用户名不分大小写：用大写登录，返回的用户名是小写的（ACC-I14）")
  void usernameIsCaseInsensitive() throws Exception {
    address = TestClients.clientIp();
    String username = "case" + TestNames.randomSuffix();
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
    TestAccounts.TestAccount account = testAccounts.create("succ" + TestNames.randomSuffix());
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
    String username = "nobody" + TestNames.randomSuffix();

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
    TestAccounts.TestAccount account = testAccounts.create("wrng" + TestNames.randomSuffix());

    HttpResponse<String> wrongPassword = login(account.username(), "not-the-password-1");
    HttpResponse<String> unknownUser =
        login("ghost" + TestNames.randomSuffix(), "not-the-password-1");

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
    TestAccounts.TestAccount account = testAccounts.create("lock" + TestNames.randomSuffix());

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
    TestAccounts.TestAccount account = testAccounts.create("expir" + TestNames.randomSuffix());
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
  @DisplayName("锁过期后继续失败（不成功登录）：第一次失败是口令错误但重新锁定，再下一次连口令对也是锁定（ACC-I19 沿用，分支评审补充）")
  void relocksAfterExpiryWhenFailuresContinue() throws Exception {
    // ACC-I19（FS-ACC-01 异常第 5 条，整条分支评审补充）：那条解锁后走的是成功登录（计数清零），
    // 这里走的是继续失败——锁过期后的第一次失败要把锁定重新武装，不然熬过第一个锁定期之后就不再有锁定
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("relck" + TestNames.randomSuffix());
    for (int i = 0; i < 5; i++) {
      login(account.username(), "wrong-" + i);
    }

    TestClock.advance(Duration.ofMinutes(15));
    HttpResponse<String> afterExpiry = login(account.username(), "wrong-again");
    assertThat(afterExpiry.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(afterExpiry, objectMapper).code())
        .isEqualTo("ACC_INVALID_CREDENTIALS");

    HttpResponse<String> relocked = login(account.username(), account.password());
    assertThat(relocked.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(relocked, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_ACCOUNT_LOCKED");
    assertThat(error.message()).contains("15");
  }

  @Test
  @DisplayName("不存在的用户名锁定方式相同：第 6 次也是 422、ACC_ACCOUNT_LOCKED、说明里有 15（ACC-I20）")
  void unknownUsernameLocksTheSameWay() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + TestNames.randomSuffix();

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
    TestAccounts.TestAccount account = testAccounts.create("reset" + TestNames.randomSuffix());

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
    String username = "ghost" + TestNames.randomSuffix();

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
  @DisplayName(
      "百分号编码的登录路径也计入限流：POST /api/v1/auth/%6Cogin 连发 21 次，第 21 次 429（分支评审补充，ACC-I22 只发正常路径）")
  void encodedLoginPathIsRateLimitedToo() throws Exception {
    // 分支评审补充（问题 2）：%6C 是小写的 l。客户端按原样发送（JDK 的 HttpClient 用 URI 的 raw path 组请求行），
    // Tomcat 的 getRequestURI 不解码（Servlet 规范），而 Spring MVC 按解码后的路径路由——第一次响应的
    // “用户名或密码错误”就是请求到了登录的控制器的证据；限流过滤器拿未解码的 URI 比较的话，编码的路径就绕过了它
    address = TestClients.clientIp();
    String username = "ghost" + TestNames.randomSuffix();
    String encodedPath = "/api/v1/auth/%6Cogin";

    HttpResponse<String> first = postLoginTo(encodedPath, username);
    assertThat(first.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(first, objectMapper).code())
        .isEqualTo("ACC_INVALID_CREDENTIALS");
    for (int i = 1; i < 20; i++) {
      // 计数到 5 之后是锁定的 422：只要都不是 429，就说明这些请求全绕过了限流
      HttpResponse<String> response = postLoginTo(encodedPath, username);
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
    }

    HttpResponse<String> limited = postLoginTo(encodedPath, username);

    assertThat(limited.statusCode()).isEqualTo(429);
    assertThat(new ErrorResponseAssert(limited, objectMapper).code()).isEqualTo("RATE_LIMITED");
  }

  @Test
  @DisplayName("限流按客户端地址各算各的：一个地址超限了，另一个地址照常登录（ACC-I23）")
  void limitsArePerClientAddress() throws Exception {
    String exhaustedAddress = TestClients.clientIp();
    String username = "ghost" + TestNames.randomSuffix();
    for (int i = 0; i <= 20; i++) {
      requests.post(
          exhaustedAddress,
          "/api/v1/auth/login",
          requests.loginBody(username, "wrong"),
          Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    }

    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("fresh" + TestNames.randomSuffix());

    HttpResponse<String> response = login(account.username(), account.password());

    assertThat(response.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("限流的窗口过了重新起算：超限的地址过了 60 秒就不再 429（ACC-I24）")
  void limitWindowRestartsAfterSixtySeconds() throws Exception {
    address = TestClients.clientIp();
    String username = "ghost" + TestNames.randomSuffix();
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
    String username = "ghost" + TestNames.randomSuffix();
    for (int i = 0; i <= 20; i++) {
      login(username, "wrong");
    }

    HttpResponse<String> crossSite =
        requests.post(
            address,
            "/api/v1/auth/login",
            requests.loginBody(username, "wrong"),
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));

    // 限流的过滤器排在同源的检查之前：先撞上的是限流
    assertThat(crossSite.statusCode()).isEqualTo(429);
    assertThat(new ErrorResponseAssert(crossSite, objectMapper).code()).isEqualTo("RATE_LIMITED");
  }

  @Test
  @DisplayName("令牌不进正文也不进日志：登录的正文里没有 Cookie 里那串，这期间的日志里也没有（ACC-I25）")
  void tokenNeverAppearsInBodyOrLogs() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("tokn" + TestNames.randomSuffix());
    HttpResponse<String> loginResponse;
    HttpResponse<String> protectedResponse;
    List<ILoggingEvent> logs;
    try (TestLogs captured = TestLogs.capturing()) {
      loginResponse = login(account.username(), account.password());
      // 还没有 GET /users/me，先用要登录的接口文档确认这个会话可用
      protectedResponse = requests.getWithCookie(PROTECTED_PATH, cookieValue(loginResponse));
      logs = captured.events();
    }

    String token = cookieValue(loginResponse);
    assertThat(loginResponse.statusCode()).isEqualTo(200);
    assertThat(loginResponse.body()).doesNotContain(token);
    assertThat(protectedResponse.statusCode()).isEqualTo(200);
    assertThat(logs).isNotEmpty();
    assertThat(logs).allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(token));
  }

  @Test
  @DisplayName("跨站的和同源但不是 JSON 的登录都是 403，没有新会话（ACC-I26）")
  void crossSiteOrNonJsonLoginIs403() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("csrf" + TestNames.randomSuffix());

    HttpResponse<String> crossSite =
        requests.post(
            address,
            "/api/v1/auth/login",
            requests.loginBody(account.username(), account.password()),
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));
    HttpResponse<String> nonJson =
        requests.post(
            address,
            "/api/v1/auth/login",
            requests.loginBody(account.username(), account.password()),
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

    HttpResponse<String> noUsername =
        requests.postJson(address, "/api/v1/auth/login", requests.loginBody(null, "whatever-1"));
    HttpResponse<String> emptyPassword =
        requests.postJson(
            address,
            "/api/v1/auth/login",
            requests.loginBody("someone" + TestNames.randomSuffix(), ""));
    HttpResponse<String> bothMissing = requests.postJson(address, "/api/v1/auth/login", "{}");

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

    HttpResponse<String> response = requests.postJson(address, "/api/v1/auth/login", "{not json");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(new ErrorResponseAssert(response, objectMapper).code()).isEqualTo("BAD_REQUEST");
  }

  @Test
  @DisplayName("格式不合法的用户名当作不存在：统一 422、ACC_INVALID_CREDENTIALS，不报校验错也不报 500（ACC-I63）")
  void invalidUsernameFormatIsGenericError() throws Exception {
    address = TestClients.clientIp();
    // 请求上没有用户名的长度上限：超过 200 个字符的也走同一个口径（服务端的 Username 拒绝它），不报校验错也不报 500
    List<String> usernames = List.of(" zhang", "1abc", "a".repeat(200), "a".repeat(300));

    for (String username : usernames) {
      HttpResponse<String> response = login(username, "whatever-1");

      assertThat(response.statusCode()).as("用户名「%s」", username).isEqualTo(422);
      ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
      assertThat(error.code()).as("用户名「%s」", username).isEqualTo("ACC_INVALID_CREDENTIALS");
    }
  }

  @Test
  @DisplayName("Cookie 的名字和属性：只有一个 ffm_session，HttpOnly、SameSite=Lax、Path=/、Max-Age=30 天（SEC-I06）")
  void cookieHasExpectedNameAndAttributes() throws Exception {
    address = TestClients.clientIp();
    TestAccounts.TestAccount account = testAccounts.create("cooki" + TestNames.randomSuffix());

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
    TestAccounts.TestAccount account = testAccounts.create("secur" + TestNames.randomSuffix());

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
    TestAccounts.TestAccount account =
        testAccounts.create("pending" + TestNames.randomSuffix(), true);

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
    return requests.postJson(address, "/api/v1/auth/login", requests.loginBody(username, password));
  }

  /** 从这条用例的地址往给定的路径发一个登录请求：路径按原样进 URI（编码和路径参数不在客户端还原）。 */
  private HttpResponse<String> postLoginTo(String path, String username) throws Exception {
    return requests.postJson(address, path, requests.loginBody(username, "wrong"));
  }

  /** 带着已有的会话 Cookie 发登录请求（认证之后的拦截用例用）。 */
  private HttpResponse<String> loginWithCookie(
      TestAccounts.TestAccount account, String username, String password) throws Exception {
    HttpRequest request =
        requests
            .builder("/api/v1/auth/login")
            .header("X-Forwarded-For", address)
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + account.token())
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(requests.loginBody(username, password)))
            .build();
    return requests.send(request);
  }

  /** 反向代理转发过来的 HTTPS 登录：地址和协议都在 X-Forwarded-* 里。 */
  private HttpResponse<String> loginViaHttpsProxy(String username, String password)
      throws Exception {
    HttpRequest request =
        requests
            .builder("/api/v1/auth/login")
            .header("X-Forwarded-For", TestClients.clientIp())
            .header("X-Forwarded-Proto", "https")
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(requests.loginBody(username, password)))
            .build();
    return requests.send(request);
  }

  /** 响应里 ffm_session 的值。 */
  private static String cookieValue(HttpResponse<String> response) {
    String cookie = response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow();
    return cookie.substring(SessionCookies.NAME.length() + 1, cookie.indexOf(';'));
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
}
