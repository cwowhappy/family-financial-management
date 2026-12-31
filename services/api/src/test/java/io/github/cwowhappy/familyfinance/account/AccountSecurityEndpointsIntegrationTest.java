package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.encoder.Encoder;
import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.api.TestSmsController;
import io.github.cwowhappy.familyfinance.account.api.UserController;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.FixedSmsGateway;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.BoundPhoneAccounts;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 账号安全三个接口（发码、绑定、解绑）在整条主过滤链上的行为，验证码的配额与日志，手机号密文和盲索引的落库。 用例是 BND-I01 到 BND-I11、VC-I01 到
 * VC-I07、ENC-D01、ENC-D02、ENC-I01，见 test-cases/绑定与解绑.md、手机号与验证码.md、加密与盲索引.md。
 *
 * <p>乙（已绑定手机号的夹具）经 {@link BoundPhoneAccounts} 造：发码、取码、绑定三步都走接口。 时间从 T0 起算、由 {@link TestClock}
 * 拨动（用例之间 reset）；涉及 60 秒窗口和每日配额的用例之间拨过一个窗口。账号操作的限流按用户计，每条用例的账号都是新造的，不会在用例之间串。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class AccountSecurityEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private FieldCipher fieldCipher;

  @Autowired private UserRepository users;

  @Autowired
  @Qualifier("smsGateway")
  private SmsGateway smsGateway;

  private TestRequests requests;

  private BoundPhoneAccounts boundAccounts;

  @BeforeEach
  void setUp() throws Exception {
    requests = new TestRequests(port, objectMapper);
    boundAccounts = new BoundPhoneAccounts(testAccounts, requests, objectMapper);
    // 用例之间互不依赖：清掉共享夹具号码留下的验证码行和手机号绑定（本 feature 的表和列，
    // 照 VerificationCodeRepositoryIntegrationTest 清 verification_codes 的做法；集成测试按类串行跑，不会影响别的类）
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
  @DisplayName("当前用户的接口：乙带完整号码、绑定时刻，甲两个字段为 null，都没有微信标识（BND-I01）")
  void meReturnsPhoneOnlyForTheOwner() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    UserResponse yiMe = getMe(yi);
    assertThat(yiMe.phone()).isEqualTo("+8613900000001");
    assertThat(yiMe.phoneBoundAt()).isEqualTo(T0);
    assertThat(yiMe.wechatBound()).isFalse();

    UserResponse jiaMe = getMe(jia);
    assertThat(jiaMe.phone()).isNull();
    assertThat(jiaMe.phoneBoundAt()).isNull();
    assertThat(jiaMe.wechatBound()).isFalse();
  }

  @Test
  @DisplayName("没登录：五条账号安全 POST 加取码接口都是 401 UNAUTHORIZED（BND-I02）")
  void unauthenticatedRequestsAre401() throws Exception {
    record Case(String method, String path, String body) {}
    List<Case> cases =
        List.of(
            new Case(
                "POST", AccountSecurityController.PATH_PHONE_CODE, "{\"phone\":\"13900000002\"}"),
            new Case(
                "POST",
                AccountSecurityController.PATH_PHONE,
                "{\"phone\":\"13900000002\",\"code\":\"000001\"}"),
            new Case(
                "POST", AccountSecurityController.PATH_PHONE_UNBIND, "{\"currentPassword\":\"x\"}"),
            new Case("POST", AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, "{}"),
            new Case(
                "POST",
                AccountSecurityController.PATH_WECHAT_UNBIND,
                "{\"currentPassword\":\"x\"}"),
            new Case("GET", TestSmsController.PATH + "?phone=13900000002", null));

    for (Case c : cases) {
      HttpResponse<String> response =
          c.method().equals("GET")
              ? requests.getWithCookie(c.path(), null)
              : requests.postJsonWithSession(c.path(), null, c.body());
      assertThat(response.statusCode()).as("路径 %s", c.path()).isEqualTo(401);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("路径 %s", c.path())
          .isEqualTo("UNAUTHORIZED");
    }
  }

  @Test
  @DisplayName(
      "必须先改密码的用户：五条 POST 都是 403 ACC_PASSWORD_CHANGE_REQUIRED，GET /users/me 照旧放行，取码接口 403（BND-I03）")
  void passwordChangeRequiredUserIs403OnTheNewPosts() throws Exception {
    TestAccounts.TestAccount temp = testAccounts.create("tmp" + TestNames.randomSuffix(), true);

    List<String> paths =
        List.of(
            AccountSecurityController.PATH_PHONE_CODE,
            AccountSecurityController.PATH_PHONE,
            AccountSecurityController.PATH_PHONE_UNBIND,
            AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS,
            AccountSecurityController.PATH_WECHAT_UNBIND);
    for (String path : paths) {
      HttpResponse<String> response = requests.postJsonWithSession(path, temp.token(), "{\"x\":1}");
      assertThat(response.statusCode()).as("路径 %s", path).isEqualTo(403);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("路径 %s", path)
          .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
    }

    HttpResponse<String> me = requests.getWithCookie(UserController.PATH_ME, temp.token());
    assertThat(me.statusCode()).isEqualTo(200);
    assertThat(getMe(temp).mustChangePassword()).isTrue();

    HttpResponse<String> code =
        requests.getWithCookie(TestSmsController.PATH + "?phone=13900000002", temp.token());
    assertThat(code.statusCode()).as("取码接口也要拦").isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(code, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("已绑定的乙再绑另一个号码：发码和绑定都是 422 ACC_PHONE_ALREADY_BOUND，直插的验证码行没有被消费（BND-I05）")
  void boundUserCannotBindAgainAndTheCodeRowStaysUsable() throws Exception {
    // 聚合先拦“已绑定”（设计 1.7 节）：入口在查重、配额和写验证码行之前，也在消费验证码之前
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    UUID codeRowId = insertUsableCode(yi.userId(), "13900000009", "000001");

    HttpResponse<String> sent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, yi.token(), body("phone", "13900000009"));
    assertThat(sent.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(sent, objectMapper)).isEqualTo("ACC_PHONE_ALREADY_BOUND");

    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            yi.token(),
            body("phone", "13900000009", "code", "000001"));
    assertThat(bound.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(bound, objectMapper))
        .isEqualTo("ACC_PHONE_ALREADY_BOUND");

    Instant consumedAt = queryConsumedAt(codeRowId);
    assertThat(consumedAt).as("验证码行未被消费").isNull();
  }

  @Test
  @DisplayName("别的账号绑定的号码：发码和绑定都是 422 ACC_PHONE_TAKEN，响应正文没有号码的明文（BND-I06）")
  void phoneTakenByAnotherAccountIsRejectedWithoutPlaintext() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    boundAccounts.createYi("yi" + TestNames.randomSuffix());

    HttpResponse<String> sent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000001"));
    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000001", "code", "000001"));

    for (HttpResponse<String> response : List.of(sent, bound)) {
      assertThat(response.statusCode()).isEqualTo(422);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("ACC_PHONE_TAKEN");
      assertThat(response.body()).doesNotContain("13900000001", "+8613900000001");
    }
  }

  @Test
  @DisplayName("绑定成功：200 带完整号码，当前用户的接口一致，审计一行 PHONE_BOUND、SUCCESS、target 是掩码（BND-I07）")
  void bindingSucceedsWithFullPhoneAndMaskedAudit() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    sendCode(jia, "13900000002");
    String code = boundAccounts.latestCode(jia, "13900000002");
    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", code));

    assertThat(bound.statusCode()).isEqualTo(200);
    UserResponse user = objectMapper.readValue(bound.body(), UserResponse.class);
    assertThat(user.phone()).isEqualTo("+8613900000002");
    assertThat(user.phoneBoundAt()).isEqualTo(T0);
    assertThat(getMe(jia).phone()).isEqualTo("+8613900000002");

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT action, result, target FROM audit_logs WHERE user_id = ?::uuid AND action = 'PHONE_BOUND'",
            jia.userId().toString());
    assertThat(audit.get("action")).isEqualTo("PHONE_BOUND");
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
    assertThat(audit.get("target")).as("审计的对象是掩码").isEqualTo("139****0002");
  }

  @Test
  @DisplayName("解绑：错密码 422 加审计失败，正确密码 200 加审计成功，解绑后可重绑同一个号码（BND-I08）")
  void unbindWithWrongPasswordAuditsFailureAndRetryWorks() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    String wrongPassword = "wrong-pass-1";

    HttpResponse<String> rejected =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_UNBIND,
            yi.token(),
            body("currentPassword", wrongPassword));
    assertThat(rejected.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(rejected, objectMapper))
        .isEqualTo("ACC_WRONG_CURRENT_PASSWORD");
    assertThat(phoneUnboundAudits(yi.userId(), "FAILURE")).isEqualTo(1);
    // 失败行的对象是这个账号号码的掩码（照 BND-I07 的 PHONE_BOUND 行的写法）
    assertThat(phoneUnboundTarget(yi.userId(), "FAILURE")).isEqualTo("139****0001");
    assertThat(phoneUnboundAudits(yi.userId(), "SUCCESS")).isZero();

    // 乙造出来时发过一次码（60 秒窗口按手机号计），重绑同一个号码要先拨过窗口
    TestClock.advance(Duration.ofSeconds(61));
    HttpResponse<String> unbound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_UNBIND,
            yi.token(),
            body("currentPassword", yi.password()));
    assertThat(unbound.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(unbound.body(), UserResponse.class).phone()).isNull();
    assertThat(phoneUnboundAudits(yi.userId(), "SUCCESS")).isEqualTo(1);

    // 解绑后可重绑同一个号码（需求第 14 条）
    sendCode(yi, "13900000001");
    String code = boundAccounts.latestCode(yi, "13900000001");
    HttpResponse<String> rebound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            yi.token(),
            body("phone", "13900000001", "code", code));
    assertThat(rebound.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(rebound.body(), UserResponse.class).phone())
        .isEqualTo("+8613900000001");
  }

  @Test
  @DisplayName("没绑定就解绑：422 ACC_PHONE_NOT_BOUND，审计没有 PHONE_UNBOUND 的新行（BND-I09）")
  void unbindWithoutBoundPhoneIsRejectedWithoutAudit() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    HttpResponse<String> response =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_UNBIND,
            jia.token(),
            body("currentPassword", jia.password()));

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper)).isEqualTo("ACC_PHONE_NOT_BOUND");
    assertThat(phoneUnboundAudits(jia.userId(), "SUCCESS")).isZero();
    assertThat(phoneUnboundAudits(jia.userId(), "FAILURE")).isZero();
  }

  @Test
  @DisplayName("解绑不动登录状态：两个会话各自 GET /users/me 都还是 200（BND-I10）")
  void unbindKeepsBothSessionsAlive() throws Exception {
    TestAccounts.TestAccount yi = boundAccounts.createYi("yi" + TestNames.randomSuffix());
    TestAccounts.TestAccount otherSession = testAccounts.newSession(yi);

    HttpResponse<String> unbound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_UNBIND,
            yi.token(),
            body("currentPassword", yi.password()));
    assertThat(unbound.statusCode()).isEqualTo(200);

    assertThat(requests.getWithCookie(UserController.PATH_ME, yi.token()).statusCode())
        .as("发起解绑的会话照旧")
        .isEqualTo(200);
    assertThat(requests.getWithCookie(UserController.PATH_ME, otherSession.token()).statusCode())
        .as("其它设备的会话照旧")
        .isEqualTo(200);
    assertThat(getMe(yi).phone()).isNull();
  }

  @Test
  @DisplayName("错 5 次作废：前 5 次都是 INVALID，第 6 次用正确的码也是 REVOKED（BND-I11）")
  void fiveWrongAttemptsRevokeTheCode() throws Exception {
    // 绑定路径的验证在落库事务之外独立提交（设计 1.6 节）：失败计数不随落库事务回滚，作废才生效
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    sendCode(jia, "13900000002");
    String code = boundAccounts.latestCode(jia, "13900000002");

    for (int attempt = 1; attempt <= 5; attempt++) {
      HttpResponse<String> response =
          requests.postJsonWithSession(
              AccountSecurityController.PATH_PHONE,
              jia.token(),
              body("phone", "13900000002", "code", "000000"));
      assertThat(response.statusCode()).as("第 %d 次", attempt).isEqualTo(422);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("第 %d 次", attempt)
          .isEqualTo("ACC_VERIFICATION_CODE_INVALID");
    }

    HttpResponse<String> sixth =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", code));
    assertThat(sixth.statusCode()).as("第 6 次用正确的码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(sixth, objectMapper))
        .isEqualTo("ACC_VERIFICATION_CODE_REVOKED");
  }

  @Test
  @DisplayName("绑定手机号时验证码过期、从没发过码都是 INVALID，不是作废的 REVOKED（BND-I21）")
  void expiredOrNeverIssuedCodeIsInvalidNotRevoked() throws Exception {
    // BND-I21（需求第 6 条；设计 1.6 节）：没有可用的行时照找回密码的提交区分——过期、从没发过统一 INVALID，
    // 只有输错 5 次作废才是 REVOKED（BND-I11）。产品负责人 2026-12-31 确认改成和找回一致
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    sendCode(jia, "13900000002");
    String code = boundAccounts.latestCode(jia, "13900000002");
    TestClock.advance(Duration.ofMinutes(6));

    HttpResponse<String> expired =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", code));
    assertThat(expired.statusCode()).as("过期的码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(expired, objectMapper))
        .as("过期的码")
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    HttpResponse<String> neverIssued =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000009", "code", "123456"));
    assertThat(neverIssued.statusCode()).as("从没发过码的号码").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(neverIssued, objectMapper))
        .as("从没发过码的号码")
        .isEqualTo("ACC_VERIFICATION_CODE_INVALID");

    // 用户仍未绑定；绑定失败不写审计（设计 5.5 节的口径，用例的预期）
    assertThat(getMe(jia).phone()).isNull();
    Integer boundAudits =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'PHONE_BOUND'",
            Integer.class,
            jia.userId().toString());
    assertThat(boundAudits).as("绑定成功的审计没有新行").isZero();
  }

  @Test
  @DisplayName("发码和取码：200 带空对象，取到 6 位数字，11 位查询串规范化成 E.164，重发的码不同（VC-I01）")
  void sendAndFetchCodeShape() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    HttpResponse<String> sent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000002"));
    assertThat(sent.statusCode()).isEqualTo(200);
    assertThat(sent.body()).isEqualTo("{}");

    // E.164 的 + 在查询串里按百分号编码发（原始的 + 会被服务端按表单解码成空格）
    HttpResponse<String> byE164 =
        requests.getWithCookie(TestSmsController.PATH + "?phone=%2B8613900000002", jia.token());
    assertThat(byE164.statusCode()).isEqualTo(200);
    String first = objectMapper.readValue(byE164.body(), LatestCodeShape.class).code();
    assertThat(first).matches("\\d{6}");

    // 11 位的查询串同样取到（服务端规范化成 E.164）
    HttpResponse<String> byRaw =
        requests.getWithCookie(TestSmsController.PATH + "?phone=13900000002", jia.token());
    assertThat(byRaw.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(byRaw.body(), LatestCodeShape.class).code()).isEqualTo(first);

    // 拨过 60 秒窗口再发：同号覆盖旧值，取到的是新码
    TestClock.advance(Duration.ofSeconds(61));
    sendCode(jia, "13900000002");
    String second = boundAccounts.latestCode(jia, "13900000002");
    assertThat(second).matches("\\d{6}");
    assertThat(second).as("重发的码和第一次不同").isNotEqualTo(first);
  }

  @Test
  @DisplayName("60 秒的窗口左闭右开：59 秒时 422 TOO_FREQUENT，恰好 60 秒整 200（VC-I02）")
  void sixtySecondWindowIsLeftClosedRightOpen() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    sendCode(jia, "13900000003");

    TestClock.advance(Duration.ofSeconds(59));
    HttpResponse<String> tooSoon =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000003"));
    assertThat(tooSoon.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(tooSoon, objectMapper)).isEqualTo("ACC_SMS_TOO_FREQUENT");

    TestClock.advance(Duration.ofSeconds(1));
    HttpResponse<String> exactlySixty =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000003"));
    assertThat(exactlySixty.statusCode()).as("恰好 60 秒整的那条不再计入窗口").isEqualTo(200);
  }

  @Test
  @DisplayName("同一个号码每天 10 条：第 10 条是边界、第 11 条拒绝，上海时间的自然日翻篇后可以再发（VC-I03）")
  void perPhoneDailyLimitResetsOnShanghaiMidnight() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    for (int i = 0; i < 10; i++) {
      sendCode(jia, "13900000003"); // 每条间隔 61 秒（sendCode 之前拨），避开 60 秒窗口
      TestClock.advance(Duration.ofSeconds(61));
    }
    // 第 11 条：每号每天 10 条用完
    HttpResponse<String> eleventh =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000003"));
    assertThat(eleventh.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(eleventh, objectMapper))
        .isEqualTo("ACC_SMS_DAILY_LIMIT_REACHED");

    // 拨到上海时间的次日（T0+15 小时是 2026-12-30 00:00 上海）：自然日翻篇，计数重新开始
    TestClock.set(T0.plus(Duration.ofHours(15)));
    HttpResponse<String> nextDay =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000003"));
    assertThat(nextDay.statusCode()).as("自然日翻篇后 200").isEqualTo(200);
  }

  @Test
  @DisplayName("每个用户每天 10 条换号码也算：两个号码各 5 条，第 11 条换了新号也拒绝（VC-I04）")
  void perUserDailyLimitCountsAcrossNumbers() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());

    long offset = 0;
    for (int i = 0; i < 5; i++) {
      TestClock.set(T0.plusSeconds(offset));
      sendCode(jia, "13900000004"); // 同一时刻只对一个号码发（60 秒窗口按手机号计，互不挤）
      TestClock.set(T0.plusSeconds(offset + 1));
      sendCode(jia, "13900000005");
      offset += 61;
    }

    HttpResponse<String> eleventh =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000006"));
    assertThat(eleventh.statusCode()).as("换号码的第 11 条").isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(eleventh, objectMapper))
        .isEqualTo("ACC_SMS_DAILY_LIMIT_REACHED");
  }

  @Test
  @DisplayName("账号操作限流：同一个用户每分钟 10 次，第 11 次 429 带 Retry-After，乙不受影响（VC-I05）")
  void accountActionRateLimitIsPerUser() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    // 10 个不同的号码：不撞每号 60 秒与每天的配额，全部过了限流这一关（成败都计数）
    for (int i = 11; i <= 20; i++) {
      HttpResponse<String> response =
          requests.postJsonWithSession(
              AccountSecurityController.PATH_PHONE_CODE,
              jia.token(),
              body("phone", "139000000" + i));
      assertThat(response.statusCode()).as("号码 139000000%d", i).isEqualTo(200);
    }

    HttpResponse<String> limited =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000021"));
    assertThat(limited.statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(ErrorResponseAssert.codeOf(limited, objectMapper)).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);

    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());
    HttpResponse<String> other =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, yi.token(), body("phone", "13900000023"));
    assertThat(other.statusCode()).as("限流的键是用户，乙不受影响").isEqualTo(200);
  }

  @Test
  @DisplayName("日志里没有号码和验证码的明文、有掩码；Logback 的掩码规则把两种形态都盖住（VC-I06）")
  void logsCarryOnlyMaskedPhonesAndNoCodePlaintext() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    List<ILoggingEvent> logs;
    String code;
    try (TestLogs captured = TestLogs.capturing()) {
      sendCode(jia, "13900000002");
      code = boundAccounts.latestCode(jia, "13900000002");
      HttpResponse<String> wrongBind =
          requests.postJsonWithSession(
              AccountSecurityController.PATH_PHONE,
              jia.token(),
              body("phone", "13900000002", "code", "000000"));
      assertThat(wrongBind.statusCode()).isEqualTo(422);
      logs = captured.events();
    }

    assertThat(logs).as("防“空捕获假通过”").isNotEmpty();
    for (String secret : List.of("13900000002", "+8613900000002", code)) {
      assertThat(logs)
          .as("日志里没有 %s（验证码不进日志）", secret)
          .allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(secret));
    }
    assertThat(logs)
        .as("应用自己这一层的掩码（PhoneNumber.toString）")
        .anySatisfy(event -> assertThat(TestLogs.textOf(event)).contains("139****0002"));

    // Logback 的兜底规则（MaskingMessageConverter）：用真实装配的 CONSOLE 编码器再钉一次——
    // TestLogs.textOf 取的是原始消息、不经过 pattern，两层要分开钉
    Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ch.qos.logback.core.Appender<ILoggingEvent> console = rootLogger.getAppender("CONSOLE");
    assertThat(console).as("logback-spring.xml 装配的 CONSOLE appender").isNotNull();
    @SuppressWarnings("unchecked")
    Encoder<ILoggingEvent> encoder = ((ConsoleAppender<ILoggingEvent>) console).getEncoder();
    LoggingEvent event =
        new LoggingEvent(
            "io.github.cwowhappy.familyfinance.AccountSecurityEndpointsIntegrationTest",
            rootLogger,
            Level.INFO,
            "两种形态 13900000002 和 +8613900000002 都要掩",
            null,
            null);
    String encoded =
        StandardCharsets.UTF_8.decode(java.nio.ByteBuffer.wrap(encoder.encode(event))).toString();
    assertThat(encoded).contains("139****0002").contains("+86139****0002");
    assertThat(encoded).doesNotContain("13900000002").doesNotContain("+8613900000002");
  }

  @Test
  @DisplayName("替身网关按测试开关失败：422 ACC_SMS_SEND_FAILED、刚插的验证码行删掉，紧接着重发 200（VC-I07）")
  void gatewayFailureDeletesTheRowAndRetrySucceedsImmediately() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    // 替身网关按运行时类型有两个候选（smsGateway 和 sentSmsCodes 指同一个实例），经限定名注入再向下转
    FixedSmsGateway fixed = (FixedSmsGateway) smsGateway;
    fixed.failNextSend();

    HttpResponse<String> failed =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000002"));
    assertThat(failed.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(failed, objectMapper)).isEqualTo("ACC_SMS_SEND_FAILED");
    assertThat(verificationCodeRows(jia.userId())).as("失败删行").isZero();

    // 开关只管下一次，不拨时钟立刻重发：窗口从失败那次不算（行已删掉）
    HttpResponse<String> retried =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000002"));
    assertThat(retried.statusCode()).as("立刻重试").isEqualTo(200);
    assertThat(verificationCodeRows(jia.userId())).isEqualTo(1);
  }

  @Test
  @DisplayName("绑定后密文列无明文、盲索引与现算相等、phone_bound_at 有值（ENC-D01）")
  void boundUserRowStoresCiphertextBlindIndexAndBoundAt() throws Exception {
    // 绑定经接口走（照 BND-I07 的流程）
    TestAccounts.TestAccount jia = testAccounts.create("enc" + TestNames.randomSuffix());
    sendCode(jia, "13900000002");
    String code = boundAccounts.latestCode(jia, "13900000002");
    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", code));
    assertThat(bound.statusCode()).isEqualTo(200);

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT phone_ciphertext, phone_blind_index, phone_bound_at FROM users WHERE id = ?::uuid",
            jia.userId().toString());
    String ciphertext = (String) row.get("phone_ciphertext");
    assertThat(ciphertext).doesNotContain("13900000002");
    // 列值是“版本:初始向量:密文”三段（用例原文）：版本是十进制数字，两段各是标准 Base64、非空
    assertThat(ciphertext)
        .as("列值是“版本:初始向量:密文”三段")
        .matches("^[0-9]+:[A-Za-z0-9+/=]+:[A-Za-z0-9+/=]+$");
    assertThat(fieldCipher.decrypt(ciphertext)).isEqualTo("+8613900000002");
    assertThat((String) row.get("phone_blind_index"))
        .isEqualTo(fieldCipher.blindIndex("+8613900000002"))
        .as("64 个小写十六进制字符（HMAC-SHA256）")
        .matches("^[0-9a-f]{64}$");
    assertThat(row.get("phone_bound_at")).as("绑定时刻有值").isNotNull();
  }

  @Test
  @DisplayName("直接换列：按值对象读回新号码、按新盲索引查得到、按旧盲索引查不到（ENC-D02）")
  void swappingColumnsKeepsCipherAndBlindIndexInStep() throws Exception {
    // 先经接口造一个绑定了 13900000002 的用户（夹具约定：密文与盲索引都经同一个 FieldCipher 算）
    TestAccounts.TestAccount jia = testAccounts.create("enc" + TestNames.randomSuffix());
    sendCode(jia, "13900000002");
    String code = boundAccounts.latestCode(jia, "13900000002");
    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            jia.token(),
            body("phone", "13900000002", "code", code));
    assertThat(bound.statusCode()).isEqualTo(200);

    String oldBlindIndex = fieldCipher.blindIndex("+8613900000002");
    String newBlindIndex = fieldCipher.blindIndex("+8613900000003");
    jdbcTemplate.update(
        "UPDATE users SET phone_ciphertext = ?, phone_blind_index = ? WHERE id = ?::uuid",
        fieldCipher.encrypt("+8613900000003"),
        newBlindIndex,
        jia.userId().toString());

    assertThat(users.findById(jia.userId()).orElseThrow().getPhone().value())
        .as("转换器读出来是值对象，业务代码不接触密文")
        .isEqualTo("+8613900000003");
    assertThat(users.findByPhoneBlindIndex(newBlindIndex).orElseThrow().getId())
        .as("按新盲索引查得到")
        .isEqualTo(jia.userId());
    assertThat(users.findByPhoneBlindIndex(oldBlindIndex)).as("按旧盲索引查不到").isEmpty();
  }

  @Test
  @DisplayName("家庭里别人的号码不出接口：成员列表没有 phone 字段和明文，ACC_PHONE_TAKEN 的正文没有明文（ENC-I01）")
  void familyEndpointsCarryNoPhonePlaintext() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("encjia" + TestNames.randomSuffix());
    TestAccounts.TestAccount yi = boundAccounts.createYi("encyi" + TestNames.randomSuffix());
    UUID familyId = testFamilies.createFamily(jia.userId(), "家庭" + TestNames.randomSuffix());
    testFamilies.addMember(familyId, yi.userId());

    // 乙自己看是完整号码（照 BND-I01，这里是 ENC-I01 的前置）
    assertThat(getMe(yi).phone()).isEqualTo("+8613900000001");

    HttpResponse<String> memberships =
        requests.getWithCookie("/api/v1/families/current/memberships", jia.token());
    assertThat(memberships.statusCode()).isEqualTo(200);
    assertThat(memberships.body())
        .as("成员条目没有 phone 字段，正文没有号码的明文")
        .doesNotContain("\"phone\"")
        .doesNotContain("13900000001")
        .doesNotContain("+8613900000001");

    // 甲对乙绑定的号码发一次码触发 ACC_PHONE_TAKEN：正文与异常消息里没有明文
    HttpResponse<String> taken =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, jia.token(), body("phone", "13900000001"));
    assertThat(taken.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(taken, objectMapper)).isEqualTo("ACC_PHONE_TAKEN");
    assertThat(taken.body()).doesNotContain("13900000001", "+8613900000001");
  }

  /** 发一条绑定验证码（先拨过 60 秒窗口的用例自己先拨）。 */
  private void sendCode(TestAccounts.TestAccount account, String phone)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE,
            account.token(),
            IntegrationHttp.json(Map.of("phone", phone)));
    assertThat(response.statusCode()).as("发码应该成功：%s", response.body()).isEqualTo(200);
  }

  /** 当前用户的资料。 */
  private UserResponse getMe(TestAccounts.TestAccount account)
      throws IOException, InterruptedException {
    HttpResponse<String> response = requests.getWithCookie(UserController.PATH_ME, account.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(response.body(), UserResponse.class);
  }

  /** 直插一条可用的验证码行（BND-I05 的前置）：盐与散列照聚合的算法算（HMAC-SHA256(盐, 码)），盲索引经同一个 FieldCipher 算。 */
  private UUID insertUsableCode(UUID userId, String phone, String code) {
    UUID id = UUID.randomUUID();
    byte[] salt = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);
    jdbcTemplate.update(
        """
        INSERT INTO verification_codes (id, user_id, purpose, phone_blind_index, code_salt,
            code_hash, attempt_count, expires_at, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'BIND_PHONE', ?, ?, ?, 0, ?, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        fieldCipher.blindIndex("+86" + phone),
        salt,
        hmac(salt, code),
        java.sql.Timestamp.from(T0.plus(Duration.ofMinutes(5))),
        java.sql.Timestamp.from(T0),
        java.sql.Timestamp.from(T0));
    return id;
  }

  /** 照应用服务的散列算法：HMAC-SHA256(盐, 验证码字符串)。 */
  private static byte[] hmac(byte[] salt, String code) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(salt, "HmacSHA256"));
      return mac.doFinal(code.getBytes(StandardCharsets.UTF_8));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** 某行验证码的用掉时间。 */
  private Instant queryConsumedAt(UUID codeRowId) {
    return jdbcTemplate.queryForObject(
        "SELECT consumed_at FROM verification_codes WHERE id = ?::uuid",
        (rs, rowNum) ->
            rs.getObject("consumed_at", java.time.OffsetDateTime.class) == null
                ? null
                : rs.getObject("consumed_at", java.time.OffsetDateTime.class).toInstant(),
        codeRowId.toString());
  }

  /** 某用户 PHONE_UNBOUND 审计的对象（掩码的号码）。 */
  private String phoneUnboundTarget(UUID userId, String result) {
    return jdbcTemplate.queryForObject(
        "SELECT target FROM audit_logs WHERE user_id = ?::uuid AND action = 'PHONE_UNBOUND' AND result = ?",
        String.class,
        userId.toString(),
        result);
  }

  /** 某用户的 PHONE_UNBOUND 审计行数。 */
  private int phoneUnboundAudits(UUID userId, String result) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = 'PHONE_UNBOUND' AND result = ?",
            Integer.class,
            userId.toString(),
            result);
    return count == null ? 0 : count;
  }

  /** 某用户在 verification_codes 里的行数。 */
  private int verificationCodeRows(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM verification_codes WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 键值对的 JSON 正文。 */
  private String body(String... pairs) {
    Map<String, Object> map = new java.util.LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], pairs[i + 1]);
    }
    return IntegrationHttp.json(map);
  }

  /** 测试取码接口的响应形状（不引主代码的 DTO，测试自己声明）。 */
  record LatestCodeShape(String code) {}
}
