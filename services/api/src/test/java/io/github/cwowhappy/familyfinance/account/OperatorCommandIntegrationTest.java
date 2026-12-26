package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import io.github.cwowhappy.familyfinance.FamilyFinanceApplication;
import io.github.cwowhappy.familyfinance.account.application.PasswordResetService;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 运维命令重置密码（FS-ACC-01 找回密码第 11 步，决策 07）。用例是 ACC-I51 到 ACC-I54 和 ACC-D01， 见 test-cases/账号安全.md。
 *
 * <p>运维命令由启动参数触发：在测试进程里用 {@code SpringApplicationBuilder} 以 {@code WebApplicationType.NONE}
 * 再起一个上下文，连同一个 Testcontainers 的库，标准输出和标准错误逐字节捕获。 不调用 {@code
 * FamilyFinanceApplication.main}——它在命令模式下会 {@code System.exit}，把测试进程带掉； 退出码用 {@code
 * SpringApplication.exit} 取，main 里“命令非空就退出、抛出异常时说明打到标准错误”的部分靠读代码核对。
 */
@IntegrationTest
class OperatorCommandIntegrationTest extends AbstractIntegrationTest {

  /** 登录（设计 2.1 节）。 */
  private static final String PATH_LOGIN = "/api/v1/auth/login";

  /** 退出登录（设计 2.1 节）。 */
  private static final String PATH_LOGOUT = "/api/v1/auth/logout";

  /** 当前用户（设计 2.2 节）。 */
  private static final String PATH_ME = "/api/v1/users/me";

  /** 修改密码（设计 2.2 节）。 */
  private static final String PATH_PASSWORD = "/api/v1/users/me/password";

  /** 重置密码的动作（ACC-D01）。 */
  private static final String ACTION_RESET = "PASSWORD_RESET_BY_OPERATOR";

  /** 临时密码允许的字符：字母去掉 O、l、I，数字去掉 0、1（设计 5.2 节）。 */
  private static final Pattern TEMP_PASSWORD_PATTERN = Pattern.compile("[A-HJ-NP-Za-km-z2-9]{16}");

  /** 标准输出的第一行：全角冒号（P-16）。 */
  private static final String USERNAME_LINE_PREFIX = "用户名：";

  /** 标准输出的第二行：全角冒号（P-16）。 */
  private static final String TEMP_PASSWORD_LINE_PREFIX = "临时密码：";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private PasswordResetService passwordResetService;

  /** 主上下文的环境：再起的上下文从这里读 Testcontainers 的数据源属性。 */
  @Autowired private Environment environment;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @Test
  @DisplayName("运维命令重置密码：标准输出恰好两行（用户名、全角冒号加 16 位的临时密码），没有别的用户的信息，不启 Web 服务器，退出码是 0（ACC-I52）")
  void printsTempPasswordAndExitsCleanly() throws Exception {
    String username = "opc" + TestNames.randomSuffix();
    testAccounts.create(username);
    TestAccounts.TestAccount other = testAccounts.create("opx" + TestNames.randomSuffix());

    int exitCode;
    ConfigurableApplicationContext context;
    String tempPassword;
    try (CapturedStreams streams = new CapturedStreams()) {
      context = runCommandContext("reset-password", username);
      // 标准输出恰好两行，冒号是全角的：持续集成和端到端测试靠第二行取临时密码（P-16）
      List<String> lines = streams.stdout().lines().toList();
      assertThat(lines).hasSize(2);
      assertThat(lines.get(0)).isEqualTo(USERNAME_LINE_PREFIX + username);
      assertThat(lines.get(1)).startsWith(TEMP_PASSWORD_LINE_PREFIX);
      tempPassword = lines.get(1).substring(TEMP_PASSWORD_LINE_PREFIX.length());
      assertThat(tempPassword).matches(TEMP_PASSWORD_PATTERN);
      // 没有别的用户的信息；这两行也不出现在标准错误里
      assertThat(streams.stdout()).doesNotContain(other.username());
      assertThat(streams.stderr()).doesNotContain(TEMP_PASSWORD_LINE_PREFIX);
      exitCode = SpringApplication.exit(context);
    }

    // 这个上下文里没有 Web 服务器（决策 07）
    assertThat(context).isNotInstanceOf(WebServerApplicationContext.class);
    assertThat(exitCode).isZero();
    // 打印出来的临时密码真的能用：登录成功，必须先改密码
    HttpResponse<String> login =
        requests.postJson(
            TestClients.clientIp(), PATH_LOGIN, requests.loginBody(username, tempPassword));
    assertThat(login.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(login.body(), UserResponse.class).mustChangePassword())
        .isTrue();
  }

