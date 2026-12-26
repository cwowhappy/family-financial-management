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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * 注册接口在整条主过滤链上的行为（限流、同源检查、校验、事务）。用例是 ACC-I01 到 ACC-I13、ACC-I56、ACC-I58、ACC-I59 和 LGR-D01、LGR-D02，见
 * test-cases/账号安全.md。
 *
 * <p>注册成功就是登录（安全设计 3.3）：用户、个人账本、预置分类、会话和“登录成功”的审计日志要么都留下，要么都不留（BR-09）。 客户端的地址用 {@link TestClients}
 * 每条用例分配一个，限流的计数不会在用例之间串。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class RegistrationIntegrationTest extends AbstractIntegrationTest {

  /** 所有注册用例共同的邀请码，和 {@code IntegrationTest} 注入的一致。 */
  private static final String INVITE_CODE = "test-invite";

  /** 所有注册用例共同的合法口令：长度够、不在弱口令清单里。 */
  private static final String PASSWORD = "correct-horse-9";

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
  @DisplayName("注册成功：201、用户对象、Cookie、数据库里只有散列值和 32 字节的令牌散列，有一条登录成功的审计（ACC-I01）")
  void registerCreatesUserSessionLedgerAndCookie() throws Exception {
    address = TestClients.clientIp();
    String username = "Zhang" + suffix();

    HttpResponse<String> response =
        postJson("/api/v1/auth/register", registerBody(INVITE_CODE, username, PASSWORD, null));

    assertThat(response.statusCode()).isEqualTo(201);
    UserResponse user = objectMapper.readValue(response.body(), UserResponse.class);
    assertThat(user.username()).isEqualTo(username.toLowerCase(java.util.Locale.ROOT));
    // 昵称缺省时取“用户”加标识的后四位（Q-36 默认处理第 5 条）
    String idString = user.id().toString();
    assertThat(user.nickname()).isEqualTo("用户" + idString.substring(idString.length() - 4));
    assertThat(user.mustChangePassword()).isFalse();
    assertThat(user.createdAt()).isNotNull();
    // Cookie（SEC-I06 的属性）：明文的请求上没有 Secure
    List<String> cookies = response.headers().allValues(HttpHeaders.SET_COOKIE);
    assertThat(cookies).hasSize(1);
    assertThat(cookies.get(0)).startsWith(SessionCookies.NAME + "=");
    assertThat(cookies.get(0)).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
    assertThat(cookies.get(0)).contains("Max-Age=2592000").doesNotContain("Secure");
    // 数据库里没有明文：users 是 Argon2 的散列值，sessions 是 32 字节的令牌散列值（验收 11）
    String passwordHash =
        jdbcTemplate.queryForObject(
            "SELECT password_hash FROM users WHERE username = ?", String.class, user.username());
    assertThat(passwordHash).startsWith("$argon2id$");
    Integer tokenHashLength =
        jdbcTemplate.queryForObject(
            "SELECT octet_length(token_hash) FROM sessions WHERE user_id = ?::uuid",
            Integer.class,
            user.id().toString());
    assertThat(tokenHashLength).isEqualTo(32);
    // 有一条“登录成功”的审计日志（注册就是登录，安全设计 3.3）
    Integer loginAudits =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'LOGIN_SUCCESS'",
            Integer.class,
            user.id().toString());
    assertThat(loginAudits).isEqualTo(1);
  }

  @Test
  @DisplayName("邀请码错了是 422、ACC_INVITE_CODE_INVALID，什么都没留下；改对了重发就成功（ACC-I02）")
  void wrongInviteCodeIsRejectedAndRetryable() throws Exception {
    address = TestClients.clientIp();
    String username = "retry" + suffix();
    List<Integer> countsBefore = tableCounts();

    HttpResponse<String> rejected =
        postJson("/api/v1/auth/register", registerBody("wrong-code", username, PASSWORD, null));

    assertThat(rejected.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(rejected, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_INVITE_CODE_INVALID");
    assertThat(error.message()).isEqualTo("注册邀请码不正确");
    assertThat(tableCounts()).isEqualTo(countsBefore);

    HttpResponse<String> retried =
        postJson("/api/v1/auth/register", registerBody(INVITE_CODE, username, PASSWORD, null));

    assertThat(retried.statusCode()).isEqualTo(201);
    assertThat(tableCounts())
        .isEqualTo(
            List.of(countsBefore.get(0) + 1, countsBefore.get(1) + 1, countsBefore.get(2) + 1));
  }

  @Test
  @DisplayName("用户名不分大小写：已有之后再注册大写的同一个名字是 422、ACC_USERNAME_TAKEN（ACC-I03）")
  void usernameIsTakenIgnoringCase() throws Exception {
    address = TestClients.clientIp();
    String username = "taken" + suffix();
    testAccounts.create(username);

    HttpResponse<String> response =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, username.toUpperCase(), PASSWORD, null));

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(response, objectMapper).code())
        .isEqualTo("ACC_USERNAME_TAKEN");
  }

  @Test
  @DisplayName("用户名的格式和长度不合法是 422、VALIDATION_FAILED，明细的字段是 username（ACC-I04）")
  void malformedUsernameFailsValidation() throws Exception {
    address = TestClients.clientIp();
    // 值和这条输入会触发的校验码：长度是 SIZE，字符是 INVALID_FORMAT，缺失和空串都带 NOT_BLANK
    // （空串还会带上 SIZE 和 INVALID_FORMAT：这两个约束不跳过空串，见报告对 ACC-I04 的说明）
    record Case(String username, String expectedCodes) {}
    List<Case> cases =
        List.of(
            new Case("a1", "SIZE"),
            new Case("a".repeat(33), "SIZE"),
            new Case("1abc", "INVALID_FORMAT"),
            new Case("ab c", "INVALID_FORMAT"),
            new Case("", "NOT_BLANK,SIZE,INVALID_FORMAT"),
            new Case(null, "NOT_BLANK"));

    for (Case c : cases) {
      // 六次请求各自用自己的地址：注册限到每个地址每分钟 5 次，这条用例和限流无关
      address = TestClients.clientIp();
      HttpResponse<String> response =
          postJson(
              "/api/v1/auth/register", registerBody(INVITE_CODE, c.username(), PASSWORD, null));

      assertThat(response.statusCode()).as("用户名 %s", describe(c.username())).isEqualTo(422);
      ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
      assertThat(error.code()).as("用户名 %s", describe(c.username())).isEqualTo("VALIDATION_FAILED");
      assertThat(error.fields()).as("用户名 %s", describe(c.username())).containsOnly("username");
      assertThat(error.codes())
          .as("用户名 %s", describe(c.username()))
          .containsExactlyInAnyOrder(c.expectedCodes().split(","));
    }
  }

  @Test
  @DisplayName("口令缺失或超长是 422、VALIDATION_FAILED，明细的字段是 password（ACC-I05）")
  void malformedPasswordFailsValidation() throws Exception {
    address = TestClients.clientIp();
    record Case(String password, String expectedCode) {}
    List<Case> cases =
        List.of(
            new Case("", "NOT_BLANK"),
            new Case(null, "NOT_BLANK"),
            new Case("x".repeat(200), "SIZE"));

    for (Case c : cases) {
      HttpResponse<String> response =
          postJson(
              "/api/v1/auth/register",
              registerBody(INVITE_CODE, "pw" + suffix(), c.password(), null));

      assertThat(response.statusCode()).as("口令 %s", describe(c.password())).isEqualTo(422);
      ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
      assertThat(error.code()).as("口令 %s", describe(c.password())).isEqualTo("VALIDATION_FAILED");
      assertThat(error.fields()).as("口令 %s", describe(c.password())).containsOnly("password");
      assertThat(error.codes())
          .as("口令 %s", describe(c.password()))
          .containsExactly(c.expectedCode());
    }
  }

  @Test
  @DisplayName("常见弱口令是 422、ACC_PASSWORD_WEAK，说明“这个密码太常见，请换一个”（ACC-I06）")
  void weakPasswordIsRejected() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> response =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, "weak" + suffix(), "password", null));

    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("ACC_PASSWORD_WEAK");
    assertThat(error.message()).isEqualTo("这个密码太常见，请换一个");
  }

  @Test
  @DisplayName("口令和用户名相同（不分大小写）是 422、ACC_PASSWORD_EQUALS_USERNAME（ACC-I07）")
  void passwordEqualToUsernameIsRejected() throws Exception {
    address = TestClients.clientIp();
    String username = "self" + suffix();

    HttpResponse<String> response =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, username, username.toUpperCase(), null));

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(response, objectMapper).code())
        .isEqualTo("ACC_PASSWORD_EQUALS_USERNAME");
  }

  @Test
  @DisplayName("口令的长度按码点数算：7 个和 65 个字符不通过，32 个表情恰好 64 个码点通过（ACC-I08）")
  void passwordLengthCountsCodePoints() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> tooShort =
        postJson(
            "/api/v1/auth/register", registerBody(INVITE_CODE, "len" + suffix(), "abc1234", null));
    assertThat(tooShort.statusCode()).isEqualTo(422);
    ErrorResponseAssert shortError = new ErrorResponseAssert(tooShort, objectMapper);
    assertThat(shortError.code()).isEqualTo("VALIDATION_FAILED");
    assertThat(shortError.fields()).containsOnly("password");
    assertThat(shortError.codes()).containsExactly("SIZE");

    HttpResponse<String> tooLong =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, "lon" + suffix(), "x".repeat(65), null));
    assertThat(tooLong.statusCode()).isEqualTo(422);
    assertThat(new ErrorResponseAssert(tooLong, objectMapper).fields()).containsOnly("password");

    HttpResponse<String> emojis =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, "emo" + suffix(), "😀".repeat(32), null));
    assertThat(emojis.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("昵称超过 20 个字符是 422、VALIDATION_FAILED，明细的字段是 nickname（ACC-I09）")
  void tooLongNicknameFailsValidation() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> response =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, "nick" + suffix(), PASSWORD, "昵".repeat(21)));

    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("VALIDATION_FAILED");
    assertThat(error.fields()).containsOnly("nickname");
    assertThat(error.codes()).containsExactly("SIZE");
  }

  @Test
  @DisplayName("注册限到每个地址每分钟 5 次：前 5 次不被限流拒绝，第 6 次 429、RATE_LIMITED、带 Retry-After（ACC-I10）")
  void registerIsLimitedToFivePerMinutePerAddress() throws Exception {
    address = TestClients.clientIp();

    // 前 5 次：邀请码错的 422，说明都过了限流这一关（也不往数据库里写东西）
    for (int i = 0; i < 5; i++) {
      HttpResponse<String> response =
          postJson(
              "/api/v1/auth/register",
              registerBody("wrong-code", "lim" + suffix(), PASSWORD, null));
      assertThat(response.statusCode()).as("第 %d 次", i + 1).isEqualTo(422);
      assertThat(new ErrorResponseAssert(response, objectMapper).code())
          .as("第 %d 次", i + 1)
          .isEqualTo("ACC_INVITE_CODE_INVALID");
    }

    HttpResponse<String> limited =
        postJson(
            "/api/v1/auth/register", registerBody("wrong-code", "lim" + suffix(), PASSWORD, null));

    assertThat(limited.statusCode()).isEqualTo(429);
    assertThat(new ErrorResponseAssert(limited, objectMapper).code()).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);
  }

  @Test
  @DisplayName("同源但内容类型不是 JSON 的注册是 403、FORBIDDEN，没有创建用户（ACC-I11）")
  void nonJsonRegisterIs403() throws Exception {
    address = TestClients.clientIp();
    String username = "form" + suffix();

    HttpResponse<String> response =
        post(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, username, PASSWORD, null),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded"));

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(new ErrorResponseAssert(response, objectMapper).code()).isEqualTo("FORBIDDEN");
    assertThat(userCount(username)).isZero();
  }

  @Test
  @DisplayName("带 Sec-Fetch-Site: cross-site 的注册是 403、FORBIDDEN，没有创建用户（ACC-I12）")
  void crossSiteRegisterIs403() throws Exception {
    address = TestClients.clientIp();
    String username = "cross" + suffix();

    HttpResponse<String> response =
        post(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, username, PASSWORD, null),
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(new ErrorResponseAssert(response, objectMapper).code()).isEqualTo("FORBIDDEN");
    assertThat(userCount(username)).isZero();
  }

  @Test
  @DisplayName("正文不是合法的 JSON 是 400、BAD_REQUEST（ACC-I13）")
  void unreadableBodyIs400() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> response = postJson("/api/v1/auth/register", "{not json");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(new ErrorResponseAssert(response, objectMapper).code()).isEqualTo("BAD_REQUEST");
  }

  @Test
  @DisplayName("300 个字符的客户端截断到 255，IPv6 的地址原样存进 sessions（ACC-I56）")
  void longUserAgentIsTruncatedAndIpv6IsStored() throws Exception {
    String userAgent = "U".repeat(300);
    TestAccounts.TestAccount account = testAccounts.create("agent" + suffix());

    HttpResponse<String> response =
        login(account.username(), account.password(), userAgent, "2001:db8::1");

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> session =
        jdbcTemplate.queryForMap(
            "SELECT ip_address, user_agent FROM sessions WHERE user_id = ?::uuid AND ip_address = ?",
            account.userId().toString(),
            "2001:db8::1");
    assertThat(session.get("ip_address")).isEqualTo("2001:db8::1");
    assertThat(session.get("user_agent")).isEqualTo(userAgent.substring(0, 255));
  }

  @Test
  @DisplayName("两个请求并发注册同一个用户名：恰好一个 201，另一个 422、ACC_USERNAME_TAKEN，只有一个用户（ACC-I58）")
  void concurrentRegistrationsYieldOneCreated() throws Exception {
    String username = "race" + suffix();
    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> register =
        () -> {
          // 两个并发的请求各用自己的地址，避免限流的计数互相干扰
          barrier.await(5, TimeUnit.SECONDS);
          HttpResponse<String> response =
              postFrom(
                  TestClients.clientIp(),
                  "/api/v1/auth/register",
                  registerBody(INVITE_CODE, username, PASSWORD, null),
                  Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
          barrier.await(5, TimeUnit.SECONDS);
          return response;
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(register);
      Future<HttpResponse<String>> second = executor.submit(register);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(201, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      assertThat(new ErrorResponseAssert(rejected, objectMapper).code())
          .isEqualTo("ACC_USERNAME_TAKEN");
      assertThat(userCount(username)).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("注册和登录失败期间的日志里没有口令的明文，也没有口令的散列值（ACC-I59）")
  void passwordsNeverAppearInLogs() throws Exception {
    address = TestClients.clientIp();
    String registerPassword = "Reg-Password-1";
    String wrongPassword = "Login-Password-2";
    List<ILoggingEvent> logs = new ArrayList<>();
    Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.list = logs;
    appender.start();
    rootLogger.addAppender(appender);
    HttpResponse<String> registered;
    HttpResponse<String> failedLogin;
    try {
      registered =
          postJson(
              "/api/v1/auth/register",
              registerBody(INVITE_CODE, "log" + suffix(), registerPassword, null));
      // 再来一次登录失败：错误的口令也不进日志
      String username = objectMapper.readValue(registered.body(), UserResponse.class).username();
      failedLogin = postJson("/api/v1/auth/login", loginBody(username, wrongPassword));
    } finally {
      rootLogger.detachAppender(appender);
      appender.stop();
    }

    assertThat(registered.statusCode()).isEqualTo(201);
    assertThat(failedLogin.statusCode()).isEqualTo(422);
    assertThat(logs).isNotEmpty();
    for (String secret : List.of(registerPassword, wrongPassword, "$argon2")) {
      assertThat(logs)
          .as("日志里没有 %s", secret)
          .allSatisfy(event -> assertThat(textOf(event)).doesNotContain(secret));
    }
  }

  @Test
  @DisplayName("注册的用户有默认值的个人账本，预置分类复制了 53 行（LGR-D01、LGR-D02）")
  void personalLedgerAndPresetCategoriesAreCreated() throws Exception {
    address = TestClients.clientIp();

    HttpResponse<String> response =
        postJson(
            "/api/v1/auth/register",
            registerBody(INVITE_CODE, "ledger" + suffix(), PASSWORD, null));

    assertThat(response.statusCode()).isEqualTo(201);
    UUID userId = objectMapper.readValue(response.body(), UserResponse.class).id();
    Map<String, Object> ledger =
        jdbcTemplate.queryForMap(
            """
            SELECT l.id, l.name, l.icon, l.base_currency, l.status, lc.currency_code
            FROM ledgers l JOIN ledger_currencies lc ON lc.ledger_id = l.id
            WHERE l.owner_user_id = ?::uuid AND l.type = 'PERSONAL'
            """,
            userId.toString());
    // FS-ACC-02 第 1 步的默认值（LGR-D01）：名称、图标、本位币、启用的币种、状态
    assertThat(ledger.get("name")).isEqualTo("我的账本");
    assertThat(ledger.get("icon")).isEqualTo("default");
    assertThat(ledger.get("base_currency")).isEqualTo("CNY");
    assertThat(ledger.get("currency_code")).isEqualTo("CNY");
    assertThat(ledger.get("status")).isEqualTo("ACTIVE");
    // 预置分类复制了 53 行，都是预置的（LGR-D02，BR-09）
    Integer categories =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM categories WHERE ledger_id = ?::uuid AND is_preset",
            Integer.class,
            ((UUID) ledger.get("id")).toString());
    assertThat(categories).isEqualTo(53);
  }

  /** 从给定的地址发一个登录请求，可带 User-Agent。 */
  private HttpResponse<String> login(
      String username, String password, String userAgent, String fromAddress) throws Exception {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put(HttpHeaders.CONTENT_TYPE, "application/json");
    if (userAgent != null) {
      headers.put(HttpHeaders.USER_AGENT, userAgent);
    }
    return postFrom(fromAddress, "/api/v1/auth/login", loginBody(username, password), headers);
  }

  /** 发一个 JSON 的 POST，从这条用例自己的地址（限流按地址计数，用例之间不串）。 */
  private HttpResponse<String> postJson(String path, String jsonBody) throws Exception {
    return post(path, jsonBody, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 发一个 POST，请求头由用例指定，从这条用例自己的地址。 */
  private HttpResponse<String> post(String path, String body, Map<String, String> headers)
      throws Exception {
    return postFrom(address, path, body, headers);
  }

  /** 从给定的客户端地址发一个 POST（地址进 X-Forwarded-For，接口服务还原成客户端地址）。 */
  private HttpResponse<String> postFrom(
      String fromAddress, String path, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(path))
            .header("X-Forwarded-For", fromAddress)
            .POST(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** 组注册的请求体：传 null 的字段不出现在 JSON 里（等价于字段缺失）。 */
  private String registerBody(
      String inviteCode, String username, String password, String nickname) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (inviteCode != null) {
      body.put("inviteCode", inviteCode);
    }
    if (username != null) {
      body.put("username", username);
    }
    if (password != null) {
      body.put("password", password);
    }
    if (nickname != null) {
      body.put("nickname", nickname);
    }
    return objectMapper.writeValueAsString(body);
  }

  /** 组登录的请求体。 */
  private String loginBody(String username, String password) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("username", username);
    body.put("password", password);
    return objectMapper.writeValueAsString(body);
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  /** 全库 users、sessions、ledgers 三张表的行数（ACC-I02 用）。 */
  private List<Integer> tableCounts() {
    Integer users = jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class);
    Integer sessions = jdbcTemplate.queryForObject("SELECT count(*) FROM sessions", Integer.class);
    Integer ledgers = jdbcTemplate.queryForObject("SELECT count(*) FROM ledgers", Integer.class);
    return List.of(
        users == null ? 0 : users, sessions == null ? 0 : sessions, ledgers == null ? 0 : ledgers);
  }

  /** 某个用户名的用户行数。 */
  private int userCount(String username) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE username = ?", Integer.class, username.toLowerCase());
    return count == null ? 0 : count;
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  /** 断言消息里用的值描述：null 显示成“缺失”，长的截短。 */
  private static String describe(String value) {
    if (value == null) {
      return "缺失";
    }
    return value.length() > 12 ? value.substring(0, 12) + "…" : value;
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

  /** 错误响应的断言辅助：解析正文，读出码、说明和明细里的字段名与校验码。 */
  private static final class ErrorResponseAssert {

    private final String code;

    private final String message;

    private final List<String> codes;

    private final List<String> fields;

    ErrorResponseAssert(HttpResponse<String> response, ObjectMapper objectMapper) {
      Map<String, Object> body =
          objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
      Object codeValue = body.get("code");
      this.code = codeValue == null ? null : codeValue.toString();
      Object messageValue = body.get("message");
      this.message = messageValue == null ? null : messageValue.toString();
      List<String> detailCodes = new ArrayList<>();
      List<String> detailFields = new ArrayList<>();
      if (body.get("details") instanceof List<?> details) {
        for (Object detail : details) {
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

    List<String> codes() {
      return codes;
    }

    List<String> fields() {
      return fields;
    }
  }
}
