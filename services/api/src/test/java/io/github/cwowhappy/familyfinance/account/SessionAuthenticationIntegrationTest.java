package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 会话认证的集成测试：整条主过滤链（同源的检查、会话认证、必须先改密码的拦截和授权规则）在真实的 Servlet 环境里跑（决策 01，设计 2.4 节）。用例是
 * ACC-I01、ACC-I43、ACC-I55、ACC-D04 的相关部分，见 test-cases/账号安全.md。
 *
 * <p>需要登录的地址用 {@code /v3/api-docs}（test 配置下要登录）：{@code /api/v1/test/**} 被测试专用的 安全配置放行，不经主链。时间的推移用
 * {@code TestClock} 拨；用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class SessionAuthenticationIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0，和 TestClock 的初始时间一致。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  /** 需要登录的地址：主链上的接口文档。 */
  private static final String PROTECTED_PATH = "/v3/api-docs";

  @Value("${local.server.port}")
  private int port;

  @Autowired private SessionRepository sessionRepository;

  @Autowired private TestAccounts testAccounts;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("带有效会话的 Cookie 能访问要登录的接口（ACC-I01 的一部分）")
  void validCookieAuthenticates() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("auth" + randomSuffix());

    HttpResponse<String> response = get(PROTECTED_PATH, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"openapi\"");
  }

  @ParameterizedTest(name = "Cookie 的值是“{0}”")
  @MethodSource("malformedTokens")
  @DisplayName("畸形的令牌是 401，不是 500，日志里没有令牌（ACC-I55）")
  void malformedTokensGet401Not500(String token) throws Exception {
    List<ILoggingEvent> logs = new ArrayList<>();

    HttpResponse<String> response = sendCapturingLogs(logs, () -> get(PROTECTED_PATH, token));

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.body()).contains("\"code\":\"UNAUTHORIZED\"");
    // 未登录的告警已降为不带异常对象、不带堆栈的 DEBUG（F-002 遗留 15：未登录探活是常态路径），
    // 畸形令牌是常态输入，这条流程里不再有告警；任何一条日志的内容里都没有令牌（CLAUDE.md：令牌不进日志）
    assertThat(logs).noneMatch(event -> event.getLevel() == Level.WARN);
    if (!token.isEmpty()) {
      assertThat(logs).allSatisfy(event -> assertThat(textOf(event)).doesNotContain(token));
    }
  }

  /** ACC-I55 的表：空串、含不是 base64url 的字符、解码后不是 32 个字节、超过 200 个字符的乱码。 */
  static Stream<String> malformedTokens() {
    return Stream.of("", "$$not-base64url$$", "A".repeat(40), "garbage!".repeat(30));
  }

  @Test
  @DisplayName("撤销或过期的会话是 401")
  void revokedOrExpiredSessionGets401() throws Exception {
    TestAccounts.TestAccount revoked = testAccounts.create("revoked" + randomSuffix());
    Session session =
        sessionRepository.findByIdAndUserId(revoked.sessionId(), revoked.userId()).orElseThrow();
    session.revoke(Instant.now(clock));
    sessionRepository.save(session);
    TestAccounts.TestAccount expired = testAccounts.create("expired" + randomSuffix());

    HttpResponse<String> afterRevoke = get(PROTECTED_PATH, revoked.token());
    assertThat(afterRevoke.statusCode()).isEqualTo(401);
    assertThat(afterRevoke.body()).contains("\"code\":\"UNAUTHORIZED\"");

    // 把时间拨到过期时刻之后：会话不再可用
    TestClock.set(T0.plus(Session.LIFETIME).plusSeconds(1));
    HttpResponse<String> afterExpiry = get(PROTECTED_PATH, expired.token());
    assertThat(afterExpiry.statusCode()).isEqualTo(401);
    assertThat(afterExpiry.body()).contains("\"code\":\"UNAUTHORIZED\"");
  }

  @Test
  @DisplayName("必须先改密码时，不在放行之列的接口是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACC-I43 的一部分）")
  void mustChangePasswordAllowsOnlyThreeEndpoints() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("pending" + randomSuffix(), true);

    HttpResponse<String> response = get(PROTECTED_PATH, account.token());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).contains("\"code\":\"ACC_PASSWORD_CHANGE_REQUIRED\"");
  }

  @ParameterizedTest(name = "{0} {1}")
  @CsvSource({
    "GET, /api/v1/users/me/",
    "GET, /api/v1/Users/me",
    "POST, /api/v1/users/me",
    "GET, /api/v1/users/me/password",
    "GET, /api/v1/auth/logout",
  })
  @DisplayName("必须先改密码时，放行路径的变体（尾斜杠、大小写、换方法）也是 403、ACC_PASSWORD_CHANGE_REQUIRED")
  void variantsOfTheAllowedEndpointsAreBlockedWhenPasswordChangeRequired(String method, String path)
      throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("variant" + randomSuffix(), true);

    HttpResponse<String> response = send(method, path, account.token());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).contains("\"code\":\"ACC_PASSWORD_CHANGE_REQUIRED\"");
  }

  @Test
  @DisplayName("满一分钟才顺延：顺延后写库并续 Cookie，不满一分钟什么都不发生（ACC-D04）")
  void sessionIsExtendedAtMostOnceAMinute() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("extend" + randomSuffix());

    // 刚签发的会话：请求成功，但距最近使用不满一分钟，不写库也不续 Cookie
    HttpResponse<String> first = get(PROTECTED_PATH, account.token());
    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(first.headers().firstValue(HttpHeaders.SET_COOKIE)).isEmpty();
    assertThat(sessionTimes(account.sessionId()))
        .isEqualTo(new SessionTimes(T0, T0.plus(Session.LIFETIME)));

    // 满一分钟：last_used_at 是新时间、expires_at 是它加 30 天，响应带续期的 Set-Cookie
    TestClock.advance(Duration.ofMinutes(1));
    HttpResponse<String> second = get(PROTECTED_PATH, account.token());
    assertThat(second.statusCode()).isEqualTo(200);
    assertThat(second.headers().firstValue(HttpHeaders.SET_COOKIE))
        .hasValueSatisfying(cookie ->
            assertThat(cookie)
                .startsWith(SessionCookies.NAME + "=" + account.token())
                .contains("Max-Age=2592000")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                // 明文的请求上续期的 Cookie 不带 Secure
                .doesNotContain("Secure"));
    SessionTimes extended =
        new SessionTimes(
            T0.plus(Duration.ofMinutes(1)), T0.plus(Duration.ofMinutes(1)).plus(Session.LIFETIME));
    assertThat(sessionTimes(account.sessionId())).isEqualTo(extended);

    // 同一分钟内的第二次请求：不再顺延，也不带 Set-Cookie
    HttpResponse<String> third = get(PROTECTED_PATH, account.token());
    assertThat(third.statusCode()).isEqualTo(200);
    assertThat(third.headers().firstValue(HttpHeaders.SET_COOKIE)).isEmpty();
    assertThat(sessionTimes(account.sessionId())).isEqualTo(extended);
  }

  @Test
  @DisplayName("请求头说是 HTTPS 时 Cookie 带 Secure")
  void forwardedProtoMakesCookieSecure() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("secure" + randomSuffix());
    TestClock.advance(Duration.ofMinutes(1)); // 满一分钟，这次请求会续 Cookie

    HttpResponse<String> response = getViaHttpsProxy(PROTECTED_PATH, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue(HttpHeaders.SET_COOKIE))
        .hasValueSatisfying(cookie ->
            assertThat(cookie)
                .startsWith(SessionCookies.NAME + "=" + account.token())
                .contains("Secure"));
  }

  /** ACC-I55 的日志断言里有没有令牌，看消息和异常的内容。 */
  private static String textOf(ILoggingEvent event) {
    StringBuilder text = new StringBuilder(event.getFormattedMessage());
    IThrowableProxy throwable = event.getThrowableProxy();
    if (throwable != null) {
      text.append(throwable.getClassName()).append(throwable.getMessage());
    }
    return text.toString();
  }

  /** 挂上捕获日志的 appender 发请求，日志事件存进给定的列表，返回响应。 */
  private HttpResponse<String> sendCapturingLogs(List<ILoggingEvent> logs, LogRequest request)
      throws Exception {
    Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    // appender 有自己的列表，让它直接用调用方传进来的
    appender.list = logs;
    appender.start();
    rootLogger.addAppender(appender);
    try {
      return request.send();
    } finally {
      rootLogger.detachAppender(appender);
      appender.stop();
    }
  }

  /** 发一个带会话 Cookie 的 GET 请求。 */
  private HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token)
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个带会话 Cookie 的请求，方法和路径由用例指定（放行接口的变体用例）。 */
  private HttpResponse<String> send(String method, String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token)
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 反向代理转发过来的请求：地址和协议都在 X-Forwarded-* 里（部署架构 11 章）。 */
  private HttpResponse<String> getViaHttpsProxy(String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token)
            .header("X-Forwarded-For", TestClients.clientIp())
            .header("X-Forwarded-Proto", "https")
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  /** 会话表里的最近使用时间和过期时间，时间按 JDBC 4.2 的类型转换取成 Instant。 */
  private SessionTimes sessionTimes(UUID sessionId) {
    return jdbcTemplate.queryForObject(
        "SELECT last_used_at, expires_at FROM sessions WHERE id = ?::uuid",
        (rs, rowNum) ->
            new SessionTimes(
                rs.getObject("last_used_at", OffsetDateTime.class).toInstant(),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant()),
        sessionId.toString());
  }

  /** 用例里的会话时间。 */
  private record SessionTimes(Instant lastUsedAt, Instant expiresAt) {}

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  /** 给捕获日志用的请求。 */
  @FunctionalInterface
  private interface LogRequest {
    HttpResponse<String> send() throws Exception;
  }
}
