package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.service.InvitationCodeGenerator;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 邀请的四个接口（生成、查看有效、校验、接受）在整条主过滤链上的行为： 401、必须先改密码由过滤器给出（FAM-I01、I02 的第四段）， 业务规则对着真实的库核对。 用例是 INV-I01
 * 到 I30、I33 到 I36、FAM-I14 的第四段、PER-I15 的第三段和 PROF-I22， 见 test-cases/邀请.md、家庭.md、账本与权限.md、成员档案.md。
 *
 * <p>查看和接受共用一个限流器（决策 13），计数按客户端地址：每条用例分配自己的地址（照 {@code LoginIntegrationTest}）， check、accept 一律经
 * {@link #postAs} 发出，额度不和别的用例串。 INV-I08 的生成器替身是嵌套的 {@link FixedInvitationCodes}（只对本类生效），队列空了照常随机生成，
 * 别的用例不受影响。时间用 {@code TestClock}：从用例里的 T0（2026-12-28 08:00 UTC，见 test-cases/邀请.md 的开头）起算，过期的用例拨过去。
 * 响应按 {@code Map} 逐字段断言，写法照 {@code FamilyEndpointsIntegrationTest}。 用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class InvitationEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0（test-cases/邀请.md 的开头）：造数据的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-28T08:00:00Z");

  /** 邀请的有效期：7 天（FS-ACC-04）。 */
  private static final Duration VALIDITY = Duration.ofDays(7);

  /** 合格的格式：8 位，每一位都在 2 到 9、A 到 Z 里且不是 I、O（和数据库的 ck_invitations_code 一致）。 */
  private static final String VALID_FORMAT = "^[2-9A-HJ-NP-Z]{8}$";

  /** 限流的窗口：60 秒（决策 13）。 */
  private static final Duration RATE_LIMIT_WINDOW = Duration.ofSeconds(60);

  /** 没有用的码（格式合格、库里不会有）：限流和无效码的用例正文随便给的那一个。 */
  private static final String UNUSED_CODE = "ZZZZ4444";

  /** 直接插邀请的码用的随机源（TestFamilies 的先例）。 */
  private static final java.security.SecureRandom CODE_RANDOM = new java.security.SecureRandom();

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private MemberProfileRepository memberProfiles;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private java.time.Clock clock;

  private IntegrationHttp http;

  /** 这条用例自己的客户端地址：check、accept 的限流计数不和别的用例串。 */
  private String address;

  @BeforeEach
  void setUp() {
    TestClock.set(T0);
    FixedInvitationCodes.CODES.clear();
    http = IntegrationHttp.create(port, objectMapper);
    address = TestClients.clientIp();
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
    FixedInvitationCodes.CODES.clear();
  }

  /**
   * INV-I08 的生成器替身（照 {@code TestClockConfig} 的做法）：队列里有码就按次序返回， 空了照常随机生成——嵌套配置对本类的全部用例生效，
   * 别的用例要的是真随机。
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedInvitationCodes {

    static final Queue<String> CODES = new ConcurrentLinkedQueue<>();

    @Bean
    @Primary
    InvitationCodeGenerator fixedInvitationCodeGenerator() {
      return new InvitationCodeGenerator() {
        @Override
        public String next() {
          String fixed = CODES.poll();
          return fixed != null ? fixed : super.next();
        }
      };
    }
  }

  // ---------------------------------------------------------------- FAM-I01、I02：登录和必须先改密码（四个端点各一条）

  @Test
  @DisplayName("没有登录时生成邀请是 401（INV-I01；FAM-I01 的生成端点）")
  void issueWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", null, Map.of());

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时查看有效邀请是 401（FAM-I01 的查看端点）")
  void activeWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response = http.get("/api/v1/families/current/invitations/active", null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时校验邀请是 401（INV-I13；FAM-I01 的 check 端点）")
  void checkWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        postAs("/api/v1/invitations/check", null, IntegrationHttp.json(Map.of("code", "ABCDEFGH")));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时接受邀请是 401（INV-I21；FAM-I01 的 accept 端点）")
  void acceptWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            null,
            IntegrationHttp.json(Map.of("code", "ABCDEFGH", "newProfile", Map.of("name", "小张"))));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，生成邀请是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02 的生成端点）")
  void mustChangePasswordBlocksIssue() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("invi" + suffix(), true);

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", account.token(), Map.of());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，查看有效邀请是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02 的查看端点）")
  void mustChangePasswordBlocksActive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("inva" + suffix(), true);

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，校验邀请是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02 的 check 端点）")
  void mustChangePasswordBlocksCheck() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("invc" + suffix(), true);

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/check",
            account.token(),
            IntegrationHttp.json(Map.of("code", "ABCDEFGH")));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，接受邀请是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02 的 accept 端点）")
  void mustChangePasswordBlocksAccept() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("invj" + suffix(), true);

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            account.token(),
            IntegrationHttp.json(Map.of("code", "ABCDEFGH", "newProfile", Map.of("name", "小张"))));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  // ---------------------------------------------------------------- INV-I02 到 I06、I09：生成邀请

  @Test
  @DisplayName("成员调生成邀请是 403，库里没有新的邀请（INV-I02）")
  void memberCannotIssueInvitation() throws Exception {
    // INV-I02（GR-05；验收 11）
    TestAccounts.TestAccount zhang = testAccounts.create("invm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("invml" + suffix());
    testFamilies.addMember(familyId, li.userId());
    int invitationsBefore = invitationCountOf(familyId);

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", li.token(), Map.of());

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(invitationCountOf(familyId))
        .as("库里没有新的邀请（夹具造成员关系时留下的一条已使用的邀请不算）")
        .isEqualTo(invitationsBefore);
  }

  @Test
  @DisplayName("管理员生成邀请：201，码 8 位合格、状态有效、有效期至是创建时刻加 7 天（INV-I03）")
  void issueReturnsActiveInvitationWithSevenDayValidity() throws Exception {
    // INV-I03（FS-ACC-04 处理逻辑第 1 步；验收 7）
    TestAccounts.TestAccount zhang = testAccounts.create("invn" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    String code = (String) body.get("code");
    assertThat(code).matches(VALID_FORMAT);
    assertThat(body.get("status")).isEqualTo("ACTIVE");
    assertThat((String) body.get("id")).isNotBlank();
    Instant createdAt = Instant.parse((String) body.get("createdAt"));
    Instant expiresAt = Instant.parse((String) body.get("expiresAt"));
    assertThat(expiresAt).isEqualTo(createdAt.plus(VALIDITY));
  }

  @Test
  @DisplayName("重新生成：码换了，旧的失效、库里有效的恰好一条，旧码 check 是 422 ACC_INVITATION_INVALID（INV-I04）")
  void reissueInvalidatesOldCode() throws Exception {
    // INV-I04（FS-ACC-04 处理逻辑第 2 步；验收 8）
    TestAccounts.TestAccount zhang = testAccounts.create("invr" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    testFamilies.issueInvitation(familyId, zhang.userId());
    String oldCode = activeInvitationCode(familyId);

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    String newCode = (String) readMap(response).get("code");
    assertThat(newCode).isNotEqualTo(oldCode);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, oldCode))
        .as("旧的码已失效")
        .isEqualTo("INVALID");
    assertThat(activeInvitationCount(familyId)).as("有效的恰好一条").isEqualTo(1);
    HttpResponse<String> check =
        postAs(
            "/api/v1/invitations/check",
            testAccounts.create("invrw" + suffix()).token(),
            IntegrationHttp.json(Map.of("code", oldCode)));
    http.assertError(check, 422, "ACC_INVITATION_INVALID");
  }

  @Test
  @DisplayName("连续重新生成 5 次：每次 201，没有 500，有效的始终恰好一条（INV-I05）")
  void reissueFiveTimesKeepsExactlyOneActiveInvitation() throws Exception {
    // INV-I05（设计 1.2 节的两步保存）
    TestAccounts.TestAccount zhang = testAccounts.create("inv5" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    Set<String> codes = new HashSet<>();

    for (int i = 1; i <= 5; i++) {
      HttpResponse<String> response =
          http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());

      assertThat(response.statusCode()).as("第 %d 次生成，响应正文：%s", i, response.body()).isEqualTo(201);
      codes.add((String) readMap(response).get("code"));
      assertThat(activeInvitationCount(familyId)).as("第 %d 次生成之后有效的邀请", i).isEqualTo(1);
    }

    assertThat(codes).hasSize(5);
  }

  @Test
  @DisplayName("家庭已有 10 个成员时生成邀请是 422 ACC_MEMBER_LIMIT_EXCEEDED（INV-I06）")
  void issueForFullFamilyIsMemberLimitExceeded() throws Exception {
    // INV-I06（ACC-R01；FS-ACC-04 异常第 3 条；验收 10）
    TestAccounts.TestAccount zhang = testAccounts.create("invf" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    fillFamilyWithMembers(familyId, 9);

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());

    http.assertError(response, 422, "ACC_MEMBER_LIMIT_EXCEEDED");
  }

  @Test
  @DisplayName("生成器换成替身：第一次给一个库里已有的码，第二次给新码，201 的 code 是新码（INV-I08）")
  void reissuesWhenGeneratedCodeAlreadyExists() throws Exception {
    // INV-I08（设计 1.2 节；决策 12）：替身的队列里先放库里已有的码甲、再放新码乙——
    // 服务的查重（invitationCodeExists）发现码甲用过，重新生成，用例钉的就是这一步重试
    TestAccounts.TestAccount zhang = testAccounts.create("inv8z" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    testFamilies.issueInvitation(familyId, zhang.userId());
    String codeA = activeInvitationCode(familyId);
    String codeB = anUnusedCode();
    FixedInvitationCodes.CODES.add(codeA);
    FixedInvitationCodes.CODES.add(codeB);

    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    assertThat(readMap(response).get("code")).as("查重之后重新生成，回的是新码").isEqualTo(codeB);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, codeA))
        .as("码甲已失效")
        .isEqualTo("INVALID");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, codeB))
        .as("码乙有效")
        .isEqualTo("ACTIVE");
    assertThat(activeInvitationCount(familyId)).as("有效的恰好一条").isEqualTo(1);
    // 队列里的两个码在这一次 POST 里被消费掉，别漏到后面的用例
    assertThat(FixedInvitationCodes.CODES).isEmpty();
  }

  /** 造一个格式合格、库里没有的码（INV-I08 的新码用）。 */
  private String anUnusedCode() {
    String code;
    do {
      StringBuilder builder = new StringBuilder(8);
      for (int i = 0; i < 8; i++) {
        builder.append(InvitationCodeGenerator.CODE_CHARACTERS.charAt(CODE_RANDOM.nextInt(32)));
      }
      code = builder.toString();
    } while (invitationCodeExists(code));
    return code;
  }

  @Test
  @DisplayName("两个家庭的管理员各生成 50 次：100 个码互不相同（INV-I09）")
  void hundredIssuedCodesAreAllDistinct() throws Exception {
    // INV-I09（验收 13）
    TestAccounts.TestAccount zhang = testAccounts.create("invh" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount zhao = testAccounts.create("invhz" + suffix());
    testFamilies.createFamily(zhao.userId(), "李家");
    Set<String> codes = new HashSet<>();

    for (int i = 0; i < 50; i++) {
      codes.add(issueAndGetCode(zhang));
      codes.add(issueAndGetCode(zhao));
    }

    assertThat(codes).hasSize(100);
  }

  // ---------------------------------------------------------------- INV-I07、I10 到 I12：查看有效邀请

  @Test
  @DisplayName("查看有效邀请：200，码是那条邀请的，有效期至还是创建时刻加 7 天（INV-I07）")
  void activeInvitationIsVisibleAnytime() throws Exception {
    // INV-I07（验收 9）
    TestAccounts.TestAccount zhang = testAccounts.create("invq" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.issueInvitation(familyId, zhang.userId());
    String code = activeInvitationCode(familyId);

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", zhang.token());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("code")).isEqualTo(code);
    assertThat(Instant.parse((String) body.get("expiresAt"))).isEqualTo(T0.plus(VALIDITY));
    assertThat(body.get("status")).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("没有有效邀请时查看是 404（INV-I10）")
  void activeWithoutInvitationIsNotFound() throws Exception {
    // INV-I10（设计 2.1 节）
    TestAccounts.TestAccount zhang = testAccounts.create("invo" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", zhang.token());

    http.assertError(response, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("邀请过期之后再查看是 404，库里的状态不变（INV-I11）")
  void expiredInvitationIsNotReturnedAndStatusUnchanged() throws Exception {
    // INV-I11（设计 2.2 节）
    TestAccounts.TestAccount zhang = testAccounts.create("inve" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.issueInvitation(familyId, zhang.userId());
    String code = activeInvitationCode(familyId);
    TestClock.set(T0.plus(VALIDITY).plusSeconds(1));

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", zhang.token());

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, code))
        .as("过期的按无效处理，不改状态")
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("成员查看有效邀请是 403（INV-I12）")
  void memberCannotSeeActiveInvitation() throws Exception {
    // INV-I12（GR-05）
    TestAccounts.TestAccount zhang = testAccounts.create("invsm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("invsl" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", li.token());

    http.assertError(response, 403, "FORBIDDEN");
  }

  // ---------------------------------------------------------------- INV-I14 到 I20：校验邀请

  @Test
  @DisplayName("校验邀请：家庭名称、有效期至、未绑定的状态正常的档案（INV-I14）")
  void checkReturnsFamilyNameExpiryAndUnboundProfiles() throws Exception {
    // INV-I14（FS-ACC-04 处理逻辑第 5、6 步；US-ACC-04；验收 16）
    TestAccounts.TestAccount zhang = testAccounts.create("inpk" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);
    testFamilies.addMemberProfile(familyId, zhangMembershipId, "张三");
    UUID unboundProfileId = testFamilies.addMemberProfile(familyId, null, "小张");
    archivedProfile(familyId, "小李");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    testFamilies.issueInvitation(familyId, zhang.userId());
    String code = activeInvitationCode(familyId);
    TestAccounts.TestAccount wang = testAccounts.create("inpw" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/check", wang.token(), IntegrationHttp.json(Map.of("code", code)));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("familyName")).isEqualTo("张家");
    assertThat(Instant.parse((String) body.get("expiresAt"))).isEqualTo(T0.plus(VALIDITY));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> unbound = (List<Map<String, Object>>) body.get("unboundProfiles");
    assertThat(unbound).hasSize(1);
    assertThat(unbound.get(0).get("id")).isEqualTo(unboundProfileId.toString());
    assertThat(unbound.get(0).get("name")).isEqualTo("小张");
    assertThat(unbound.get(0).get("relationship")).isEqualTo("OTHER");
  }

  @Test
  @DisplayName("校验邀请的码不分大小写、可以带连字符和空格（INV-I15）")
  void checkNormalizesCode() throws Exception {
    // INV-I15（补充说明第 9 条；验收 14）
    TestAccounts.TestAccount zhang = testAccounts.create("inzn" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    testFamilies.issueInvitation(familyId, zhang.userId());
    String code = activeInvitationCode(familyId);
    TestAccounts.TestAccount wang = testAccounts.create("inzw" + suffix());

    HttpResponse<String> lower =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", code.toLowerCase())));
    HttpResponse<String> dashed =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", code.substring(0, 4) + "-" + code.substring(4))));
    HttpResponse<String> spaced =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", " " + code + " ")));

    assertThat(lower.statusCode()).as("响应正文：%s", lower.body()).isEqualTo(200);
    assertThat(dashed.statusCode()).as("响应正文：%s", dashed.body()).isEqualTo(200);
    assertThat(spaced.statusCode()).as("响应正文：%s", spaced.body()).isEqualTo(200);
  }

  @Test
  @DisplayName("校验失败的码：已失效、已使用、不存在、已过期、7 位、含 0，都是 422 ACC_INVITATION_INVALID 且没有家庭名称（INV-I16）")
  void checkRejectsUnusableCodes() throws Exception {
    // INV-I16（FS-ACC-04 异常第 1 条；验收 17）
    TestAccounts.TestAccount zhao = testAccounts.create("inuz" + suffix());
    UUID f2 = testFamilies.createFamily(zhao.userId(), "李家");
    testFamilies.createFamilyLedger(f2, "李家", zhao.userId());
    // 先造成员（夹具的 addMember 会生成并用掉一条邀请，得到“已使用”的码），再生成两次（得到“已失效”和“有效”的码）
    TestAccounts.TestAccount usedBy = testAccounts.create("inuu" + suffix());
    testFamilies.addMember(f2, usedBy.userId());
    String used = latestInvitationCodeByStatus("USED");
    testFamilies.issueInvitation(f2, zhao.userId());
    String invalidated = activeInvitationCode(f2);
    testFamilies.issueInvitation(f2, zhao.userId());
    String expired = activeInvitationCode(f2);
    TestClock.set(T0.plus(VALIDITY).plusSeconds(1));
    TestAccounts.TestAccount wang = testAccounts.create("inuw" + suffix());

    HttpResponse<String> invalid =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", invalidated)));
    HttpResponse<String> usedCheck =
        postAs(
            "/api/v1/invitations/check", wang.token(), IntegrationHttp.json(Map.of("code", used)));
    HttpResponse<String> unknown =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", UNUSED_CODE)));
    HttpResponse<String> expiredCheck =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", expired)));
    HttpResponse<String> tooShort =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", "ABCDEFG")));
    HttpResponse<String> withZero =
        postAs(
            "/api/v1/invitations/check",
            wang.token(),
            IntegrationHttp.json(Map.of("code", "ABCDEFG0")));

    for (HttpResponse<String> response :
        List.of(invalid, usedCheck, unknown, expiredCheck, tooShort, withZero)) {
      ErrorResponse body = http.assertError(response, 422, "ACC_INVITATION_INVALID");
      assertThat(response.body()).as("正文里没有家庭名称").doesNotContain("familyName");
      assertThat(body.details()).isEmpty();
    }
  }

  @Test
  @DisplayName("别的家庭的成员校验是 422 ACC_ALREADY_IN_FAMILY，没有家庭名称（INV-I17）")
  void checkByMemberOfOtherFamilyIsAlreadyInFamily() throws Exception {
    // INV-I17（BR-01；FS-ACC-04 异常第 2 条；验收 17）
    TestAccounts.TestAccount zhang = testAccounts.create("inaz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("inal" + suffix());
    // li 自己建了家庭（李家），是这个家庭里状态正常的成员
    testFamilies.createFamily(li.userId(), "李家");

    HttpResponse<String> response =
        postAs("/api/v1/invitations/check", li.token(), IntegrationHttp.json(Map.of("code", code)));

    ErrorResponse body = http.assertError(response, 422, "ACC_ALREADY_IN_FAMILY");
    assertThat(response.body()).doesNotContain("familyName");
    assertThat(body.details()).isEmpty();
  }

  @Test
  @DisplayName("本家庭的成员校验自家的邀请是 422 ACC_ALREADY_MEMBER（INV-I18）")
  void checkByMemberOfSameFamilyIsAlreadyMember() throws Exception {
    // INV-I18（验收 18）
    TestAccounts.TestAccount zhang = testAccounts.create("inbz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("inbl" + suffix());
    testFamilies.addMember(f1, li.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);

    HttpResponse<String> response =
        postAs("/api/v1/invitations/check", li.token(), IntegrationHttp.json(Map.of("code", code)));

    http.assertError(response, 422, "ACC_ALREADY_MEMBER");
  }

  @Test
  @DisplayName("本家庭的成员接受自家的邀请是 422 ACC_ALREADY_MEMBER（设计 1.2 节）")
  void acceptByMemberOfSameFamilyIsAlreadyMember() throws Exception {
    // 不带编号（设计 1.2 节 accept 编排里锁下重判的第二项，本家庭的成员；聚合的分支在 FAM-U08 的单元用例里，
    // 服务在锁下重判的这一支接口上没有用例走到，补在这里）：码不变、也没有多出成员关系
    TestAccounts.TestAccount zhang = testAccounts.create("inaz2" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("inal2" + suffix());
    testFamilies.addMember(f1, li.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    int membershipsBefore = membershipCount(li.userId(), "ACTIVE");

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));

    http.assertError(response, 422, "ACC_ALREADY_MEMBER");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, code))
        .as("码甲还是有效的")
        .isEqualTo("ACTIVE");
    assertThat(membershipCount(li.userId(), "ACTIVE")).as("没有多出成员关系").isEqualTo(membershipsBefore);
  }

  @Test
  @DisplayName("家庭已有 10 个成员时校验是 422 ACC_MEMBER_LIMIT_EXCEEDED（INV-I19）")
  void checkForFullFamilyIsMemberLimitExceeded() throws Exception {
    // INV-I19（FS-ACC-04 异常第 3 条；验收 17）
    TestAccounts.TestAccount zhang = testAccounts.create("incz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    fillFamilyWithMembers(f1, 9);
    insertActiveInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount wang = testAccounts.create("incw" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/check", wang.token(), IntegrationHttp.json(Map.of("code", code)));

    http.assertError(response, 422, "ACC_MEMBER_LIMIT_EXCEEDED");
  }

  @Test
  @DisplayName("校验不改任何数据：查三次都是 200，邀请还是有效的（INV-I20）")
  void checkDoesNotChangeAnything() throws Exception {
    // INV-I20（补充说明第 11 条）
    TestAccounts.TestAccount zhang = testAccounts.create("indz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount wang = testAccounts.create("indw" + suffix());

    for (int i = 1; i <= 3; i++) {
      HttpResponse<String> response =
          postAs(
              "/api/v1/invitations/check",
              wang.token(),
              IntegrationHttp.json(Map.of("code", code)));
      assertThat(response.statusCode()).as("第 %d 次校验", i).isEqualTo(200);
    }

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, code))
        .as("码还是有效的")
        .isEqualTo("ACTIVE");
  }

  // ---------------------------------------------------------------- INV-I22 到 I30：接受邀请

  @Test
  @DisplayName("绑定已有档案接受邀请：200、家庭和账本对，成员关系、邀请、档案绑定、当前账本都对（INV-I22）")
  void acceptWithExistingProfileJoinsFamilyAndSwitchesLedger() throws Exception {
    // INV-I22（FS-ACC-04 处理逻辑第 6 到 8 步；US-ACC-05；验收 19、20）
    TestAccounts.TestAccount zhang = testAccounts.create("injz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    UUID ledgerP = testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    UUID profileId = testFamilies.addMemberProfile(f1, null, "小张");
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("injl" + suffix());
    UUID personalLedger = li.ledgerId();

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "profileId", profileId.toString())));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("familyId")).isEqualTo(f1.toString());
    assertThat(body.get("ledgerId")).isEqualTo(ledgerP.toString());
    Map<String, Object> membership = membershipOf(li.userId(), f1);
    assertThat(membership.get("role")).isEqualTo("MEMBER");
    assertThat(membership.get("status")).isEqualTo("ACTIVE");
    assertThat(membership.get("join_method")).isEqualTo("INVITED");
    Map<String, Object> invitation =
        jdbcTemplate.queryForMap("SELECT status, used_by FROM invitations WHERE code = ?", code);
    assertThat(invitation.get("status")).isEqualTo("USED");
    assertThat(String.valueOf(invitation.get("used_by"))).isEqualTo(li.userId().toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT membership_id FROM member_profiles WHERE id = ?::uuid",
                String.class,
                profileId.toString()))
        .as("档案绑定到 li")
        .isEqualTo(membershipIdOf(li.userId(), f1).toString());
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", li.token());
    Map<String, Object> ledgerBody = readMap(ledgers);
    assertThat(ledgerBody.get("currentLedgerId")).as("当前账本切到了家庭账本").isEqualTo(ledgerP.toString());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) ledgerBody.get("items");
    assertThat(items).hasSize(2);
    assertThat(ledgerBody.toString()).as("个人账本还在").contains(personalLedger.toString());
  }

  @Test
  @DisplayName("新建档案接受邀请：档案姓名、关系缺省“其他”、绑定到加入的人，档案数加一（INV-I23）")
  void acceptWithNewProfileCreatesBoundProfile() throws Exception {
    // INV-I23（FS-ACC-04 输入字段；验收 16、19）
    TestAccounts.TestAccount zhang = testAccounts.create("inkz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), f1);
    testFamilies.addMemberProfile(f1, zhangMembershipId, "张三");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("inkl" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> profile =
        jdbcTemplate.queryForMap(
            "SELECT name, relationship, membership_id FROM member_profiles WHERE name = ? AND family_id = ?::uuid",
            "李四",
            f1.toString());
    assertThat(profile.get("relationship")).isEqualTo("OTHER");
    assertThat(String.valueOf(profile.get("membership_id")))
        .as("新档案绑定到 li")
        .isEqualTo(membershipIdOf(li.userId(), f1).toString());
    assertThat(profileCount(f1)).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "二选一和 code 的边缘：都没有是 profileId/REQUIRED，都带了是 newProfile/UNEXPECTED，code 没有 NOT_BLANK；数据和邀请不变（INV-I24）")
  void acceptRequiresExactlyOneProfileChoice() throws Exception {
    // INV-I24（设计 2.2 节）
    TestAccounts.TestAccount zhang = testAccounts.create("inlz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("inll" + suffix());

    HttpResponse<String> neither =
        postAs(
            "/api/v1/invitations/accept", li.token(), IntegrationHttp.json(Map.of("code", code)));
    HttpResponse<String> both =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(
                Map.of(
                    "code", code,
                    "profileId", UUID.randomUUID().toString(),
                    "newProfile", Map.of("name", "李四"))));
    HttpResponse<String> noCode =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("profileId", UUID.randomUUID().toString())));

    ErrorResponse neitherBody = http.assertError(neither, 422, "VALIDATION_FAILED");
    assertThat(neitherBody.details()).hasSize(1);
    assertThat(neitherBody.details().get(0).field()).isEqualTo("profileId");
    assertThat(neitherBody.details().get(0).code()).isEqualTo("REQUIRED");
    ErrorResponse bothBody = http.assertError(both, 422, "VALIDATION_FAILED");
    assertThat(bothBody.details()).hasSize(1);
    assertThat(bothBody.details().get(0).field()).isEqualTo("newProfile");
    assertThat(bothBody.details().get(0).code()).isEqualTo("UNEXPECTED");
    ErrorResponse noCodeBody = http.assertError(noCode, 422, "VALIDATION_FAILED");
    assertThat(noCodeBody.details()).hasSize(1);
    assertThat(noCodeBody.details().get(0).field()).isEqualTo("code");
    assertThat(noCodeBody.details().get(0).code()).isEqualTo("NOT_BLANK");
    assertThat(membershipCount(li.userId(), "ACTIVE")).as("没有成员关系").isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, code))
        .as("邀请还是有效的")
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("要绑定的档案不可用：绑定中的、已归档的、别的家庭的、不存在的，都是 422 ACC_PROFILE_NOT_BINDABLE（INV-I25）")
  void acceptRejectsUnbindableProfiles() throws Exception {
    // INV-I25（设计 2.2 节；验收 19）
    TestAccounts.TestAccount zhang = testAccounts.create("inz1" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    UUID boundProfileId =
        testFamilies.addMemberProfile(f1, membershipIdOf(zhang.userId(), f1), "张三");
    UUID archivedId = archivedProfile(f1, "小李");
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount zhao = testAccounts.create("inz2" + suffix());
    UUID f2 = testFamilies.createFamily(zhao.userId(), "李家");
    UUID otherFamilyProfileId = testFamilies.addMemberProfile(f2, null, "老李");
    TestAccounts.TestAccount li = testAccounts.create("inzl" + suffix());

    HttpResponse<String> boundOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "profileId", boundProfileId.toString())));
    HttpResponse<String> archivedOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "profileId", archivedId.toString())));
    HttpResponse<String> otherFamilyOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(
                Map.of("code", code, "profileId", otherFamilyProfileId.toString())));
    HttpResponse<String> unknownOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "profileId", UUID.randomUUID().toString())));

    for (HttpResponse<String> response :
        List.of(boundOne, archivedOne, otherFamilyOne, unknownOne)) {
      http.assertError(response, 422, "ACC_PROFILE_NOT_BINDABLE");
    }
    assertThat(membershipCount(li.userId(), "ACTIVE")).as("li 没有加入").isZero();
  }

  @Test
  @DisplayName("家庭已有 20 个档案时新建档案加入是 422 ACC_PROFILE_LIMIT_EXCEEDED，没有成员关系（INV-I26）")
  void acceptForFullProfilesIsProfileLimitExceeded() throws Exception {
    // INV-I26（ACC-R01；验收 17）
    TestAccounts.TestAccount zhang = testAccounts.create("inxz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    for (int i = 0; i < 20; i++) {
      testFamilies.addMemberProfile(f1, null, "档案" + i);
    }
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("inxl" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));

    http.assertError(response, 422, "ACC_PROFILE_LIMIT_EXCEEDED");
    assertThat(membershipCount(li.userId(), "ACTIVE")).as("没有成员关系").isZero();
  }

  @Test
  @DisplayName("接受失败的码：已失效、已使用、已过期，都是 422 ACC_INVITATION_INVALID，没有成员关系（INV-I27）")
  void acceptRejectsUnusableCodes() throws Exception {
    // INV-I27（验收 17）
    TestAccounts.TestAccount zhao = testAccounts.create("inyz" + suffix());
    UUID f2 = testFamilies.createFamily(zhao.userId(), "李家");
    testFamilies.createFamilyLedger(f2, "李家", zhao.userId());
    // 先造成员（夹具的 addMember 会生成并用掉一条邀请，得到“已使用”的码），再生成两次（得到“已失效”和“有效”的码）
    TestAccounts.TestAccount usedBy = testAccounts.create("inyu" + suffix());
    testFamilies.addMember(f2, usedBy.userId());
    String used = latestInvitationCodeByStatus("USED");
    testFamilies.issueInvitation(f2, zhao.userId());
    String invalidated = activeInvitationCode(f2);
    testFamilies.issueInvitation(f2, zhao.userId());
    String expired = activeInvitationCode(f2);
    TestClock.set(T0.plus(VALIDITY).plusSeconds(1));
    TestAccounts.TestAccount li = testAccounts.create("inyl" + suffix());

    HttpResponse<String> invalidOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", invalidated, "newProfile", Map.of("name", "甲"))));
    HttpResponse<String> usedOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", used, "newProfile", Map.of("name", "乙"))));
    HttpResponse<String> expiredOne =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", expired, "newProfile", Map.of("name", "丙"))));

    for (HttpResponse<String> response : List.of(invalidOne, usedOne, expiredOne)) {
      http.assertError(response, 422, "ACC_INVITATION_INVALID");
    }
    assertThat(membershipCount(li.userId(), "ACTIVE")).as("没有成员关系").isZero();
  }

  @Test
  @DisplayName("别的家庭的成员接受是 422 ACC_ALREADY_IN_FAMILY（INV-I28）")
  void acceptByMemberOfOtherFamilyIsAlreadyInFamily() throws Exception {
    // INV-I28（BR-01；验收 17）
    TestAccounts.TestAccount zhang = testAccounts.create("inzz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("inzq" + suffix());
    // li 自己建了家庭（李家），是这个家庭里状态正常的成员
    testFamilies.createFamily(li.userId(), "李家");

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));

    http.assertError(response, 422, "ACC_ALREADY_IN_FAMILY");
  }

  @Test
  @DisplayName("家庭已有 10 个成员时接受是 422 ACC_MEMBER_LIMIT_EXCEEDED（INV-I29）")
  void acceptForFullFamilyIsMemberLimitExceeded() throws Exception {
    // INV-I29（FS-ACC-04 异常第 3 条；验收 17）
    TestAccounts.TestAccount zhang = testAccounts.create("incz2" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    fillFamilyWithMembers(f1, 9);
    insertActiveInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount wang = testAccounts.create("incw2" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            wang.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "小王"))));

    http.assertError(response, 422, "ACC_MEMBER_LIMIT_EXCEEDED");
  }

  @Test
  @DisplayName("已使用的码再接受是 422 ACC_INVITATION_INVALID，第二个人没有成员关系（INV-I30）")
  void usedCodeCannotBeUsedTwice() throws Exception {
    // INV-I30（补充说明第 11 条；验收 17、19）
    TestAccounts.TestAccount zhang = testAccounts.create("intz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("intl" + suffix());
    HttpResponse<String> joined =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));
    assertThat(joined.statusCode()).as("前置：li 已加入").isEqualTo(200);
    TestAccounts.TestAccount wang = testAccounts.create("intw" + suffix());

    HttpResponse<String> response =
        postAs(
            "/api/v1/invitations/accept",
            wang.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "小王"))));

    http.assertError(response, 422, "ACC_INVITATION_INVALID");
    assertThat(membershipCount(wang.userId(), "ACTIVE")).as("wang 没有成员关系").isZero();
  }

  // ---------------------------------------------------------------- INV-I33、I34：限流

  @Test
  @DisplayName("查看和接受共用一个限流器：第 11 次是 429 带 Retry-After，窗口过了不再 429（INV-I33）")
  void checkAndAcceptShareOneRateLimitWindow() throws Exception {
    // INV-I33（决策 13；安全设计第 11 章；补充说明第 33 条）
    TestAccounts.TestAccount li = testAccounts.create("inrl" + suffix());

    List<HttpResponse<String>> firstTen = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      firstTen.add(acceptCode(li, UNUSED_CODE));
    }
    for (int i = 0; i < 4; i++) {
      firstTen.add(checkCode(li, UNUSED_CODE));
    }
    for (int i = 0; i < firstTen.size(); i++) {
      http.assertError(firstTen.get(i), 422, "ACC_INVITATION_INVALID");
    }
    HttpResponse<String> eleventh = checkCode(li, UNUSED_CODE);
    assertThat(eleventh.statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(new ErrorResponseAssert(eleventh, objectMapper).code()).isEqualTo("RATE_LIMITED");
    assertThat(eleventh.headers().firstValue("Retry-After"))
        .as("带 Retry-After")
        .hasValueSatisfying(value -> assertThat(Long.parseLong(value)).isGreaterThanOrEqualTo(1));

    TestClock.advance(RATE_LIMIT_WINDOW.plusSeconds(1));
    HttpResponse<String> restarted = acceptCode(li, UNUSED_CODE);

    http.assertError(restarted, 422, "ACC_INVITATION_INVALID");
  }

  @Test
  @DisplayName("校验也限流：同一个地址连续 11 次 check，第 11 次是 429（INV-I34）")
  void checkIsRateLimitedToo() throws Exception {
    // INV-I34（设计 2.6 节；决策 13）
    TestAccounts.TestAccount li = testAccounts.create("inrm" + suffix());

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (int i = 0; i < 11; i++) {
      responses.add(checkCode(li, UNUSED_CODE));
    }

    for (int i = 0; i < 10; i++) {
      http.assertError(responses.get(i), 422, "ACC_INVITATION_INVALID");
    }
    assertThat(responses.get(10).statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(new ErrorResponseAssert(responses.get(10), objectMapper).code())
        .isEqualTo("RATE_LIMITED");
  }

  // ---------------------------------------------------------------- INV-I35、I36：审计和转让后失效

  @Test
  @DisplayName("生成和接受各写一条审计：动作、人、对象都对（INV-I35）")
  void issueAndAcceptAreAudited() throws Exception {
    // INV-I35（安全与隐私规范第 7 章；验收 59）
    TestAccounts.TestAccount zhang = testAccounts.create("ingz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.addMemberProfile(f1, null, "小张");

    HttpResponse<String> issued =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());
    assertThat(issued.statusCode()).as("前置：邀请已生成").isEqualTo(201);
    String code = (String) readMap(issued).get("code");
    TestAccounts.TestAccount li = testAccounts.create("ingl" + suffix());
    HttpResponse<String> accepted =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "李四"))));
    assertThat(accepted.statusCode()).as("前置：li 已加入").isEqualTo(200);

    Map<String, Object> issueAudit =
        jdbcTemplate.queryForMap(
            "SELECT target, result FROM audit_logs WHERE user_id = ?::uuid AND action = 'FAMILY_INVITATION_CREATED'",
            zhang.userId().toString());
    assertThat(issueAudit.get("target")).isEqualTo(f1.toString());
    assertThat(issueAudit.get("result")).isEqualTo("SUCCESS");
    Map<String, Object> joinAudit =
        jdbcTemplate.queryForMap(
            "SELECT target, result FROM audit_logs WHERE user_id = ?::uuid AND action = 'FAMILY_MEMBER_JOINED'",
            li.userId().toString());
    assertThat(joinAudit.get("target")).isEqualTo(f1.toString());
    assertThat(joinAudit.get("result")).isEqualTo("SUCCESS");
  }

  @Test
  @DisplayName("转让之后原来的邀请失效：码甲 INVALID，新管理员生成的码乙有效（INV-I36）")
  void adminTransferInvalidatesExistingInvitation() throws Exception {
    // INV-I36（设计 1.2 节；补充说明第 12 条；验收 12）
    TestAccounts.TestAccount zhang = testAccounts.create("invaz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("inval" + suffix());
    UUID liMembershipId = testFamilies.addMember(f1, li.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String codeA = activeInvitationCode(f1);

    HttpResponse<String> transferred =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", liMembershipId));
    assertThat(transferred.statusCode()).as("前置：转让成功").isEqualTo(200);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, codeA))
        .as("转让后码甲失效（生成它的人不再是管理员）")
        .isEqualTo("INVALID");

    HttpResponse<String> issued =
        http.postNoBody("/api/v1/families/current/invitations", li.token(), Map.of());
    assertThat(issued.statusCode()).as("li 现在是管理员，能生成").isEqualTo(201);
    String codeB = (String) readMap(issued).get("code");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, codeB))
        .as("码乙有效（生成它的人 li 仍是管理员）")
        .isEqualTo("ACTIVE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE code = ?", String.class, codeA))
        .isEqualTo("INVALID");
  }

  // ---------------------------------------------------------------- FAM-I14 的第四段、PER-I15
  // 的第三段、PROF-I22

  @Test
  @DisplayName("别的家庭的管理员查看有效邀请：只有自家的码，没有 F1 的任何数据（PER-I15 的第三段）")
  void otherFamilysAdminSeesOnlyOwnInvitation() throws Exception {
    // PER-I15（设计 2.7 节；验收 26）
    TestAccounts.TestAccount zhang = testAccounts.create("ipez" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.issueInvitation(f1, zhang.userId());
    String codeF1 = activeInvitationCode(f1);
    TestAccounts.TestAccount zhao = testAccounts.create("ipeq" + suffix());
    UUID f2 = testFamilies.createFamily(zhao.userId(), "李家");
    testFamilies.createFamilyLedger(f2, "李家", zhao.userId());
    TestAccounts.TestAccount qian = testAccounts.create("ipeq2" + suffix());
    testFamilies.addMember(f2, qian.userId());
    testFamilies.addMemberProfile(f2, membershipIdOf(qian.userId(), f2), "钱五");
    testFamilies.issueInvitation(f2, zhao.userId());
    String codeF2 = activeInvitationCode(f2);

    HttpResponse<String> response =
        http.get("/api/v1/families/current/invitations/active", zhao.token());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("code")).isEqualTo(codeF2);
    assertThat(response.body()).as("没有 F1 的任何数据").doesNotContain(codeF1).doesNotContain("张家");
  }

  @Test
  @DisplayName("退出后重新加入并绑定原来的档案：李四的 member 是 li，有效的成员关系只有新的那一条（PROF-I22）")
  void rejoiningMemberRebindsOriginalProfile() throws Exception {
    // PROF-I22（BR-05；验收 33）
    TestAccounts.TestAccount zhang = testAccounts.create("iprz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("iprl" + suffix());
    UUID firstMembershipId = testFamilies.addMember(f1, li.userId());
    UUID profileId = testFamilies.addMemberProfile(f1, firstMembershipId, "李四");
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 已退出").isEqualTo(204);

    HttpResponse<String> issued =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());
    assertThat(issued.statusCode()).as("前置：重新生成邀请").isEqualTo(201);
    String code = (String) readMap(issued).get("code");
    HttpResponse<String> accepted =
        postAs(
            "/api/v1/invitations/accept",
            li.token(),
            IntegrationHttp.json(Map.of("code", code, "profileId", profileId.toString())));
    assertThat(accepted.statusCode()).as("响应正文：%s", accepted.body()).isEqualTo(200);

    // 步骤格“接受之后取列表”：经接口取档案列表，李四那项的 member 是 li
    HttpResponse<String> profiles =
        http.get("/api/v1/families/current/member-profiles", zhang.token());
    assertThat(profiles.statusCode()).as("响应正文：%s", profiles.body()).isEqualTo(200);
    Map<String, Object> profileBody = readMap(profiles);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) profileBody.get("items");
    assertThat(items).hasSize(1);
    assertThat(items.get(0).get("id")).isEqualTo(profileId.toString());
    assertThat(items.get(0).get("name")).isEqualTo("李四");
    @SuppressWarnings("unchecked")
    Map<String, Object> member = (Map<String, Object>) items.get(0).get("member");
    assertThat(member).as("李四绑定的成员").isNotNull();
    assertThat(member.get("userId")).isEqualTo(li.userId().toString());

    Map<String, Object> profile =
        jdbcTemplate.queryForMap(
            "SELECT membership_id FROM member_profiles WHERE id = ?::uuid", profileId.toString());
    assertThat(String.valueOf(profile.get("membership_id")))
        .as("李四 绑定到 li 的新成员关系")
        .isEqualTo(activeMembershipIdOf(li.userId(), f1).toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND family_id = ?::uuid AND status = 'ACTIVE'",
                Integer.class,
                li.userId().toString(),
                f1.toString()))
        .as("li 状态正常的成员关系只有新的那一条")
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND family_id = ?::uuid AND status = 'LEFT'",
                Integer.class,
                li.userId().toString(),
                f1.toString()))
        .as("上一次的记录保留")
        .isEqualTo(1);
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 用本条用例自己的客户端地址发一个带会话 Cookie 的 JSON POST（check、accept 走限流，地址不能和别的用例串）。 */
  private HttpResponse<String> postAs(String path, String token, String body) throws Exception {
    HttpRequest.Builder builder = TestClients.withIp(http.builder(path), address);
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    builder.header(HttpHeaders.CONTENT_TYPE, "application/json");
    builder.POST(HttpRequest.BodyPublishers.ofString(body));
    return http.send(builder.build());
  }

  /** 用本条用例的地址校验一个码。 */
  private HttpResponse<String> checkCode(TestAccounts.TestAccount account, String code)
      throws Exception {
    return postAs(
        "/api/v1/invitations/check", account.token(), IntegrationHttp.json(Map.of("code", code)));
  }

  /** 用本条用例的地址、新建档案接受一个码。 */
  private HttpResponse<String> acceptCode(TestAccounts.TestAccount account, String code)
      throws Exception {
    return postAs(
        "/api/v1/invitations/accept",
        account.token(),
        IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", "小张" + suffix()))));
  }

  /** 管理员生成一次邀请，返回响应里的码。 */
  private String issueAndGetCode(TestAccounts.TestAccount admin) throws Exception {
    HttpResponse<String> response =
        http.postNoBody("/api/v1/families/current/invitations", admin.token(), Map.of());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    return (String) readMap(response).get("code");
  }

  /** 给家庭加成员凑数：加满传入的人数（含管理员）。 */
  private void fillFamilyWithMembers(UUID familyId, int additionalMembers) {
    for (int i = 0; i < additionalMembers; i++) {
      TestAccounts.TestAccount member = testAccounts.create("inmf" + i + suffix());
      testFamilies.addMember(familyId, member.userId());
    }
  }

  /** 直接插一条有效的邀请（满员的家庭用聚合生成会被人数拦下，前置状态用 SQL 造，照 FAM-I09 用 UPDATE 的先例）。码要合格、全局唯一，插之前查重。 */
  private void insertActiveInvitation(UUID familyId, UUID createdBy) {
    String code;
    do {
      StringBuilder builder = new StringBuilder(8);
      for (int i = 0; i < 8; i++) {
        builder.append(InvitationCodeGenerator.CODE_CHARACTERS.charAt(CODE_RANDOM.nextInt(32)));
      }
      code = builder.toString();
    } while (invitationCodeExists(code));
    jdbcTemplate.update(
        "INSERT INTO invitations (id, family_id, code, status, created_by, expires_at, created_at, updated_at)"
            + " VALUES (?::uuid, ?::uuid, ?, 'ACTIVE', ?::uuid, ?, ?, ?)",
        UUID.randomUUID().toString(),
        familyId.toString(),
        code,
        createdBy.toString(),
        java.time.OffsetDateTime.ofInstant(T0.plus(VALIDITY), java.time.ZoneOffset.UTC),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC));
  }

  /** 库里有没有这个码（全局唯一，ux_invitations_code）。 */
  private boolean invitationCodeExists(String code) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM invitations WHERE code = ?", Integer.class, code);
    return count != null && count > 0;
  }

  /** 一个家庭的全部邀请数。 */
  private int invitationCountOf(UUID familyId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM invitations WHERE family_id = ?::uuid",
            Integer.class,
            familyId.toString());
    return count == null ? 0 : count;
  }

  /** 一个家庭状态有效的邀请码。 */
  private String activeInvitationCode(UUID familyId) {
    return jdbcTemplate.queryForObject(
        "SELECT code FROM invitations WHERE family_id = ?::uuid AND status = 'ACTIVE'",
        String.class,
        familyId.toString());
  }

  /** 一个家庭状态有效的邀请数。 */
  private int activeInvitationCount(UUID familyId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM invitations WHERE family_id = ?::uuid AND status = 'ACTIVE'",
            Integer.class,
            familyId.toString());
    return count == null ? 0 : count;
  }

  /** 全库里某个状态的最新一条邀请的码（造“已使用”的前置用）。 */
  private String latestInvitationCodeByStatus(String status) {
    return jdbcTemplate.queryForObject(
        "SELECT code FROM invitations WHERE status = ? ORDER BY created_at DESC, id LIMIT 1",
        String.class,
        status);
  }

  /** 一个用户全部成员关系里某个状态的行数。 */
  private int membershipCount(UUID userId, String status) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid AND status = ?",
            Integer.class,
            userId.toString(),
            status);
    return count == null ? 0 : count;
  }

  /** 一个用户在一个家庭里的成员关系（键值对）。 */
  private Map<String, Object> membershipOf(UUID userId, UUID familyId) {
    return jdbcTemplate.queryForMap(
        "SELECT role, status, join_method FROM family_memberships"
            + " WHERE user_id = ?::uuid AND family_id = ?::uuid AND status = 'ACTIVE'",
        userId.toString(),
        familyId.toString());
  }

  /** 一个用户的成员关系标识（不筛状态，照 FamilyTransferAndDissolveEndpointsIntegrationTest 的写法）。 */
  private UUID membershipIdOf(UUID userId, UUID familyId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM family_memberships WHERE user_id = ?::uuid AND family_id = ?::uuid"
                + " ORDER BY joined_at LIMIT 1",
            String.class,
            userId.toString(),
            familyId.toString()));
  }

  /** 一个用户在一个家庭里状态正常的成员关系的标识（再次加入的人有两条，新的是这条）。 */
  private UUID activeMembershipIdOf(UUID userId, UUID familyId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM family_memberships WHERE user_id = ?::uuid AND family_id = ?::uuid"
                + " AND status = 'ACTIVE'",
            String.class,
            userId.toString(),
            familyId.toString()));
  }

  /** 一个家庭的档案数。 */
  private int profileCount(UUID familyId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM member_profiles WHERE family_id = ?::uuid",
            Integer.class,
            familyId.toString());
    return count == null ? 0 : count;
  }

  /** 造一个已归档、没有绑定的档案（夹具没有归档的方法，经仓储读出来归档存回，照 Task 7 的做法）。 */
  private UUID archivedProfile(UUID familyId, String name) {
    UUID profileId = testFamilies.addMemberProfile(familyId, null, name);
    MemberProfile profile = memberProfiles.findById(profileId).orElseThrow();
    profile.archive(Instant.now(clock));
    memberProfiles.save(profile);
    return profileId;
  }

  /** 响应的正文解析成键值对。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }
}
