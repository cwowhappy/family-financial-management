package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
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
import java.util.HashMap;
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
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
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

  /** 应用包的基础名：真实环境里 application-local.yml 给整个包配了 DEBUG。 */
  private static final String APP_PACKAGE = "io.github.cwowhappy.familyfinance";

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
  @DisplayName(
      "命令模式带包级别的配置（真实环境 application-local.yml 的形状）：标准输出仍然恰好两行，配了级别的应用包日志记录器在上下文里被压成 OFF（ACC-I52）")
  void packageLevelConfiguredStillPrintsExactlyTwoLines() {
    String username = "opl" + TestNames.randomSuffix();
    testAccounts.create(username);

    try (CapturedStreams streams = new CapturedStreams()) {
      ConfigurableApplicationContext context =
          runCommandContext(
              "reset-password",
              username,
              // 和 application-local.yml 一样的形状：给整个应用包配 DEBUG。
              // 记录器自己配了级别的话优先于根记录器，安静模式必须把它逐个压掉
              "--logging.level." + APP_PACKAGE + "=DEBUG");
      // 标准输出恰好两行，冒号是全角的（P-16）
      List<String> lines = streams.stdout().lines().toList();
      assertThat(lines).hasSize(2);
      assertThat(lines.get(0)).isEqualTo(USERNAME_LINE_PREFIX + username);
      assertThat(lines.get(1)).startsWith(TEMP_PASSWORD_LINE_PREFIX);
      // 应用包日志记录器在上下文里显式是 OFF，有效级别也是 OFF：不是只靠根记录器压着
      assertThat(appLogger().getLevel()).isEqualTo(Level.OFF);
      assertThat(appLogger().getEffectiveLevel()).isEqualTo(Level.OFF);
      SpringApplication.exit(context);
    }
  }

  @Test
  @DisplayName("命令模式带环境变量形式的日志级别（LOGGING_LEVEL_…）：一样被压成 OFF，标准输出恰好两行（ACC-I52）")
  void environmentVariableLevelStillPrintsExactlyTwoLines() {
    String username = "opv" + TestNames.randomSuffix();
    testAccounts.create(username);
    // 注入一个环境变量的属性源：和运维真的 export LOGGING_LEVEL_…=DEBUG 时同一个类型，
    // 键名的映射（点换下划线、全大写）由 Spring 的规则做
    StandardEnvironment commandEnvironment = new StandardEnvironment();
    commandEnvironment
        .getPropertySources()
        .addLast(
            new SystemEnvironmentPropertySource(
                "testEnvironmentVariables",
                Map.of("LOGGING_LEVEL_IO_GITHUB_CWOWHAPPY_FAMILYFINANCE", "DEBUG")));

    try (CapturedStreams streams = new CapturedStreams()) {
      ConfigurableApplicationContext context =
          runCommandContext("reset-password", username, commandEnvironment);
      List<String> lines = streams.stdout().lines().toList();
      assertThat(lines).hasSize(2);
      assertThat(lines.get(0)).isEqualTo(USERNAME_LINE_PREFIX + username);
      assertThat(lines.get(1)).startsWith(TEMP_PASSWORD_LINE_PREFIX);
      assertThat(appLogger().getLevel()).isEqualTo(Level.OFF);
      SpringApplication.exit(context);
    }
  }

  @Test
  @DisplayName("命令上下文退出后：进入前配过级别的日志记录器恢复原值，命令模式压成的 OFF 不留在整个 JVM 里")
  void loggerLevelsAreRestoredAfterCommandContext() {
    String username = "opw" + TestNames.randomSuffix();
    testAccounts.create(username);
    // 测试进程原本的状态（可能没有自己的显式级别，即 null），用例最后恢复回它
    Level ambientLevel = appLogger().getLevel();
    // 先配一个级别，模拟“进入前配了级别”的场景
    appLogger().setLevel(Level.WARN);
    try {
      try (CapturedStreams streams = new CapturedStreams()) { // 进入时快照到的是 WARN
        ConfigurableApplicationContext context =
            runCommandContext(
                "reset-password", username, "--logging.level." + APP_PACKAGE + "=DEBUG");
        // 命令上下文把它压成了 OFF
        assertThat(appLogger().getLevel()).isEqualTo(Level.OFF);
        SpringApplication.exit(context);
      }

      // 收尾恢复到进入时的原值
      assertThat(appLogger().getLevel()).isEqualTo(Level.WARN);
    } finally {
      // 恢复测试进程原本的状态：断言失败时也要恢复，别把 WARN 留在整个 JVM 里
      appLogger().setLevel(ambientLevel);
    }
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
   * builder.properties} 的 defaultProperties 压不过它）；{@code extraProperties} 是额外的启动参数（复现真实环境形状的用例用它）；
   * {@code command} 为 null 时不带 {@code app.command}。
   */
  private ConfigurableApplicationContext runCommandContext(
      String command, String username, String... extraProperties) {
    return runCommandContext(command, username, null, extraProperties);
  }

  /** 同上，但由用例提供上下文用的 {@code ConfigurableEnvironment}：注入环境变量属性源的用例走这里， 让再起的上下文看到和真实环境变量一样的属性来源。 */
  private ConfigurableApplicationContext runCommandContext(
      String command,
      String username,
      ConfigurableEnvironment commandEnvironment,
      String... extraProperties) {
    List<String> args = new ArrayList<>();
    args.add("--spring.datasource.url=" + environment.getProperty("spring.datasource.url"));
    args.add(
        "--spring.datasource.username=" + environment.getProperty("spring.datasource.username"));
    args.add(
        "--spring.datasource.password=" + environment.getProperty("spring.datasource.password"));
    args.add("--spring.flyway.locations=classpath:db/migration,classpath:db/migration/test");
    args.add("--app.registration.invite-code=test-invite");
    // 字段加密的主密钥（app.security.field-encryption.key 在 test 配置下没有默认值，设计 5.2 节；值照 IntegrationTest 的公开假值）
    args.add("--app.security.field-encryption.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    args.addAll(List.of(extraProperties));
    if (command != null) {
      args.add("--app.command=" + command);
      args.add("--app.command.username=" + username);
    }
    SpringApplicationBuilder builder =
        new SpringApplicationBuilder(FamilyFinanceApplication.class)
            .web(WebApplicationType.NONE)
            .profiles("test");
    if (commandEnvironment != null) {
      // 用例注入的环境：命令的上下文从它里面读到环境变量形式的属性
      builder.environment(commandEnvironment);
    }
    return builder.run(args.toArray(String[]::new));
  }

  /** 应用包的日志记录器（logback 的记录器，级别整个 JVM 共用，命令的上下文会改它）。 */
  private static Logger appLogger() {
    return (Logger) LoggerFactory.getLogger(APP_PACKAGE);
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
   * try-with-resources，结束时恢复原来的流，并把日志记录器的级别恢复到进入时的值——命令的上下文启动时会把 {@code logging.level.*}
   * 覆盖到的记录器（不只根记录器）都关成 OFF，这个设置留在整个 JVM 共用的 logback 里，
   * 不恢复的话，后面的用例就收不到日志了。命令期间新建的记录器没有进入时的值，收尾时也回到继承。
   */
  private static final class CapturedStreams implements AutoCloseable {

    private final ByteArrayOutputStream stdoutBuffer = new ByteArrayOutputStream();

    private final ByteArrayOutputStream stderrBuffer = new ByteArrayOutputStream();

    private final PrintStream originalOut = System.out;

    private final PrintStream originalErr = System.err;

    /** 进入时每个记录器的级别（没有显式级别的记录器是 null，即继承）。 */
    private final Map<String, Level> levelsAtEntry = new HashMap<>();

    CapturedStreams() {
      for (Logger logger : loggerContext().getLoggerList()) {
        levelsAtEntry.put(logger.getName(), logger.getLevel());
      }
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
      for (Logger logger : loggerContext().getLoggerList()) {
        // 进入时已有的记录器回到原本的级别（原本没有显式级别就是 null，回到继承）；
        // 命令期间新建的记录器查不到原本的值，也是 null，同样回到继承
        logger.setLevel(levelsAtEntry.get(logger.getName()));
      }
    }

    private static LoggerContext loggerContext() {
      return (LoggerContext) LoggerFactory.getILoggerFactory();
    }
  }
}