  @Test
  @DisplayName("用户名不存在：退出码非 0，标准错误说明用户不存在，标准输出没有内容，没有写审计日志（ACC-I53）")
  void unknownUsernameFailsWithNonZeroExit() {
    String username = "nobody" + TestNames.randomSuffix();

    int exitCode;
    try (CapturedStreams streams = new CapturedStreams()) {
      ConfigurableApplicationContext context = runCommandContext("reset-password", username);
      // 说明打到标准错误（main 在抛出异常时也打到标准错误）；标准输出保持干净
      assertThat(streams.stderr()).contains("用户不存在：" + username);
      assertThat(streams.stdout()).isEmpty();
      exitCode = SpringApplication.exit(context);
    }

    assertThat(exitCode).isNotEqualTo(0);
    // 没有写审计日志
    assertThat(auditCountForTarget(username)).isZero();
  }

  @Test
  @DisplayName("不带运维命令正常启动：runner 什么都不做，标准输出没有临时密码，旧密码还能登录（ACC-I54）")
  void noCommandStartsNothing() throws Exception {
    String username = "opn" + TestNames.randomSuffix();
    TestAccounts.TestAccount account = testAccounts.create(username);

    int exitCode;
    try (CapturedStreams streams = new CapturedStreams()) {
      ConfigurableApplicationContext context = runCommandContext(null, null);
      assertThat(streams.stdout()).doesNotContain(TEMP_PASSWORD_LINE_PREFIX);
      exitCode = SpringApplication.exit(context);
    }

    assertThat(exitCode).isZero();
    // runner 没有调服务：没有写审计，密码还是原来的
    assertThat(auditCountForTarget(username)).isZero();
    HttpResponse<String> login =
        requests.postJson(
            TestClients.clientIp(), PATH_LOGIN, requests.loginBody(username, account.password()));
    assertThat(login.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("重置之后：原来的两个会话都是 401，旧密码登录失败，临时密码登录成功且必须先改密码，有一条重置的审计（ACC-I51）")
  void resetMakesOldSessionsAndPasswordUseless() throws Exception {
    String username = "opr" + TestNames.randomSuffix();
    TestAccounts.TestAccount account = testAccounts.create(username);
    TestAccounts.TestAccount sessionB = testAccounts.newSession(account);

    String tempPassword = passwordResetService.reset(username);

    // 有一条“运维命令重置密码”的审计日志
    assertThat(auditCountForTarget(username, ACTION_RESET)).isEqualTo(1);
    // 原来的两个会话再请求是 401
    assertThat(requests.getWithCookie(PATH_ME, account.token()).statusCode()).isEqualTo(401);
    assertThat(requests.getWithCookie(PATH_ME, sessionB.token()).statusCode()).isEqualTo(401);
    // 旧密码登录失败
    String address = TestClients.clientIp();
    HttpResponse<String> oldPasswordLogin =
        requests.postJson(address, PATH_LOGIN, requests.loginBody(username, account.password()));
    assertThat(oldPasswordLogin.statusCode()).isEqualTo(422);
    // 临时密码登录成功，且必须先改密码
    HttpResponse<String> tempPasswordLogin =
        requests.postJson(address, PATH_LOGIN, requests.loginBody(username, tempPassword));
    assertThat(tempPasswordLogin.statusCode()).isEqualTo(200);
    assertThat(
            objectMapper
                .readValue(tempPasswordLogin.body(), UserResponse.class)
                .mustChangePassword())
        .isTrue();
  }

  @Test
  @DisplayName("审计日志覆盖每个动作：登录成功、登录失败、退出、修改密码成功和失败、运维重置，每步之后最新一行的用户、动作、对象、结果、地址都符合（ACC-D01）")
  void auditTrailCoversEveryAction() throws Exception {
    String username = "opd" + TestNames.randomSuffix();
    TestAccounts.TestAccount account = testAccounts.create(username);
    String address = TestClients.clientIp();
    String newPassword = "New-password-9";

    // 登录成功
    HttpResponse<String> login =
        requests.postJson(address, PATH_LOGIN, requests.loginBody(username, account.password()));
    assertThat(login.statusCode()).isEqualTo(200);
    assertLatestRow("LOGIN_SUCCESS", "SUCCESS", account.userId(), username, address);

    // 登录失败
    HttpResponse<String> failedLogin =
        requests.postJson(address, PATH_LOGIN, requests.loginBody(username, "wrong-password-1"));
    assertThat(failedLogin.statusCode()).isEqualTo(422);
    assertLatestRow("LOGIN_FAILURE", "FAILURE", account.userId(), username, address);

    // 退出（用造账号时的会话；登录失败不影响它）
    HttpResponse<String> logout =
        requests.postNoBody(PATH_LOGOUT, account.token(), Map.of("X-Forwarded-For", address));
    assertThat(logout.statusCode()).isEqualTo(200);
    assertLatestRow("LOGOUT", "SUCCESS", account.userId(), username, address);

    // 修改密码成功（重新开一个会话再操作）
    TestAccounts.TestAccount sessionC = testAccounts.newSession(account);
    HttpResponse<String> changed =
        requests.put(
            PATH_PASSWORD,
            sessionC.token(),
            requests.changePasswordBody(account.password(), newPassword),
            Map.of("X-Forwarded-For", address, "Content-Type", "application/json"));
    assertThat(changed.statusCode()).isEqualTo(200);
    assertLatestRow("PASSWORD_CHANGE", "SUCCESS", account.userId(), username, address);

    // 修改密码失败：当前密码不对
    HttpResponse<String> failedChange =
        requests.put(
            PATH_PASSWORD,
            sessionC.token(),
            requests.changePasswordBody("wrong-current-1", "Another-password-2"),
            Map.of("X-Forwarded-For", address, "Content-Type", "application/json"));
    assertThat(failedChange.statusCode()).isEqualTo(422);
    assertLatestRow("PASSWORD_CHANGE", "FAILURE", account.userId(), username, address);

    // 运维命令重置密码：地址为空（命令不是从 HTTP 请求发起的）
    passwordResetService.reset(username);
    assertLatestRow(ACTION_RESET, "SUCCESS", account.userId(), username, null);
  }

  /**
   * 以 {@code WebApplicationType.NONE} 再起一个上下文（ACC-I52 到 ACC-I54）：连同一个 Testcontainers 的库，激活 test
   * 配置（注册的邀请码在 test 配置下没有默认值）。属性走启动参数（和决策 07 的执行方式一样，优先级也在 application.yml 之上， {@code
   * builder.properties} 的 defaultProperties 压不过它）；{@code command} 为 null 时不带 {@code app.command}。
   */
  private ConfigurableApplicationContext runCommandContext(String command, String username) {
    List<String> args = new ArrayList<>();
    args.add("--spring.datasource.url=" + environment.getProperty("spring.datasource.url"));
    args.add(
        "--spring.datasource.username=" + environment.getProperty("spring.datasource.username"));
    args.add(
        "--spring.datasource.password=" + environment.getProperty("spring.datasource.password"));
    args.add("--spring.flyway.locations=classpath:db/migration,classpath:db/migration/test");
    args.add("--app.registration.invite-code=test-invite");
    if (command != null) {
      args.add("--app.command=" + command);
      args.add("--app.command.username=" + username);
    }
    return new SpringApplicationBuilder(FamilyFinanceApplication.class)
        .web(WebApplicationType.NONE)
        .profiles("test")
        .run(args.toArray(String[]::new));
  }

  /** audit_logs 里某个用户名（动作的对象）的日志行数。 */
  private int auditCountForTarget(String target) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE target = ?", Integer.class, target);
    return count == null ? 0 : count;
  }

  /** audit_logs 里某个用户名、某个动作的日志行数。 */
  private int auditCountForTarget(String target, String action) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE target = ? AND action = ?",
            Integer.class,
            target,
            action);
    return count == null ? 0 : count;
  }

  /** audit_logs 最新的一行：按发生的时间排序，同一时刻按标识（UUIDv7 按时间递增）兜底。 */
  private AuditRow latestAuditRow() {
    return jdbcTemplate.queryForObject(
        "SELECT user_id, action, target, result, ip_address, created_at FROM audit_logs "
            + "ORDER BY created_at DESC, id DESC LIMIT 1",
        (rs, rowNum) ->
            new AuditRow(
                rs.getObject("user_id", UUID.class),
                rs.getString("action"),
                rs.getString("target"),
                rs.getString("result"),
                rs.getString("ip_address"),
                rs.getObject("created_at", OffsetDateTime.class)));
  }

  /** 最新一行是否符合预期的动作。 */
  private void assertLatestRow(
      String action, String result, UUID userId, String target, String ipAddress) {
    AuditRow row = latestAuditRow();
    assertThat(row.action()).as("最新的动作").isEqualTo(action);
    assertThat(row.result()).as("最新的结果").isEqualTo(result);
    assertThat(row.userId()).as("最新的用户").isEqualTo(userId);
    assertThat(row.target()).as("最新的对象").isEqualTo(target);
    assertThat(row.ipAddress()).as("最新的地址").isEqualTo(ipAddress);
    assertThat(row.createdAt()).as("最新的发生时间").isNotNull();
  }

  /** audit_logs 最新一行的字段。 */
  private record AuditRow(
      UUID userId,
      String action,
      String target,
      String result,
      String ipAddress,
      OffsetDateTime createdAt) {}

  /**
   * 捕获标准输出和标准错误的替身：运维命令的输出格式是硬约定（P-16），要逐字节断言。 用
   * try-with-resources，结束时恢复原来的流，并把根日志的级别恢复到进入时的值——命令的上下文启动时会把 {@code logging.level.root} 关成
   * OFF，这个设置留在整个 JVM 共用的 logback 里，不恢复的话， 后面的用例就收不到日志了。
   */
  private static final class CapturedStreams implements AutoCloseable {

    private final ByteArrayOutputStream stdoutBuffer = new ByteArrayOutputStream();

    private final ByteArrayOutputStream stderrBuffer = new ByteArrayOutputStream();

    private final PrintStream originalOut = System.out;

    private final PrintStream originalErr = System.err;

    private final Level originalLevel = rootLogger().getLevel();

    CapturedStreams() {
      System.setOut(new PrintStream(stdoutBuffer, true, StandardCharsets.UTF_8));
      System.setErr(new PrintStream(stderrBuffer, true, StandardCharsets.UTF_8));
    }

    /** 捕获到的标准输出。 */
    String stdout() {
      return stdoutBuffer.toString(StandardCharsets.UTF_8);
    }

    /** 捕获到的标准错误。 */
    String stderr() {
      return stderrBuffer.toString(StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
      System.setOut(originalOut);
      System.setErr(originalErr);
      rootLogger().setLevel(originalLevel);
    }

    private static ch.qos.logback.classic.Logger rootLogger() {
      return (ch.qos.logback.classic.Logger)
          LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }
  }
}
