package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.api.PasswordResetController;
import io.github.cwowhappy.familyfinance.account.api.TestSmsController;
import io.github.cwowhappy.familyfinance.account.api.UserController;
import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.BoundPhoneAccounts;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 找回密码的两个公开接口在整条主过滤链上的行为：防枚举的同形响应与次序、按客户端地址限流、 验证码的错 5 次作废 / 恰好 5 分钟过期 / 一次一用、成功后的会话失效与“必须先改密码”清掉、
 * 失败审计、公开路径不豁免“必须先改密码”、跨站 403，按用途隔离的接口一半（RST-D01）。 用例是 RST-I01 到 RST-I14、RST-D01（接口一半）和 RST-I04 的“7
 * 个字符”一行， 见 test-cases/找回密码.md（参数校验的表驱动在 {@code PasswordResetControllerValidationTest}，数据层一半在
 * {@code VerificationCodeRepositoryIntegrationTest}）。
 *
 * <p>乙（已绑定手机号的夹具）经 {@link BoundPhoneAccounts} 造；造乙本身发过一条绑定验证码（60 秒窗口按手机号计）， 找回发码的用例先拨过窗口（{@link
 * TestClock}，用例之间 reset）。客户端的地址每条用例分配（{@link TestClients}）， 按地址的限流计数不会在用例之间串；两个公开接口的 POST 一律不带会话
 * Cookie（公开放行，取码接口除外）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class PasswordResetEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 合规的新口令（长度够、不在弱口令清单里、不等于用例的用户名）。 */
  private static final String NEW_PASSWORD = "Reset-Passw0rd!";

  /** 另一个合规口令（RST-I04、RST-I07 用）。 */
  private static final String COMPLIANT_PASSWORD = "Test-Passw0rd!";

  /** 清单内的弱口令（8 个码点过得了长度规则，PasswordPolicyDomainService 的清单里有它）。 */
  private static final String WEAK_PASSWORD = "12345678";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private SentSmsCodes sentSmsCodes;

  @Autowired private UserRepository users;

  /** 现算盲索引用（RST-I13：解绑之后聚合上的盲索引已清空，行数口径按号码现算）。 */
  @Autowired private FieldCipher fieldCipher;

  /** 应用的时钟（TestClockConfig 换成的 TestClock）：标记“必须先改密码”的时刻从它取。 */
  @Autowired private Clock clock;

  private TestRequests requests;

  private BoundPhoneAccounts boundAccounts;

  @BeforeEach
  void setUp() throws Exception {
    requests = new TestRequests(port, objectMapper);
    boundAccounts = new BoundPhoneAccounts(testAccounts, requests, objectMapper);
    // 用例之间互不依赖：清掉共享夹具号码留下的验证码行和手机号绑定（照 AccountSecurityEndpointsIntegrationTest 的清理）
    jdbcTemplate.update("DELETE FROM verification_codes");
    jdbcTemplate.update(
        "UPDATE users SET phone_ciphertext = NULL, phone_blind_index = NULL, phone_bound_at = NULL"
            + " WHERE phone_blind_index IS NOT NULL");
    TestClock.set(T0);
  }

  @AfterEach
  void resetClock() throws Exception {
    TestClock.reset();
  }

  @Test
  @DisplayName("发码：已绑定显示掩码（前 3 后 4），没绑定显示 null；接口不要求登录（RST-I01）")
  void sendCodeShowsMaskForBoundAndNullForUnbound() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    // 造乙本身发过一条绑定验证码（60 秒窗口按手机号计），发找回码先拨过窗口
    TestClock.advance(Duration.ofSeconds(61));
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    String address = TestClients.clientIp();

    HttpResponse<String> yiResponse =
        requests.postJson(
            address, PasswordResetController.PATH_CODE, body("username", yi.username()));
    assertThat(yiResponse.statusCode()).isEqualTo(200);
    assertThat(yiResponse.body())
        .as("掩码是 PhoneNumber.masked() 的前 3 后 4")
        .isEqualTo("{\"phoneMasked\":\"139****0001\"}");

    HttpResponse<String> jiaResponse =
        requests.postJson(
            address, PasswordResetController.PATH_CODE, body("username", jia.username()));
    assertThat(jiaResponse.statusCode()).isEqualTo(200);
    assertThat(jiaResponse.body()).isEqualTo("{\"phoneMasked\":null}");
  }

  @Test
  @DisplayName("发码防枚举：不存在、格式不合法、没绑定三个响应正文逐字节同形，且没有验证码行（RST-I02）")
  void sendCodeThreeMissingBranchesAreByteIdenticalWithoutCodeRows() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    String address = TestClients.clientIp();
    List<String> usernames = List.of("nobody123", "ab", jia.username());
    String first = null;
    for (String username : usernames) {
      HttpResponse<String> response =
          requests.postJson(address, PasswordResetController.PATH_CODE, body("username", username));
      assertThat(response.statusCode()).as("用户名「%s」", username).isEqualTo(200);
      if (first == null) {
        first = response.body();
      }
      assertThat(response.body()).as("用户名「%s」的响应和第一份逐字节相同（需求第 27 条）", username).isEqualTo(first);
    }

    assertThat(verificationCodeRows()).as("没有为它们插过任何验证码行").isZero();
  }

  @Test
  @DisplayName("验证码只发到账号绑定的号码：取码接口对绑定的号码取得到、对没绑过的号码取不到（RST-I03）")
  void resetCodeIsSentOnlyToTheBoundPhone() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(TestClients.clientIp(), yi.username());

    // 乙的会话取绑定的号码：取到刚发的 6 位码（请求体里没有号码可改，需求第 28 条）
    HttpResponse<String> bound =
        requests.getWithCookie(TestSmsController.PATH + "?phone=%2B8613900000001", yi.token());
    assertThat(bound.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(bound.body(), LatestCode.class).code()).matches("\\d{6}");

    // 13900000099 全程不被任何用例经网关发过码（README 夹具约定）：取不到
    HttpResponse<String> other =
        requests.getWithCookie(TestSmsController.PATH + "?phone=13900000099", yi.token());
    assertThat(other.statusCode()).as("没绑过的号码取不到码").isEqualTo(404);
    assertThat(ErrorResponseAssert.codeOf(other, objectMapper)).isEqualTo("NOT_FOUND");
  }

  @Test
  @DisplayName("新密码 7 个字符走到应用服务的口令规则：明细是 password/SIZE（RST-I04 的集成一行）")
  void sevenCharacterPasswordHitsTheDomainPolicy() throws Exception {
    // 参数校验的宽松上限（200）放行，走到 PasswordPolicyDomainService 才拦；明细字段是领域里写死的 password
    HttpResponse<String> response =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", "yi01", "code", "000001", "newPassword", "1234567"));
    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("VALIDATION_FAILED");
    assertThat(error.fields()).containsExactly("password");
    assertThat(error.codes()).containsExactly("SIZE");
  }

  @Test
  @DisplayName("发码接口按地址限流：同一个地址第 11 次 429 RATE_LIMITED 带 Retry-After（RST-I05）")
  void sendCodeIsRateLimitedPerClientAddress() throws Exception {
    String address = TestClients.clientIp();
    for (int i = 1; i <= 10; i++) {
      HttpResponse<String> response =
          requests.postJson(address, PasswordResetController.PATH_CODE, body("username", "x"));
      assertThat(response.statusCode()).as("发码第 %d 次（成败都计数）", i).isEqualTo(200);
    }
    HttpResponse<String> eleventh =
        requests.postJson(address, PasswordResetController.PATH_CODE, body("username", "x"));
    assertThat(eleventh.statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(ErrorResponseAssert.codeOf(eleventh, objectMapper)).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(eleventh.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);
  }

  @Test
  @DisplayName("提交接口按地址限流：同一个地址第 11 次 429 RATE_LIMITED 带 Retry-After（RST-I06）")
  void submitIsRateLimitedPerClientAddress() throws Exception {
    String address = TestClients.clientIp();
    for (int i = 1; i <= 10; i++) {
      HttpResponse<String> response =
          requests.postJson(
              address,
              PasswordResetController.PATH_RESET,
              body("username", "nobody123", "code", "000001", "newPassword", COMPLIANT_PASSWORD));
      assertThat(response.statusCode()).as("提交第 %d 次（422 的业务错误也计数）", i).isEqualTo(422);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
    }
    HttpResponse<String> eleventh =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", "nobody123", "code", "000001", "newPassword", COMPLIANT_PASSWORD));
    assertThat(eleventh.statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(ErrorResponseAssert.codeOf(eleventh, objectMapper)).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(eleventh.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);
  }

  @Test
  @DisplayName(
      "提交防枚举：不存在的用户名 + 弱口令是 ACC_PASSWORD_WEAK，+ 合规口令是 ACC_VERIFICATION_CODE_INVALID，乙 + 同一弱口令同①（RST-I07）")
  void submitDoesNotLeakWhetherTheUsernameExists() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());

    HttpResponse<String> unknownWeak =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", "nobody123", "code", "000001", "newPassword", WEAK_PASSWORD));
    assertThat(unknownWeak.statusCode()).as("①不存在 + 弱口令").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(unknownWeak, objectMapper))
        .as("口令规则在查用户之前（决策 02）")
        .isEqualTo("ACC_PASSWORD_WEAK");

    HttpResponse<String> unknownStrong =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", "nobody123", "code", "000001", "newPassword", COMPLIANT_PASSWORD));
    assertThat(unknownStrong.statusCode()).as("②不存在 + 合规口令").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(unknownStrong, objectMapper))
        .as("不存在照常走到验证码校验、与验证码错误统一")
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    HttpResponse<String> boundWeak =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", "000001", "newPassword", WEAK_PASSWORD));
    assertThat(boundWeak.statusCode()).as("③乙 + 同一弱口令").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(boundWeak, objectMapper))
        .as("弱口令的错误对存在与不存在的用户名一视同仁（同一句；统一错误响应带 requestId，逐字比正文比不了）")
        .isEqualTo(ErrorResponseAssert.codeOf(unknownWeak, objectMapper));
    assertThat(new ErrorResponseAssert(boundWeak, objectMapper).message())
        .isEqualTo(new ErrorResponseAssert(unknownWeak, objectMapper).message());
  }

  @Test
  @DisplayName("验证码的五次机会与边界：错 5 次第 6 次正确码 REVOKED、恰好 5 分钟过期 INVALID、重放 INVALID、全程③之前密码不变（RST-I08）")
  void wrongAttemptsExpiryAndReplayEachBehaveAsDocumented() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(TestClients.clientIp(), yi.username());
    String code = fetchCode(yi);
    String address = TestClients.clientIp();

    // ①错码 5 次：全部 INVALID（第 5 次的作废发生在这次计数里）
    for (int attempt = 1; attempt <= 5; attempt++) {
      HttpResponse<String> response =
          requests.postJson(
              address,
              PasswordResetController.PATH_RESET,
              body("username", yi.username(), "code", "000000", "newPassword", NEW_PASSWORD));
      assertThat(response.statusCode()).as("错码第 %d 次", attempt).isEqualTo(422);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("错码第 %d 次", attempt)
          .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
    }

    // ②第 6 次用正确码：输错 5 次已作废，要重新获取
    HttpResponse<String> revoked =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", code, "newPassword", NEW_PASSWORD));
    assertThat(revoked.statusCode()).as("②第 6 次用正确码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(revoked, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_REVOKED");

    // ③重新发码（拨过 60 秒窗口）、拨到发出后恰好 5 分钟提交：已过期
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(address, yi.username());
    String freshCode = fetchCode(yi);
    TestClock.advance(Duration.ofMinutes(5));
    HttpResponse<String> expired =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", freshCode, "newPassword", NEW_PASSWORD));
    assertThat(expired.statusCode()).as("③恰好 5 分钟").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(expired, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    // ①②③全程密码没有变：旧口令还能登录
    HttpResponse<String> login =
        requests.postJson(
            TestClients.clientIp(),
            "/api/v1/auth/login",
            requests.loginBody(yi.username(), yi.password()));
    assertThat(login.statusCode()).as("③之后旧口令仍可登录").isEqualTo(200);

    // ④再发码、正确码成功重置一次、重放同一码被拦（重放前不拨钟）
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(address, yi.username());
    String newestCode = fetchCode(yi);
    HttpResponse<String> success =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", newestCode, "newPassword", NEW_PASSWORD));
    assertThat(success.statusCode()).as("④正确码成功").isEqualTo(200);
    HttpResponse<String> replay =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", newestCode, "newPassword", NEW_PASSWORD));
    assertThat(replay.statusCode()).as("④重放").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(replay, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
  }

  @Test
  @DisplayName("新密码不合规则验证码不作废：弱口令、与用户名同名都不消费，改好再提交就过（RST-I09）")
  void weakPasswordKeepsTheCodeUsable() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestClock.advance(Duration.ofSeconds(61));
    String address = TestClients.clientIp();
    sendResetCodeOk(address, yi.username());
    String code = fetchCode(yi);

    HttpResponse<String> weak =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", code, "newPassword", WEAK_PASSWORD));
    assertThat(weak.statusCode()).as("弱口令").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(weak, objectMapper)).isEqualTo("ACC_PASSWORD_WEAK");

    HttpResponse<String> equalsUsername =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", code, "newPassword", yi.username()));
    assertThat(equalsUsername.statusCode()).as("与用户名同名").isEqualTo(422);

    // 用例原文“验证码行仍未消费”的直接证据（修复轮 B 路轻微 1）：前两次口令错误之后行没被消费、次数没变
    Map<String, Object> codeRow =
        jdbcTemplate.queryForMap(
            "SELECT consumed_at, attempt_count FROM verification_codes"
                + " WHERE user_id = ?::uuid AND purpose = 'RESET_PASSWORD'",
            yi.userId().toString());
    assertThat(codeRow.get("consumed_at")).as("验证码行仍未消费").isNull();
    assertThat(((Number) codeRow.get("attempt_count")).intValue()).as("失败次数没有变").isZero();

    // 三次提交之间不拨钟：同一个码还在有效期内，改好再提交就过
    HttpResponse<String> ok =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", code, "newPassword", NEW_PASSWORD));
    assertThat(ok.statusCode()).as("同一个码第三次提交成功").isEqualTo(200);
    assertThat(ok.body()).isEqualTo("{}");

    // 口令规则的错误发生在查用户之前，不算找回失败：两次口令错误都没有审计行（补充说明第 4 条的裁决）
    assertThat(passwordResetAudits(yi.username(), "FAILURE")).isZero();
    assertThat(passwordResetAudits(yi.username(), "SUCCESS")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "找回成功：无 Set-Cookie、两个旧会话 401、旧口令 422 新口令 200 且 mustChangePassword 清掉、审计 SUCCESS；临时密码的账号同型（RST-I10）")
  void successfulResetRevokesSessionsClearsTheFlagAndAudits() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestAccounts.TestAccount second = testAccounts.newSession(yi);
    TestClock.advance(Duration.ofSeconds(61));
    String address = TestClients.clientIp();
    sendResetCodeOk(address, yi.username());
    String code = fetchCode(yi);

    HttpResponse<String> success =
        requests.postJson(
            address,
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", code, "newPassword", NEW_PASSWORD));
    assertThat(success.statusCode()).isEqualTo(200);
    assertThat(success.body()).isEqualTo("{}");
    assertThat(success.headers().firstValue("Set-Cookie"))
        .as("不自动登录：响应没有 Set-Cookie（需求第 31 条）")
        .isEmpty();

    assertThat(requests.getWithCookie(UserController.PATH_ME, yi.token()).statusCode())
        .as("发起找回时的会话失效")
        .isEqualTo(401);
    assertThat(requests.getWithCookie(UserController.PATH_ME, second.token()).statusCode())
        .as("其它设备的会话也失效")
        .isEqualTo(401);

    HttpResponse<String> oldLogin =
        requests.postJson(
            TestClients.clientIp(),
            "/api/v1/auth/login",
            requests.loginBody(yi.username(), yi.password()));
    assertThat(oldLogin.statusCode()).as("旧口令不能再登录").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(oldLogin, objectMapper))
        .isEqualTo("ACC_INVALID_CREDENTIALS");
    HttpResponse<String> newLogin =
        requests.postJson(
            TestClients.clientIp(),
            "/api/v1/auth/login",
            requests.loginBody(yi.username(), NEW_PASSWORD));
    assertThat(newLogin.statusCode()).as("新口令能登录").isEqualTo(200);
    assertThat(objectMapper.readValue(newLogin.body(), UserResponse.class).mustChangePassword())
        .isFalse();

    assertThat(passwordResetAudits(yi.username(), "SUCCESS")).isEqualTo(1);

    // 临时密码的账号重走一遍：短信找回把“必须先改密码”的标记清掉（需求第 33 条的另一半）。
    // 造法照 TestAccounts.create(name, true)（夹具约定，ACC-I53 的运维重置同款落库）；先绑号码再标标记
    TestAccounts.TestAccount temp =
        boundAccounts.create("tmp" + TestNames.randomSuffix(), "13900000002");
    markPasswordChangeRequired(temp);
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(TestClients.clientIp(), temp.username());
    // 取码接口对这类用户是 403（BND-I03），从应用的 SentSmsCodes 端口直接取替身留下的码
    String tempCode =
        sentSmsCodes.latest("+8613900000002").orElseThrow(() -> new AssertionError("替身里应该有刚发的码"));
    HttpResponse<String> tempSuccess =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", temp.username(), "code", tempCode, "newPassword", NEW_PASSWORD));
    assertThat(tempSuccess.statusCode()).isEqualTo(200);
    HttpResponse<String> tempLogin =
        requests.postJson(
            TestClients.clientIp(),
            "/api/v1/auth/login",
            requests.loginBody(temp.username(), NEW_PASSWORD));
    assertThat(tempLogin.statusCode()).as("临时密码账号找回后新口令能登录").isEqualTo(200);
    assertThat(objectMapper.readValue(tempLogin.body(), UserResponse.class).mustChangePassword())
        .as("“必须先改密码”的标记被清掉")
        .isFalse();
    assertThat(passwordResetAudits(temp.username(), "SUCCESS")).isEqualTo(1);
  }

  @Test
  @DisplayName("验证码错记一条审计：PASSWORD_RESET_BY_SMS/FAILURE，对象是输入的用户名（RST-I11）")
  void wrongCodeAuditsFailureWithTheSubmittedUsername() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(TestClients.clientIp(), yi.username());

    HttpResponse<String> wrong =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", "000000", "newPassword", COMPLIANT_PASSWORD));
    assertThat(wrong.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(wrong, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    assertThat(passwordResetAudits(yi.username(), "FAILURE")).as("找回失败也记（设计 5.5 节）").isEqualTo(1);
    assertThat(passwordResetAudits(yi.username(), "SUCCESS")).isZero();
  }

  @Test
  @DisplayName("必须先改密码的用户：带会话调两个公开接口 403 ACC_PASSWORD_CHANGE_REQUIRED，不带会话放行到业务响应（RST-I12）")
  void passwordChangeRequiredUserIs403OnBothPublicPosts() throws Exception {
    TestAccounts.TestAccount temp = testAccounts.create("tmp" + TestNames.randomSuffix(), true);
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());

    HttpResponse<String> codeWithSession =
        requests.postJsonWithSession(
            PasswordResetController.PATH_CODE, temp.token(), body("username", temp.username()));
    assertThat(codeWithSession.statusCode()).as("发码接口带会话").isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(codeWithSession, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
    HttpResponse<String> resetWithSession =
        requests.postJsonWithSession(
            PasswordResetController.PATH_RESET,
            temp.token(),
            body("username", temp.username(), "code", "000001", "newPassword", COMPLIANT_PASSWORD));
    assertThat(resetWithSession.statusCode()).as("提交接口带会话").isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(resetWithSession, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");

    // 不带会话：公开路径放行，落到业务响应（200 或 422，不是 401/403）
    TestClock.advance(Duration.ofSeconds(61));
    HttpResponse<String> codeNoSession =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_CODE,
            body("username", yi.username()));
    assertThat(codeNoSession.statusCode()).as("发码接口不带会话").isEqualTo(200);
    HttpResponse<String> resetNoSession =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", "nobody123", "code", "000001", "newPassword", COMPLIANT_PASSWORD));
    assertThat(resetNoSession.statusCode()).as("提交接口不带会话").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(resetNoSession, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
  }

  @Test
  @DisplayName("解绑之后不能再短信找回：phoneMasked 是 null，没有新的验证码行（RST-I13）")
  void unboundAccountCannotRequestAResetCode() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    // 解绑会把聚合上的盲索引清掉，行数的口径先按这个号码的盲索引算好（修复轮 B 路轻微 3：用例原文是“该用户盲索引”）；
    // 号码取夹具乙的常量拼成存库的 E.164 形式，夹具改号时这里跟着变（复审的轻微观察：写死字面量会算出没人用的盲索引、断言空转）
    String yiBlindIndex = fieldCipher.blindIndex("+86" + BoundPhoneAccounts.YI_PHONE);
    int rowsBefore = rowsByBlindIndex(yiBlindIndex);
    TestClock.advance(Duration.ofSeconds(61));
    HttpResponse<String> unbound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_UNBIND,
            yi.token(),
            body("currentPassword", yi.password()));
    assertThat(unbound.statusCode()).isEqualTo(200);

    HttpResponse<String> response =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_CODE,
            body("username", yi.username()));
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .as("解绑后这个账号不能再通过短信找回（FS-ACC-01 异常第 8 条）")
        .isEqualTo("{\"phoneMasked\":null}");
    assertThat(rowsByBlindIndex(yiBlindIndex)).as("不发短信、不写验证码行").isEqualTo(rowsBefore);
  }

  @Test
  @DisplayName("两个公开 POST 跨站都是 403 FORBIDDEN，数据不变（RST-I14）")
  void crossSitePostsAreForbidden() throws Exception {
    List<String> paths =
        List.of(PasswordResetController.PATH_CODE, PasswordResetController.PATH_RESET);
    for (String path : paths) {
      HttpResponse<String> response =
          requests.send(
              requests
                  .builder(path)
                  .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                  .header("Origin", "https://evil.example")
                  .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"x\"}"))
                  .build());
      assertThat(response.statusCode()).as("路径 %s", path).isEqualTo(403);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("路径 %s", path)
          .isEqualTo("FORBIDDEN");
    }
    assertThat(verificationCodeRows()).as("跨站的请求全被过滤器拦在控制器之前").isZero();
  }

  @Test
  @DisplayName("按用途隔离（接口一半）：绑定提交用找回的码 422 INVALID，找回提交用绑定的码 422 INVALID（RST-D01）")
  void codesAreNotInterchangeableBetweenBindAndReset() throws Exception {
    // RST-D01（需求第 6、28 条；决策 01；设计 1.2.3、1.5 节）的接口一半（数据层一半在
    // VerificationCodeRepositoryIntegrationTest）：两个用途各发一条码，互相提交都校验不过
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    // 甲发一条绑定码（13900000002 没人绑，BIND_PHONE 行不消费）
    HttpResponse<String> bindSent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000002"));
    assertThat(bindSent.statusCode()).isEqualTo(200);
    String bindCode = boundAccounts.latestCode(jia, "13900000002");
    // 乙发一条找回码（拨过乙的绑定码的 60 秒窗口）
    TestClock.advance(Duration.ofSeconds(61));
    sendResetCodeOk(TestClients.clientIp(), yi.username());
    String resetCode = fetchCode(yi);

    HttpResponse<String> bindWithResetCode =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", resetCode));
    assertThat(bindWithResetCode.statusCode()).as("绑定提交用找回的码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(bindWithResetCode, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    HttpResponse<String> resetWithBindCode =
        requests.postJson(
            TestClients.clientIp(),
            PasswordResetController.PATH_RESET,
            body("username", yi.username(), "code", bindCode, "newPassword", NEW_PASSWORD));
    assertThat(resetWithBindCode.statusCode()).as("找回提交用绑定的码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(resetWithBindCode, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
  }

  /** 发一条找回验证码，断言 200。 */
  private void sendResetCodeOk(String address, String username)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        requests.postJson(address, PasswordResetController.PATH_CODE, body("username", username));
    assertThat(response.statusCode()).as("发码应该成功：%s", response.body()).isEqualTo(200);
  }

  /** 经测试取码接口拿乙的号码（13900000001）最近发出的验证码。 */
  private String fetchCode(TestAccounts.TestAccount account)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        requests.getWithCookie(TestSmsController.PATH + "?phone=13900000001", account.token());
    assertThat(response.statusCode()).as("取码应该成功：%s", response.body()).isEqualTo(200);
    return objectMapper.readValue(response.body(), LatestCode.class).code();
  }

  /**
   * 把账号标成“必须先改密码”（RST-I10 的第二半前置）：聚合走 {@code resetPasswordByOperator}、散列传当前值——
   * 密码不变、只标标记，照运维重置的落库形状（ACC-I53）。
   */
  private void markPasswordChangeRequired(TestAccounts.TestAccount account) {
    User user = users.findById(account.userId()).orElseThrow();
    user.resetPasswordByOperator(user.getPasswordHash(), Instant.now(clock));
    users.save(user);
  }

  /** 某个盲索引在 verification_codes 里的行数（RST-I13 的口径：按“该用户的盲索引”数）。 */
  private int rowsByBlindIndex(String blindIndex) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM verification_codes WHERE phone_blind_index = ?",
            Integer.class,
            blindIndex);
    return count == null ? 0 : count;
  }

  /** verification_codes 的总行数。 */
  private int verificationCodeRows() {
    Integer count =
        jdbcTemplate.queryForObject("SELECT count(*) FROM verification_codes", Integer.class);
    return count == null ? 0 : count;
  }

  /**
   * 对象是给定用户名、动作与结果给定的审计行数。按 {@code action + result + target} 计数、{@code audit_logs} 不清——{@code
   * target} 必须带随机后缀的用户名，否则跨用例串数（修复轮 A 路轻微 2）。
   */
  private int passwordResetAudits(String target, String result) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE action = 'PASSWORD_RESET_BY_SMS'"
                + " AND result = ? AND target = ?",
            Integer.class,
            result,
            target);
    return count == null ? 0 : count;
  }

  /** 键值对的 JSON 正文。 */
  private String body(String... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], pairs[i + 1]);
    }
    return IntegrationHttp.json(map);
  }

  /** 测试取码接口的响应形状（不引主代码的 DTO，测试自己声明）。 */
  record LatestCode(String code) {}
}
