package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
 * 家庭的六个接口（创建、当前、修改、成员列表、移除成员、退出）在整条主过滤链上的行为： 401、必须先改密码、跨站、403 和 404 由过滤器和权限判定给出（设计 2.6、2.7 节），
 * 业务规则对着真实的库核对。用例是 FAM-I01 到 FAM-I32 和 PER-I15、PER-I16 的第一段， 见 test-cases/家庭.md 第 3.1 到 3.6 节和
 * test-cases/账本与权限.md 第 2.4 节。
 *
 * <p>登录状态和跨站的汇总表（FAM-I03 的其余段落、FAM-I14 的其余接口）由后面任务往那两张清单里各补自己的行。 参数校验的表驱动（FAM-I07、I08、I19）在 {@code
 * FamilyControllerValidationTest}（独立环境的切片）， 这里只验边缘拦不到的行。 用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class FamilyEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-27 18 点，账本时区的今天是 2026-12-28（GR-26）。 */
  private static final Instant DECEMBER_27_EVENING = Instant.parse("2026-12-27T18:00:00Z");

  /** 记一笔用的交易日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

  /** 一个账本的预置分类数（建账本时复制好的，BR-09）。 */
  private static final int PRESET_CATEGORY_COUNT = 53;

  /** 清单里“随便给一个”的成员关系标识（FAM-I14：路径里的标识随便给一个，写的带合法的正文）。 */
  private static final String ANY_MEMBERSHIP_ID = "00000000-0000-0000-0000-000000000000";

  /** 清单里“随便给一个”的成员档案标识（FAM-I14 的第三段）。 */
  private static final String ANY_PROFILE_ID = "00000000-0000-0000-0000-000000000000";

  /** 清单里成员档案的路径（FAM-I14 的第三段，常量拼接让每一行清单放得下）。 */
  private static final String ANY_PROFILE_PATH =
      "/api/v1/families/current/member-profiles/" + ANY_PROFILE_ID;

  /** 转让管理员接口的合法正文（FAM-I14、FAM-I03 的清单行用）。 */
  private static final String ANY_ADMIN_BODY = "{\"membershipId\":\"" + ANY_MEMBERSHIP_ID + "\"}";

  /**
   * FAM-I14 的第一段：没有家庭的用户请求 {@code /families/current/**} 的接口都是 404。
   * 转让、解散的两个（用例的第二段）、成员档案的六个（用例的第三段）和邀请的两个（用例的第四段，Task 8 加）都在清单里。
   */
  private static final List<String[]> CURRENT_ENDPOINTS_WITHOUT_FAMILY =
      List.of(
          new String[] {"GET", "/api/v1/families/current", null},
          new String[] {"PUT", "/api/v1/families/current", "{\"name\":\"新张家\"}"},
          new String[] {"GET", "/api/v1/families/current/memberships", null},
          new String[] {"DELETE", "/api/v1/families/current/memberships/{membershipId}", null},
          new String[] {"DELETE", "/api/v1/families/current/memberships/me", null},
          new String[] {"PUT", "/api/v1/families/current/admin", ANY_ADMIN_BODY},
          new String[] {"POST", "/api/v1/families/current/dissolve", "{\"name\":\"张家\"}"},
          new String[] {"GET", "/api/v1/families/current/member-profiles", null},
          new String[] {"POST", "/api/v1/families/current/member-profiles", "{\"name\":\"小张\"}"},
          new String[] {"PUT", ANY_PROFILE_PATH, "{\"name\":\"小张\"}"},
          new String[] {"POST", ANY_PROFILE_PATH + "/archive", null},
          new String[] {"POST", ANY_PROFILE_PATH + "/unarchive", null},
          new String[] {"DELETE", ANY_PROFILE_PATH, null},
          new String[] {"POST", "/api/v1/families/current/invitations", null},
          new String[] {"GET", "/api/v1/families/current/invitations/active", null});

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUp() {
    TestClock.set(DECEMBER_27_EVENING);
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  // ---------------------------------------------------------------- FAM-I01、I02：登录和必须先改密码

  @Test
  @DisplayName("没有登录时创建家庭是 401（FAM-I01）")
  void createWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response = http.postJson("/api/v1/families", null, Map.of("name", "张家"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，创建家庭是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksCreate() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("famr" + suffix(), true);

    HttpResponse<String> response =
        http.postJson("/api/v1/families", account.token(), Map.of("name", "张家"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  // ---------------------------------------------------------------- FAM-I03：跨站（本任务的四个写接口）

  @Test
  @DisplayName("带外站 Origin、没有 Sec-Fetch-Site 的写请求都是 403，数据没有变化（FAM-I03）")
  void crossSiteWritesAreRejected() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fams" + suffix());
    // 转让、解散的两个（用例的第二段）、成员档案的五个写接口（用例的第三段）和邀请的三个写接口（用例的第四段，Task 8 加）都在清单里
    String membershipPath = "/api/v1/families/current/memberships/" + UUID.randomUUID();
    String profilePath = "/api/v1/families/current/member-profiles/" + UUID.randomUUID();
    String adminBody = "{\"membershipId\":\"" + UUID.randomUUID() + "\"}";
    List<String[]> writeRequests =
        List.of(
            new String[] {"POST", "/api/v1/families", "{\"name\":\"张家\"}"},
            new String[] {"PUT", "/api/v1/families/current", "{\"name\":\"新张家\"}"},
            new String[] {"DELETE", membershipPath, null},
            new String[] {"DELETE", "/api/v1/families/current/memberships/me", null},
            new String[] {"PUT", "/api/v1/families/current/admin", adminBody},
            new String[] {"POST", "/api/v1/families/current/dissolve", "{\"name\":\"张家\"}"},
            new String[] {"POST", "/api/v1/families/current/member-profiles", "{\"name\":\"小张\"}"},
            new String[] {"PUT", profilePath, "{\"name\":\"小张\"}"},
            new String[] {"POST", profilePath + "/archive", null},
            new String[] {"POST", profilePath + "/unarchive", null},
            new String[] {"DELETE", profilePath, null},
            new String[] {"POST", "/api/v1/families/current/invitations", null},
            new String[] {"POST", "/api/v1/invitations/check", "{\"code\":\"AAAAAAAA\"}"},
            new String[] {
              "POST",
              "/api/v1/invitations/accept",
              "{\"code\":\"AAAAAAAA\",\"newProfile\":{\"name\":\"小张\"}}",
            });

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (String[] request : writeRequests) {
      responses.add(sendWithOrigin(request[0], request[1], zhang.token(), request[2]));
    }

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 403, "FORBIDDEN");
      // 过滤器自己写的响应：正文里没有任何数据，只有错误的四个键
      assertThat(http.bodyKeys(response))
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    assertThat(countOf("families", "created_by", zhang.userId())).as("没有家庭被创建").isZero();
  }

  // ---------------------------------------------------------------- FAM-I04 到 I06、I12：创建的正常路径

  @Test
  @DisplayName("创建家庭：201 和全部字段；账本列表是个人在前家庭在后，当前是家庭账本（FAM-I04）")
  void createReturnsResponseAndSwitchesLedgerList() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famc" + suffix());
    // 拨过一点时间：列表按创建时间、标识排（接口设计 3.6 第 6 条），时钟不动的话两本账本的创建时间相同，
    // 次序就要落到标识的随机位上，断言会闪失败
    TestClock.advance(Duration.ofMillis(10));

    HttpResponse<String> response =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", " 张家 "));

    assertThat(response.statusCode()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    UUID familyId = UUID.fromString((String) body.get("id"));
    assertThat(body.get("name")).isEqualTo("张家");
    assertThat(body.get("avatar")).isEqualTo("default");
    assertThat(body.get("status")).isEqualTo("ACTIVE");
    assertThat(body.get("myRole")).isEqualTo("ADMIN");
    assertThat((String) body.get("myMembershipId")).isNotBlank();
    UUID ledgerId = UUID.fromString((String) body.get("ledgerId"));
    assertThat(body.get("memberCount")).isEqualTo(1);
    assertThat(body.get("profileCount")).isEqualTo(1);
    assertThat(body.get("createdAt")).isNotNull();
    assertThat(body.get("updatedAt")).isNotNull();

    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", zhang.token());
    assertThat(ledgers.statusCode()).isEqualTo(200);
    Map<String, Object> ledgerList = readMap(ledgers);
    assertThat(ledgerList.get("currentLedgerId"))
        .as("currentLedgerId，响应正文：%s", ledgers.body())
        .isEqualTo(ledgerId.toString());
    assertThat(ledgerList.get("fellBackToPersonal")).isEqualTo(false);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) ledgerList.get("items");
    assertThat(items).hasSize(2);
    assertThat(items.get(0).get("id"))
        .as("items 的次序，响应正文：%s", ledgers.body())
        .isEqualTo(zhang.ledgerId().toString());
    assertThat(items.get(0).get("type")).isEqualTo("PERSONAL");
    assertThat(items.get(0).get("familyId")).isNull();
    assertThat(items.get(1).get("id")).isEqualTo(ledgerId.toString());
    assertThat(items.get(1).get("type")).isEqualTo("FAMILY");
    assertThat(items.get(1).get("familyId")).isEqualTo(familyId.toString());
  }

  @Test
  @DisplayName("创建后查库：家庭、成员关系（管理员、正常、创建家庭）、档案（昵称、本人、绑定）和账本各一行，预置分类 53 行（FAM-I05）")
  void createWritesAllRows() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famw" + suffix());

    HttpResponse<String> response =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    UUID familyId = UUID.fromString((String) body.get("id"));
    UUID membershipId = UUID.fromString((String) body.get("myMembershipId"));
    UUID ledgerId = UUID.fromString((String) body.get("ledgerId"));

    assertThat(countOf("families", "id", familyId)).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                membershipId.toString()))
        .isEqualTo("ADMIN");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM family_memberships WHERE id = ?::uuid",
                String.class,
                membershipId.toString()))
        .isEqualTo("ACTIVE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT join_method FROM family_memberships WHERE id = ?::uuid",
                String.class,
                membershipId.toString()))
        .isEqualTo("CREATED");
    Map<String, Object> profile =
        jdbcTemplate.queryForMap(
            "SELECT name, relationship, membership_id FROM member_profiles WHERE family_id = ?::uuid",
            familyId.toString());
    assertThat(profile.get("name")).isEqualTo(defaultNicknameOf(zhang.userId()));
    assertThat(profile.get("relationship")).isEqualTo("SELF");
    assertThat(profile.get("membership_id")).isEqualTo(membershipId);
    Map<String, Object> ledger =
        jdbcTemplate.queryForMap(
            "SELECT type, name, base_currency FROM ledgers WHERE id = ?::uuid",
            ledgerId.toString());
    assertThat(ledger.get("type")).isEqualTo("FAMILY");
    assertThat(ledger.get("name")).isEqualTo("张家");
    assertThat(ledger.get("base_currency")).isEqualTo("CNY");

    HttpResponse<String> categories =
        http.get("/api/v1/ledgers/" + ledgerId + "/categories", zhang.token());
    assertThat(categories.statusCode()).isEqualTo(200);
    Map<String, Object> categoryList = readMap(categories);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> categoryItems = (List<Map<String, Object>>) categoryList.get("items");
    assertThat(categoryItems).hasSize(PRESET_CATEGORY_COUNT);
  }

  @Test
  @DisplayName("家庭账本是空的，个人账本的数据原样都在（FAM-I06）")
  void familyLedgerStartsEmptyAndPersonalDataStays() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fame" + suffix());
    Account cash =
        testAccounts.createAccount(
            zhang.ledgerId(), zhang.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    UUID dining = presetCategoryId(zhang.ledgerId(), "餐饮");
    testAccounts.recordExpense(
        zhang.ledgerId(), zhang.userId(), cash.getId(), dining, "12.50", DEC_20);
    testAccounts.recordExpense(
        zhang.ledgerId(), zhang.userId(), cash.getId(), dining, "8.00", DEC_20);
    HttpResponse<String> created =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
    UUID familyLedgerId = UUID.fromString((String) readMap(created).get("ledgerId"));

    HttpResponse<String> familyAccounts =
        http.get("/api/v1/ledgers/" + familyLedgerId + "/accounts", zhang.token());
    HttpResponse<String> familyTransactions =
        http.get("/api/v1/ledgers/" + familyLedgerId + "/transactions", zhang.token());
    HttpResponse<String> personalTransactions =
        http.get("/api/v1/ledgers/" + zhang.ledgerId() + "/transactions", zhang.token());

    Map<String, Object> familyAccountList = readMap(familyAccounts);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> familyAccountItems =
        (List<Map<String, Object>>) familyAccountList.get("items");
    assertThat(familyAccountItems).isEmpty();
    assertThat(readMap(familyTransactions).get("total")).isEqualTo(0);
    assertThat(readMap(personalTransactions).get("total")).isEqualTo(2);
  }

  // ---------------------------------------------------------------- FAM-I07 到 I10、I12：创建的错误和边界

  @Test
  @DisplayName("名称只有 1 个字：422 VALIDATION_FAILED，明细 name、SIZE（FAM-I07 的边界行，边缘拦不到）")
  void createWithSingleCharacterNameIsRejectedByAggregate() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famv" + suffix());

    HttpResponse<String> response =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张"));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("name");
    assertThat(body.details().get(0).code()).isEqualTo("SIZE");
    assertThat(countOf("families", "created_by", zhang.userId())).isZero();
  }

  @Test
  @DisplayName("头像：不带是 default，带 home 是 home，65 个字符是 422 明细 avatar、SIZE（FAM-I08）")
  void avatarDefaultsAndLengthLimit() throws Exception {
    TestAccounts.TestAccount withoutAvatarUser = testAccounts.create("fama" + suffix());
    TestAccounts.TestAccount withAvatarUser = testAccounts.create("fama2" + suffix());
    TestAccounts.TestAccount tooLongUser = testAccounts.create("fama3" + suffix());

    HttpResponse<String> withoutAvatar =
        http.postJson("/api/v1/families", withoutAvatarUser.token(), Map.of("name", "张家"));
    assertThat(withoutAvatar.statusCode()).isEqualTo(201);
    assertThat(readMap(withoutAvatar).get("avatar")).isEqualTo("default");

    HttpResponse<String> withAvatar =
        http.postJson(
            "/api/v1/families", withAvatarUser.token(), Map.of("name", "李家", "avatar", "home"));
    assertThat(withAvatar.statusCode()).isEqualTo(201);
    assertThat(readMap(withAvatar).get("avatar")).isEqualTo("home");

    HttpResponse<String> tooLong =
        http.postJson(
            "/api/v1/families",
            tooLongUser.token(),
            Map.of("name", "王家", "avatar", "a".repeat(65)));
    ErrorResponse body = http.assertError(tooLong, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("avatar");
    assertThat(body.details().get(0).code()).isEqualTo("SIZE");
    assertThat(countOf("families", "created_by", tooLongUser.userId())).isZero();
  }

  @Test
  @DisplayName("已在家庭的创建是 422 ACC_ALREADY_IN_FAMILY；离开和解散过的人都能再创建（FAM-I09）")
  void onlyActiveMembershipBlocksCreate() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famb" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");
    // li 从 F2 退出（走本任务的退出接口造前置）
    TestAccounts.TestAccount li = testAccounts.create("faml" + suffix());
    TestAccounts.TestAccount zhao = testAccounts.create("famz" + suffix());
    testFamilies.createFamily(zhao.userId(), "李家");
    testFamilies.addMember(familyIdOf(zhao.userId()), li.userId());
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 退出成功").isEqualTo(204);
    // wang 所在的家庭已解散（解散的接口在 Task 6，用库里的状态造前置：家庭 DISSOLVED、成员关系 REMOVED）
    TestAccounts.TestAccount wang = testAccounts.create("famw2" + suffix());
    testFamilies.createFamily(wang.userId(), "王家");
    UUID dissolvedFamilyId = familyIdOf(wang.userId());
    jdbcTemplate.update(
        "UPDATE families SET status = 'DISSOLVED' WHERE id = ?::uuid",
        dissolvedFamilyId.toString());
    jdbcTemplate.update(
        "UPDATE family_memberships SET status = 'REMOVED', left_at = ?, left_reason = 'DISSOLVED'"
            + " WHERE family_id = ?::uuid",
        OffsetDateTime.ofInstant(DECEMBER_27_EVENING, ZoneOffset.UTC),
        dissolvedFamilyId.toString());

    HttpResponse<String> forZhang =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "再建一个"));
    HttpResponse<String> forLi =
        http.postJson("/api/v1/families", li.token(), Map.of("name", "新建的"));
    HttpResponse<String> forWang =
        http.postJson("/api/v1/families", wang.token(), Map.of("name", "又建一个"));

    http.assertError(forZhang, 422, "ACC_ALREADY_IN_FAMILY");
    assertThat(forLi.statusCode()).isEqualTo(201);
    assertThat(forWang.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("两个用户创建同名的家庭：都是 201，家庭名称不要求唯一（FAM-I10）")
  void sameFamilyNameIsAllowed() throws Exception {
    TestAccounts.TestAccount first = testAccounts.create("famn" + suffix());
    TestAccounts.TestAccount second = testAccounts.create("famn" + suffix());

    HttpResponse<String> firstResponse =
        http.postJson("/api/v1/families", first.token(), Map.of("name", "同名人"));
    HttpResponse<String> secondResponse =
        http.postJson("/api/v1/families", second.token(), Map.of("name", "同名人"));

    assertThat(firstResponse.statusCode()).isEqualTo(201);
    assertThat(secondResponse.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("注册时没填昵称的用户创建家庭：档案姓名是默认的昵称（FAM-I12）")
  void profileNameDefaultsToNickname() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famd" + suffix());

    HttpResponse<String> response =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
    UUID familyId = UUID.fromString((String) readMap(response).get("id"));

    Map<String, Object> profile =
        jdbcTemplate.queryForMap(
            "SELECT name FROM member_profiles WHERE family_id = ?::uuid", familyId.toString());
    assertThat(profile.get("name")).isEqualTo(defaultNicknameOf(zhang.userId()));
  }

  // ---------------------------------------------------------------- FAM-I13 到 I16：当前家庭

  @Test
  @DisplayName("没有登录时查当前家庭是 401（FAM-I13）")
  void currentWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response = http.get("/api/v1/families/current", null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有家庭的用户请求 /families/current 下的现有接口：都是 404，正文里没有家庭的数据（FAM-I14）")
  void currentEndpointsWithoutFamilyAreNotFound() throws Exception {
    TestAccounts.TestAccount wang = testAccounts.create("famp" + suffix());

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (String[] request : CURRENT_ENDPOINTS_WITHOUT_FAMILY) {
      // 路径里的成员关系标识随便给一个（用例：写的带合法的正文，路径里的标识随便给一个）
      String path = request[1].replace("{membershipId}", UUID.randomUUID().toString());
      responses.add(send(request[0], path, wang.token(), request[2]));
    }

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 404, "NOT_FOUND");
      assertThat(http.bodyKeys(response))
          .as("正文里没有任何家庭的数据")
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    // 没有任何数据被改动：wang 还是没有任何成员关系
    assertThat(countOf("family_memberships", "user_id", wang.userId())).isZero();
  }

  @Test
  @DisplayName("管理员和成员各查当前家庭：myRole、memberCount、profileCount、ledgerId、myMembershipId（FAM-I15）")
  void currentShowsRolesAndCounts() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famg" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famgl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> forZhang = http.get("/api/v1/families/current", zhang.token());
    HttpResponse<String> forLi = http.get("/api/v1/families/current", li.token());

    Map<String, Object> zhangBody = readMap(forZhang);
    assertThat(zhangBody.get("myRole")).isEqualTo("ADMIN");
    assertThat(zhangBody.get("myMembershipId"))
        .isEqualTo(membershipIdOf(zhang.userId(), familyId).toString());
    assertThat(zhangBody.get("memberCount")).isEqualTo(2);
    assertThat(zhangBody.get("profileCount")).isEqualTo(2);
    assertThat(zhangBody.get("ledgerId")).isEqualTo(familyLedgerId.toString());
    Map<String, Object> liBody = readMap(forLi);
    assertThat(liBody.get("myRole")).isEqualTo("MEMBER");
    assertThat(liBody.get("myMembershipId")).isEqualTo(liMembershipId.toString());
    assertThat(liBody.get("memberCount")).isEqualTo(2);
    assertThat(liBody.get("profileCount")).isEqualTo(2);
    assertThat(liBody.get("ledgerId")).isEqualTo(familyLedgerId.toString());
  }

  @Test
  @DisplayName("被移除的成员再查当前家庭是 404（FAM-I16）")
  void removedMemberGetsNotFoundOnCurrent() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famrm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famrml" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> removed =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId, zhang.token(), Map.of());
    assertThat(removed.statusCode()).as("前置：移除成功").isEqualTo(204);
    HttpResponse<String> response = http.get("/api/v1/families/current", li.token());

    http.assertError(response, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("家庭没有账本时读当前家庭是预料之外的错误（设计 1.2 节）")
  void currentWithoutFamilyLedgerIsAnUnexpectedError() throws Exception {
    // 创建家庭时一定建了家庭账本，夹具的家庭可以不建（造数和断言都要能拿到这条分支）：
    // 取不到账本按“数据出了问题”处理，兜底处理器给 500，响应里没有任何家庭的数据
    TestAccounts.TestAccount zhang = testAccounts.create("famnl" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response = http.get("/api/v1/families/current", zhang.token());

    http.assertError(response, 500, "INTERNAL_ERROR");
    assertThat(http.bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  // ---------------------------------------------------------------- FAM-I17 到 I19：修改家庭

  @Test
  @DisplayName("管理员修改名称和头像：200，变了；家庭账本的名称随家庭改名（FAM-I17 随 F-005 的需求第 7 条改为联动）")
  void updateAlsoRenamesFamilyLedger() throws Exception {
    // FAM-I17（F-005 决策 16）：家庭账本的名称始终等于家庭的名称——家庭改名之后 GET /ledgers/{P} 的 name 是新名称
    // （旧断言“家庭账本的名称不变”随改名联动翻转，见 features/F-005-multi-currency/test-cases/README.md 第 3 章）
    TestAccounts.TestAccount zhang = testAccounts.create("famu" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current", zhang.token(), Map.of("name", "新张家", "avatar", "home"));

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("name")).isEqualTo("新张家");
    assertThat(body.get("avatar")).isEqualTo("home");
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", zhang.token());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) readMap(ledgers).get("items");
    assertThat(items)
        .filteredOn(item -> "FAMILY".equals(item.get("type")))
        .extracting(item -> item.get("name"))
        .containsExactly("新张家");
  }

  @Test
  @DisplayName("成员修改家庭是 403，名称没变（FAM-I18）")
  void memberCannotUpdateFamily() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famml" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current", li.token(), Map.of("name", "成员改的", "avatar", "home"));

    http.assertError(response, 403, "FORBIDDEN");
    HttpResponse<String> current = http.get("/api/v1/families/current", zhang.token());
    assertThat(readMap(current).get("name")).isEqualTo("张家");
  }

  @Test
  @DisplayName("修改时没有 name 是 422 明细 name、NOT_BLANK；名称 1 个字是明细 name、SIZE（FAM-I19 的边缘行）")
  void updateValidatesNameAtTheAggregateEdge() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famuv" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> withoutName =
        http.putJson("/api/v1/families/current", zhang.token(), Map.of("avatar", "home"));
    HttpResponse<String> singleCharacter =
        http.putJson("/api/v1/families/current", zhang.token(), Map.of("name", "张"));

    ErrorResponse withoutNameBody = http.assertError(withoutName, 422, "VALIDATION_FAILED");
    assertThat(withoutNameBody.details()).hasSize(1);
    assertThat(withoutNameBody.details().get(0).field()).isEqualTo("name");
    assertThat(withoutNameBody.details().get(0).code()).isEqualTo("NOT_BLANK");
    ErrorResponse singleCharacterBody = http.assertError(singleCharacter, 422, "VALIDATION_FAILED");
    assertThat(singleCharacterBody.details()).hasSize(1);
    assertThat(singleCharacterBody.details().get(0).field()).isEqualTo("name");
    assertThat(singleCharacterBody.details().get(0).code()).isEqualTo("SIZE");
    HttpResponse<String> current = http.get("/api/v1/families/current", zhang.token());
    assertThat(readMap(current).get("name")).as("名称没变").isEqualTo("张家");
  }

  // ---------------------------------------------------------------- FAM-I20、I21：成员列表

  @Test
  @DisplayName("成员列表：管理员在前，字段齐全，被移除的人不在（FAM-I20）")
  void membershipsListShowsActiveMembersOnly() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famli" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    TestAccounts.TestAccount li = testAccounts.create("famlil" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    TestAccounts.TestAccount wang = testAccounts.create("famliw" + suffix());
    UUID wangMembershipId = testFamilies.addMember(familyId, wang.userId());
    HttpResponse<String> removedWang =
        http.delete(
            "/api/v1/families/current/memberships/" + wangMembershipId, zhang.token(), Map.of());
    assertThat(removedWang.statusCode()).as("前置：wang 被移除").isEqualTo(204);

    HttpResponse<String> response = http.get("/api/v1/families/current/memberships", li.token());

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items).hasSize(2);
    assertThat(items)
        .extracting(item -> item.get("userId"))
        .containsExactly(zhang.userId().toString(), li.userId().toString());
    assertThat(items.get(0).get("role")).isEqualTo("ADMIN");
    assertThat(items.get(1).get("role")).isEqualTo("MEMBER");
    for (int i = 0; i < items.size(); i++) {
      Map<String, Object> item = items.get(i);
      assertThat(item.get("id")).as("第 %d 项的 id", i).isNotNull();
      assertThat(item.get("username")).as("第 %d 项的 username", i).isNotNull();
      assertThat(item.get("nickname")).as("第 %d 项的 nickname", i).isNotNull();
      assertThat(item.get("joinedAt")).as("第 %d 项的 joinedAt", i).isNotNull();
      @SuppressWarnings("unchecked")
      Map<String, Object> profile = (Map<String, Object>) item.get("profile");
      assertThat(profile).as("第 %d 项绑定的档案", i).isNotNull();
      assertThat(profile.get("id")).isNotNull();
    }
    assertThat(items.get(0).get("joinMethod")).isEqualTo("CREATED");
    assertThat(items.get(1).get("joinMethod")).isEqualTo("INVITED");
    @SuppressWarnings("unchecked")
    Map<String, Object> zhangProfile = (Map<String, Object>) items.get(0).get("profile");
    assertThat(zhangProfile.get("name")).isEqualTo("张三");
    @SuppressWarnings("unchecked")
    Map<String, Object> liProfile = (Map<String, Object>) items.get(1).get("profile");
    assertThat(liProfile.get("name")).isEqualTo("李四");
  }

  @Test
  @DisplayName("li 被转让成管理员后：成员列表里 li 排在前、角色 ADMIN，zhang 是 MEMBER（FAM-I21）")
  void membershipsListAfterAdminTransfer() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtr" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famtrl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    testFamilies.transferAdmin(familyId, zhang.userId(), liMembershipId);

    HttpResponse<String> response = http.get("/api/v1/families/current/memberships", li.token());

    Map<String, Object> body = readMap(response);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items).hasSize(2);
    assertThat(items.get(0).get("userId")).isEqualTo(li.userId().toString());
    assertThat(items.get(0).get("role")).isEqualTo("ADMIN");
    assertThat(items.get(1).get("userId")).isEqualTo(zhang.userId().toString());
    assertThat(items.get(1).get("role")).isEqualTo("MEMBER");
  }

  // ---------------------------------------------------------------- FAM-I22 到 I27：移除成员

  @Test
  @DisplayName("移除成员：204，成员关系已移除、档案解绑、流水还引用档案、账本列表回退个人、家庭账本 403（FAM-I22）")
  void removeMemberEndsMembershipButKeepsTransactions() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famre" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famrel" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID profileId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    UUID firstTransaction =
        recordWithProfile(familyLedgerId, cash.getId(), dining, profileId, li.userId(), "12.50");
    UUID secondTransaction =
        recordWithProfile(familyLedgerId, cash.getId(), dining, profileId, li.userId(), "8.00");
    // 前置：li 的当前账本是家庭账本 P
    assertThat(
            http.putJson(
                    "/api/v1/users/me/current-ledger",
                    li.token(),
                    Map.of("ledgerId", familyLedgerId))
                .statusCode())
        .isEqualTo(200);

    HttpResponse<String> response =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId, zhang.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    Map<String, Object> membership =
        jdbcTemplate.queryForMap(
            "SELECT status, left_reason FROM family_memberships WHERE id = ?::uuid",
            liMembershipId.toString());
    assertThat(membership.get("status")).isEqualTo("REMOVED");
    assertThat(membership.get("left_reason")).isEqualTo("REMOVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT membership_id FROM member_profiles WHERE id = ?::uuid",
                String.class,
                profileId.toString()))
        .as("李四的绑定为空")
        .isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id IN (?::uuid, ?::uuid)"
                    + " AND member_profile_id = ?::uuid",
                Integer.class,
                firstTransaction.toString(),
                secondTransaction.toString(),
                profileId.toString()))
        .as("两笔流水的成员档案还是李四")
        .isEqualTo(2);
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", li.token());
    Map<String, Object> ledgerList = readMap(ledgers);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) ledgerList.get("items");
    assertThat(items).extracting(item -> item.get("id")).containsExactly(li.ledgerId().toString());
    assertThat(ledgerList.get("currentLedgerId")).isEqualTo(li.ledgerId().toString());
    assertThat(ledgerList.get("fellBackToPersonal")).isEqualTo(true);
    http.assertError(
        http.get("/api/v1/ledgers/" + familyLedgerId + "/transactions", li.token()),
        403,
        "FORBIDDEN");
  }

  @Test
  @DisplayName("移除成员时，家庭里状态有效的邀请变为已失效（FAM-I23）")
  void removeMemberInvalidatesActiveInvitation() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famin" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("faminl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID invitationId = testFamilies.issueInvitation(familyId, zhang.userId());

    HttpResponse<String> response =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId, zhang.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE id = ?::uuid",
                String.class,
                invitationId.toString()))
        .isEqualTo("INVALID");
  }

  @Test
  @DisplayName("成员移除管理员是 403，没有变化（FAM-I24）")
  void memberCannotRemoveAdmin() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famra" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famral" + suffix());
    testFamilies.addMember(familyId, li.userId());
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);

    HttpResponse<String> response =
        http.delete(
            "/api/v1/families/current/memberships/" + zhangMembershipId, li.token(), Map.of());

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM family_memberships WHERE id = ?::uuid",
                String.class,
                zhangMembershipId.toString()))
        .as("zhang 的成员关系没有变")
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("管理员移除自己是 422 ACC_ADMIN_CANNOT_BE_REMOVED（FAM-I25）")
  void adminCannotRemoveSelf() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famrs" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);

    HttpResponse<String> response =
        http.delete(
            "/api/v1/families/current/memberships/" + zhangMembershipId, zhang.token(), Map.of());

    http.assertError(response, 422, "ACC_ADMIN_CANNOT_BE_REMOVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM family_memberships WHERE id = ?::uuid",
                String.class,
                zhangMembershipId.toString()))
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("移除的目标不在本家庭（不存在、在别的家庭、已退出）：都是 404（FAM-I26）")
  void removingOutOfFamilyMembershipsIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famnf" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount zhao = testAccounts.create("famnfz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    UUID zhaoMembershipId = membershipIdOf(zhao.userId(), otherFamilyId);
    // li 加入刘家（别人创建的）再退出，留下一条已退出的记录（自己创建的家庭里是管理员，退不出来）
    TestAccounts.TestAccount li = testAccounts.create("famnfl" + suffix());
    TestAccounts.TestAccount peng = testAccounts.create("famnfp" + suffix());
    UUID liuFamilyId = testFamilies.createFamily(peng.userId(), "刘家");
    UUID liMembershipId = testFamilies.addMember(liuFamilyId, li.userId());
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 已退出").isEqualTo(204);

    HttpResponse<String> unknown =
        http.delete(
            "/api/v1/families/current/memberships/" + UUID.randomUUID(), zhang.token(), Map.of());
    HttpResponse<String> inOtherFamily =
        http.delete(
            "/api/v1/families/current/memberships/" + zhaoMembershipId, zhang.token(), Map.of());
    HttpResponse<String> leftOne =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId, zhang.token(), Map.of());

    http.assertError(unknown, 404, "NOT_FOUND");
    http.assertError(inOtherFamily, 404, "NOT_FOUND");
    http.assertError(leftOne, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("移除成员写了一条审计：动作、对象、结果和来源地址都对（FAM-I27）")
  void removeMemberIsAudited() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famaa" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famaal" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    int before = auditCount(zhang.userId(), "FAMILY_MEMBER_REMOVED");
    String sourceIp = TestClients.fixedIp(7);

    HttpResponse<String> response =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId,
            zhang.token(),
            Map.of("X-Forwarded-For", sourceIp));

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(auditCount(zhang.userId(), "FAMILY_MEMBER_REMOVED")).isEqualTo(before + 1);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT target, result, ip_address FROM audit_logs"
                + " WHERE user_id = ?::uuid AND action = 'FAMILY_MEMBER_REMOVED'"
                + " ORDER BY created_at DESC LIMIT 1",
            zhang.userId().toString());
    assertThat(audit.get("target")).isEqualTo(familyId.toString());
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
    assertThat(audit.get("ip_address")).isEqualTo(sourceIp);
  }

  // ---------------------------------------------------------------- FAM-I28 到 I32：退出家庭

  @Test
  @DisplayName("成员退出：204，成员关系已退出、档案解绑、流水保留、账本回退个人、家庭账本 403、管理员还能改删那一笔（FAM-I28）")
  void leaveEndsMembershipAndKeepsData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famle" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famlel" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID profileId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    UUID transactionId =
        recordWithProfile(familyLedgerId, cash.getId(), dining, profileId, li.userId(), "9.90");
    assertThat(
            http.putJson(
                    "/api/v1/users/me/current-ledger",
                    li.token(),
                    Map.of("ledgerId", familyLedgerId))
                .statusCode())
        .as("前置：li 的当前账本是 P")
        .isEqualTo(200);

    HttpResponse<String> response =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    Map<String, Object> membership =
        jdbcTemplate.queryForMap(
            "SELECT status, left_reason FROM family_memberships WHERE id = ?::uuid",
            liMembershipId.toString());
    assertThat(membership.get("status")).isEqualTo("LEFT");
    assertThat(membership.get("left_reason")).isEqualTo("VOLUNTARY");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT membership_id FROM member_profiles WHERE id = ?::uuid",
                String.class,
                profileId.toString()))
        .as("李四的绑定为空")
        .isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT member_profile_id FROM transactions WHERE id = ?::uuid",
                String.class,
                transactionId.toString()))
        .as("那一笔流水还在，成员档案还是李四")
        .isEqualTo(profileId.toString());
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", li.token());
    Map<String, Object> ledgerList = readMap(ledgers);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) ledgerList.get("items");
    assertThat(items).extracting(item -> item.get("id")).containsExactly(li.ledgerId().toString());
    assertThat(ledgerList.get("currentLedgerId")).isEqualTo(li.ledgerId().toString());
    assertThat(ledgerList.get("fellBackToPersonal")).isEqualTo(true);
    http.assertError(
        http.get("/api/v1/ledgers/" + familyLedgerId + "/transactions", li.token()),
        403,
        "FORBIDDEN");
    // zhang 还能改、删那一笔（家庭账本里的编辑必须带成员档案——整体替换，F-004 设计 2.4 节；带的还是原来的李四）
    HttpResponse<String> changed =
        http.putJson(
            "/api/v1/ledgers/" + familyLedgerId + "/transactions/" + transactionId,
            zhang.token(),
            Map.of(
                "type",
                "EXPENSE",
                "amount",
                "10.90",
                "accountId",
                cash.getId(),
                "categoryId",
                dining,
                "memberProfileId",
                profileId,
                "transactionDate",
                DEC_20.toString()));
    HttpResponse<String> deleted =
        http.delete(
            "/api/v1/ledgers/" + familyLedgerId + "/transactions/" + transactionId,
            zhang.token(),
            Map.of());
    assertThat(changed.statusCode()).as("响应正文：%s", changed.body()).isEqualTo(200);
    assertThat(deleted.statusCode()).isEqualTo(204);
  }

  @Test
  @DisplayName("成员退出不作废邀请：家庭里状态有效的邀请还是 ACTIVE（FAM-I29）")
  void leaveKeepsInvitationActive() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famiv" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famivl" + suffix());
    testFamilies.addMember(familyId, li.userId());
    UUID invitationId = testFamilies.issueInvitation(familyId, zhang.userId());

    HttpResponse<String> response =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE id = ?::uuid",
                String.class,
                invitationId.toString()))
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("管理员退出是 422 ACC_ADMIN_CANNOT_LEAVE（FAM-I30）")
  void adminCannotLeave() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famal" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response =
        http.delete("/api/v1/families/current/memberships/me", zhang.token(), Map.of());

    http.assertError(response, 422, "ACC_ADMIN_CANNOT_LEAVE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND status = 'ACTIVE'",
                Integer.class,
                zhang.userId().toString()))
        .as("zhang 的成员关系还在")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("成员退出不写审计日志（FAM-I31）")
  void leaveIsNotAudited() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famna" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famnal" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(auditCount(li.userId(), "FAMILY_MEMBER_REMOVED")).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid",
                Integer.class,
                li.userId().toString()))
        .as("li 名下没有新增的审计行")
        .isEqualTo(0);
  }

  @Test
  @DisplayName("退出后经夹具加入另一个家庭：F2 里有状态正常的成员关系，F1 的记录还是 LEFT（FAM-I32 的库内事实）")
  void afterLeavingCanJoinAnotherFamily() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famj" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famjl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 已退出 F1").isEqualTo(204);
    TestAccounts.TestAccount zhao = testAccounts.create("famjz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");

    // 接受邀请的接口在 Task 8，这里用夹具走聚合造“加入”的事实；接口那一段由 Task 8 的 PROF-I22 再验
    testFamilies.addMember(otherFamilyId, li.userId());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND family_id = ?::uuid AND status = 'ACTIVE'",
                Integer.class,
                li.userId().toString(),
                otherFamilyId.toString()))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM family_memberships WHERE id = ?::uuid",
                String.class,
                liMembershipId.toString()))
        .as("F1 的记录还是 LEFT")
        .isEqualTo("LEFT");
  }

  // ---------------------------------------------------------------- PER-I15、I16 的第一段：隔离

  @Test
  @DisplayName("别的家庭的管理员只看到自己家庭的数据：当前家庭、成员列表、账本列表里没有 F1 的任何东西（PER-I15 的第一段）")
  void otherFamilysAdminSeesOnlyOwnFamily() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("feri" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("feril" + suffix());
    testFamilies.addMember(familyId, li.userId());
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    testAccounts.recordExpense(
        familyLedgerId, zhang.userId(), cash.getId(), dining, "5.00", DEC_20);
    // zhao 是 F2 的管理员，F2 有自己的成员、档案和有效邀请
    TestAccounts.TestAccount zhao = testAccounts.create("feriz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    TestAccounts.TestAccount qian = testAccounts.create("feriq" + suffix());
    UUID qianMembershipId = testFamilies.addMember(otherFamilyId, qian.userId());
    testFamilies.addMemberProfile(otherFamilyId, qianMembershipId, "钱五");
    testFamilies.issueInvitation(otherFamilyId, zhao.userId());
    testFamilies.createFamilyLedger(otherFamilyId, "李家", zhao.userId());

    HttpResponse<String> current = http.get("/api/v1/families/current", zhao.token());
    HttpResponse<String> memberships =
        http.get("/api/v1/families/current/memberships", zhao.token());
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", zhao.token());

    Map<String, Object> currentBody = readMap(current);
    assertThat(currentBody.get("name")).isEqualTo("李家");
    assertThat(currentBody.get("memberCount")).isEqualTo(2);
    assertThat(currentBody.get("profileCount")).isEqualTo(1);
    assertThat(currentBody.toString()).as("没有 F1 的任何数据").doesNotContain("张家");
    Map<String, Object> membershipBody = readMap(memberships);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> members = (List<Map<String, Object>>) membershipBody.get("items");
    assertThat(members)
        .extracting(item -> item.get("userId"))
        .containsExactlyInAnyOrder(zhao.userId().toString(), qian.userId().toString());
    assertThat(membershipBody.toString())
        .as("没有 F1 的任何成员")
        .doesNotContain(zhang.userId().toString());
    Map<String, Object> ledgerBody = readMap(ledgers);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> ledgerItems = (List<Map<String, Object>>) ledgerBody.get("items");
    assertThat(ledgerItems).hasSize(2);
    assertThat(ledgerBody.toString())
        .as("账本列表里没有 F1 的家庭账本")
        .doesNotContain(familyLedgerId.toString());
  }

  @Test
  @DisplayName("已退出的人请求当前家庭和成员列表都是 404（PER-I16 的第一段）")
  void leftMemberGetsNotFoundOnFamilyEndpoints() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("ferii" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("feriil" + suffix());
    testFamilies.addMember(familyId, li.userId());
    testFamilies.addMemberProfile(familyId, membershipIdOf(li.userId(), familyId), "李四");

    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 已退出").isEqualTo(204);
    HttpResponse<String> current = http.get("/api/v1/families/current", li.token());
    HttpResponse<String> memberships = http.get("/api/v1/families/current/memberships", li.token());

    http.assertError(current, 404, "NOT_FOUND");
    http.assertError(memberships, 404, "NOT_FOUND");
  }

  // FAM-I11 的并发用例在 FamilyCreateConcurrencyIntegrationTest

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 发一个按方法分派的请求（GET、带 JSON 正文的 PUT、带或不带正文的 POST、没有正文的 DELETE）。 */
  private HttpResponse<String> send(String method, String path, String token, String body)
      throws Exception {
    return switch (method) {
      case "GET" -> http.get(path, token);
      case "PUT" ->
          http.putRaw(path, token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
      case "POST" ->
          body == null
              ? http.postNoBody(path, token, Map.of())
              : http.postRaw(
                  path, token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
      case "DELETE" -> http.delete(path, token, Map.of());
      default -> throw new IllegalArgumentException("不支持的方法：" + method);
    };
  }

  /** 发一个带外站 Origin、没有 Sec-Fetch-Site 的请求（FAM-I03 的写法，照 ACT-I19）。 */
  private HttpResponse<String> sendWithOrigin(String method, String path, String token, String body)
      throws Exception {
    return switch (method) {
      case "POST" ->
          body == null
              ? http.postNoBody(path, token, Map.of(HttpHeaders.ORIGIN, "https://evil.example"))
              : http.postRaw(path, token, body, Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
      case "PUT" ->
          http.putRaw(path, token, body, Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
      case "DELETE" -> http.delete(path, token, Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
      default -> throw new IllegalArgumentException("不支持的方法：" + method);
    };
  }

  /** 响应的正文解析成键值对（本任务盯的是状态码、错误码和字段的存在）。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }

  /** 一张业务表里某个列等于给定标识的行数。 */
  private int countOf(String table, String column, UUID value) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE " + column + " = ?::uuid",
            Integer.class,
            value.toString());
    return count == null ? 0 : count;
  }

  /** 一个用户在一个家庭里的成员关系的标识（不筛状态：造数和断言都要拿到已结束的记录）。 */
  private UUID membershipIdOf(UUID userId, UUID familyId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM family_memberships WHERE user_id = ?::uuid AND family_id = ?::uuid"
                + " ORDER BY joined_at LIMIT 1",
            String.class,
            userId.toString(),
            familyId.toString()));
  }

  /** 一个用户作为创建人的家庭的标识（造数辅助）。 */
  private UUID familyIdOf(UUID creatorUserId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM families WHERE created_by = ?::uuid ORDER BY created_at LIMIT 1",
            String.class,
            creatorUserId.toString()));
  }

  /** TestAccounts 造的账号昵称是缺省值：“用户”加标识的后四位（Q-36 默认处理第 5 条）。 */
  private static String defaultNicknameOf(UUID userId) {
    String idString = userId.toString();
    return "用户" + idString.substring(idString.length() - 4);
  }

  /** 一个用户某个动作的审计日志行数（照 UserEndpointsIntegrationTest 的写法）。 */
  private int auditCount(UUID userId, String action) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = ?",
            Integer.class,
            userId.toString(),
            action);
    return count == null ? 0 : count;
  }

  /** 一个账本里指定名称的预置分类的标识（照 TagEndpointsIntegrationTest.presetId 的写法）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }

  /** 在家庭账本里记一笔带成员档案的流水（直接经聚合和仓储保存；成员档案的接口规则在 Task 9 才有）。 */
  private UUID recordWithProfile(
      UUID ledgerId,
      UUID accountId,
      UUID categoryId,
      UUID profileId,
      UUID createdBy,
      String amount) {
    Transaction transaction =
        transactionRepository.save(
            Transaction.record(
                idGenerator.next(),
                ledgerId,
                TransactionType.EXPENSE,
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                null,
                null,
                2,
                DEC_20,
                accountId,
                categoryId,
                false,
                profileId,
                null,
                createdBy,
                Instant.now(clock)));
    return transaction.getId();
  }
}
