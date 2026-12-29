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
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
 * 转让管理员和解散家庭两个接口在整条主过滤链上的行为：401、必须先改密码由过滤器给出， 403 和 404 由权限判定给出（设计 2.6、2.7 节），业务规则对着真实的库核对。 用例是
 * FAM-I01、I02 里这两个接口的两条、FAM-I33 到 I37、I39 到 I45 和 PER-I11， 见 test-cases/家庭.md 第 3.1、3.7、3.8 节和
 * test-cases/账本与权限.md 第 2.3 节。响应按 {@code Map} 逐字段断言，写法照 {@code FamilyEndpointsIntegrationTest}。
 *
 * <p>FAM-I38（并发转让）在 {@code FamilyTransferConcurrencyIntegrationTest}。 各用例里涉及 {@code /invitations}
 * 的那几段（FAM-I33 末尾、 PER-I11 清单里的一行、FAM-I43 里 wang 接受邀请）已由 Task 8 的邀请接口补齐。 用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class FamilyTransferAndDissolveEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的造数把“今天”拨到的时刻：UTC 2026-12-27 18 点，账本时区的今天是 2026-12-28（GR-26）。 */
  private static final Instant DECEMBER_27_EVENING = Instant.parse("2026-12-27T18:00:00Z");

  /** 记一笔用的交易日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

  /** 一个账本的预置分类数（建账本时复制好的，BR-09）。 */
  private static final int PRESET_CATEGORY_COUNT = 53;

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

  // ---------------------------------------------------------------- FAM-I01、I02：登录和必须先改密码（两个新端点）

  @Test
  @DisplayName("没有登录时转让管理员是 401（FAM-I01）")
  void transferWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin", null, Map.of("membershipId", UUID.randomUUID()));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时解散家庭是 401（FAM-I01）")
  void dissolveWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.postJson("/api/v1/families/current/dissolve", null, Map.of("name", "张家"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，转让管理员是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksTransfer() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("famt" + suffix(), true);

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin",
            account.token(),
            Map.of("membershipId", UUID.randomUUID()));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，解散家庭是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksDissolve() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("famd" + suffix(), true);

    HttpResponse<String> response =
        http.postJson("/api/v1/families/current/dissolve", account.token(), Map.of("name", "张家"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  // ---------------------------------------------------------------- FAM-I33 到 I37：转让管理员

  @Test
  @DisplayName("转让管理员：200、myRole 变 MEMBER，库里 li 是 ADMIN、zhang 是 MEMBER（FAM-I33）")
  void transferAdminMovesRoleAndPersistsIt() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famta" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famtal" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", liMembershipId));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("myRole")).isEqualTo("MEMBER");
    assertThat(body.get("name")).isEqualTo("张家");
    assertThat(body.get("status")).isEqualTo("ACTIVE");
    assertThat(body.get("myMembershipId"))
        .isEqualTo(membershipIdOf(zhang.userId(), familyId).toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                liMembershipId.toString()))
        .isEqualTo("ADMIN");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                membershipIdOf(zhang.userId(), familyId).toString()))
        .isEqualTo("MEMBER");
    // FAM-I33 末尾：zhang 调 POST …/invitations 是 403，li 调是 201
    HttpResponse<String> formerAdminIssues =
        http.postNoBody("/api/v1/families/current/invitations", zhang.token(), Map.of());
    http.assertError(formerAdminIssues, 403, "FORBIDDEN");
    HttpResponse<String> newAdminIssues =
        http.postNoBody("/api/v1/families/current/invitations", li.token(), Map.of());
    assertThat(newAdminIssues.statusCode()).as("新管理员能生成邀请").isEqualTo(201);
  }

  @Test
  @DisplayName("家庭只有一位成员时转让给自己是 422 ACC_ADMIN_TRANSFER_LAST_MEMBER（FAM-I34）")
  void transferInSingleMemberFamilyIsLastMemberError() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtl" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", zhangMembershipId));

    http.assertError(response, 422, "ACC_ADMIN_TRANSFER_LAST_MEMBER");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                zhangMembershipId.toString()))
        .as("角色不变")
        .isEqualTo("ADMIN");
  }

  @Test
  @DisplayName("接任的目标不是本家庭里状态正常的成员：自己是 TARGET_INVALID，已退出、别的家庭、不存在都是 404（FAM-I35）")
  void transferTargetsOutsideFamilyAreRejected() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtn" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famtnl" + suffix());
    testFamilies.addMember(familyId, li.userId());
    // wang 加入 F1 再退出，留下一条已退出的记录
    TestAccounts.TestAccount wang = testAccounts.create("famtnw" + suffix());
    testFamilies.addMember(familyId, wang.userId());
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", wang.token(), Map.of());
    assertThat(left.statusCode()).as("前置：wang 已退出").isEqualTo(204);
    UUID wangMembershipId = membershipIdOf(wang.userId(), familyId);
    // zhao 在 F2
    TestAccounts.TestAccount zhao = testAccounts.create("famtnz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    UUID zhaoMembershipId = membershipIdOf(zhao.userId(), otherFamilyId);
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);

    HttpResponse<String> self =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", zhangMembershipId));
    HttpResponse<String> leftOne =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", wangMembershipId));
    HttpResponse<String> inOtherFamily =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", zhaoMembershipId));
    HttpResponse<String> unknown =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", UUID.randomUUID()));

    ErrorResponse selfBody = http.assertError(self, 422, "ACC_ADMIN_TRANSFER_TARGET_INVALID");
    assertThat(selfBody.details()).isNotNull();
    http.assertError(leftOne, 404, "NOT_FOUND");
    http.assertError(inOtherFamily, 404, "NOT_FOUND");
    http.assertError(unknown, 404, "NOT_FOUND");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE family_id = ?::uuid AND role = 'ADMIN'",
                Integer.class,
                familyId.toString()))
        .as("管理员还是 zhang 一位")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("成员调转让管理员是 403，角色不变（FAM-I36）")
  void memberCannotTransferAdmin() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famtml" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin", li.token(), Map.of("membershipId", liMembershipId));

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                liMembershipId.toString()))
        .as("li 还是 MEMBER")
        .isEqualTo("MEMBER");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT role FROM family_memberships WHERE id = ?::uuid",
                String.class,
                membershipIdOf(zhang.userId(), familyId).toString()))
        .as("zhang 还是 ADMIN")
        .isEqualTo("ADMIN");
  }

  @Test
  @DisplayName("转让管理员写了一条审计：动作 FAMILY_ADMIN_TRANSFERRED、对象是家庭的标识（FAM-I37）")
  void transferAdminIsAudited() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtr2" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famtr2l" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    int before = auditCount(zhang.userId(), "FAMILY_ADMIN_TRANSFERRED");

    HttpResponse<String> response =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", liMembershipId));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(auditCount(zhang.userId(), "FAMILY_ADMIN_TRANSFERRED")).isEqualTo(before + 1);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT target, result FROM audit_logs"
                + " WHERE user_id = ?::uuid AND action = 'FAMILY_ADMIN_TRANSFERRED'"
                + " ORDER BY created_at DESC LIMIT 1",
            zhang.userId().toString());
    assertThat(audit.get("target")).isEqualTo(familyId.toString());
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
  }

  // ---------------------------------------------------------------- FAM-I39、I40：解散的权限和名称核对

  @Test
  @DisplayName(
      "解散：名称多一个空格也算对；名称不对是 422 ACC_DISSOLVE_NAME_MISMATCH；没有 name 是 422 VALIDATION_FAILED，失败时家庭和账本都没变（FAM-I39）")
  void dissolveChecksNameThenDissolves() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famdis" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> withWrongName =
        http.postJson("/api/v1/families/current/dissolve", zhang.token(), Map.of("name", "李家"));
    HttpResponse<String> withoutName =
        http.postJson("/api/v1/families/current/dissolve", zhang.token(), Map.of("avatar", "home"));
    ErrorResponse wrongNameBody =
        http.assertError(withWrongName, 422, "ACC_DISSOLVE_NAME_MISMATCH");
    assertThat(wrongNameBody.details()).isNotNull();
    ErrorResponse withoutNameBody = http.assertError(withoutName, 422, "VALIDATION_FAILED");
    assertThat(withoutNameBody.details()).hasSize(1);
    assertThat(withoutNameBody.details().get(0).field()).isEqualTo("name");
    assertThat(withoutNameBody.details().get(0).code()).isEqualTo("NOT_BLANK");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM families WHERE id = ?::uuid",
                String.class,
                familyId.toString()))
        .as("两次失败后家庭没有变")
        .isEqualTo("ACTIVE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM ledgers WHERE id = ?::uuid",
                String.class,
                familyLedgerId.toString()))
        .as("账本也没有变")
        .isEqualTo("ACTIVE");

    HttpResponse<String> withTrailingSpace =
        http.postJson("/api/v1/families/current/dissolve", zhang.token(), Map.of("name", "张家 "));

    assertThat(withTrailingSpace.statusCode())
        .as("响应正文：%s", withTrailingSpace.body())
        .isEqualTo(200);
    assertThat(http.bodyKeys(withTrailingSpace)).as("响应是空对象 {}").isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM families WHERE id = ?::uuid",
                String.class,
                familyId.toString()))
        .isEqualTo("DISSOLVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM ledgers WHERE id = ?::uuid",
                String.class,
                familyLedgerId.toString()))
        .isEqualTo("DELETED");
  }

  @Test
  @DisplayName("成员解散家庭是 403，家庭没有变（FAM-I40）")
  void memberCannotDissolveFamily() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famdm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("famdml" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> response =
        http.postJson("/api/v1/families/current/dissolve", li.token(), Map.of("name", "张家"));

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM families WHERE id = ?::uuid",
                String.class,
                familyId.toString()))
        .as("家庭没有变")
        .isEqualTo("ACTIVE");
  }

  // ---------------------------------------------------------------- FAM-I41 到 I45：解散清数据

  @Test
  @DisplayName("解散清数据：家庭和成员关系改状态、邀请失效，账本的数据（含已删除未清除的）和档案一行不剩，账本已删除，个人账本都在（FAM-I41）")
  void dissolveRemovesAllLedgerDataAndProfiles() throws Exception {
    DissolutionScene scene = createScene();

    HttpResponse<String> response =
        http.postJson(
            "/api/v1/families/current/dissolve", scene.zhang().token(), Map.of("name", "张家"));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM families WHERE id = ?::uuid",
                String.class,
                scene.familyId().toString()))
        .isEqualTo("DISSOLVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE family_id = ?::uuid"
                    + " AND status = 'REMOVED' AND left_reason = 'DISSOLVED'",
                Integer.class,
                scene.familyId().toString()))
        .as("三条成员关系都是 REMOVED、原因 DISSOLVED")
        .isEqualTo(3);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM invitations WHERE id = ?::uuid",
                String.class,
                scene.invitationId().toString()))
        .as("有效邀请变为已失效")
        .isEqualTo("INVALID");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.familyLedgerId().toString()))
        .as("流水（含已删除未清除的）一行不剩")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM accounts WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.familyLedgerId().toString()))
        .as("账户一行不剩")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM categories WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.familyLedgerId().toString()))
        .as("分类（预置加自定义）一行不剩")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tags WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.familyLedgerId().toString()))
        .as("标签一行不剩")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM member_profiles WHERE family_id = ?::uuid",
                Integer.class,
                scene.familyId().toString()))
        .as("两个档案都删了")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM ledgers WHERE id = ?::uuid",
                String.class,
                scene.familyLedgerId().toString()))
        .as("账本 P 已删除")
        .isEqualTo("DELETED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM categories WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.zhang().ledgerId().toString()))
        .as("Pz 的预置分类都在")
        .isEqualTo(PRESET_CATEGORY_COUNT);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM categories WHERE ledger_id = ?::uuid",
                Integer.class,
                scene.li().ledgerId().toString()))
        .as("Pl 的预置分类都在")
        .isEqualTo(PRESET_CATEGORY_COUNT);
  }

  @Test
  @DisplayName("解散后记住的账本访问不了：li 的账本列表只有个人账本，回退标志为真（FAM-I42）")
  void dissolvedMemberFallsBackToPersonalLedger() throws Exception {
    DissolutionScene scene = createScene();
    HttpResponse<String> selected =
        http.putJson(
            "/api/v1/users/me/current-ledger",
            scene.li().token(),
            Map.of("ledgerId", scene.familyLedgerId()));
    assertThat(selected.statusCode()).as("前置：li 记住的账本是 P").isEqualTo(200);

    HttpResponse<String> dissolved =
        http.postJson(
            "/api/v1/families/current/dissolve", scene.zhang().token(), Map.of("name", "张家"));
    assertThat(dissolved.statusCode()).isEqualTo(200);
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", scene.li().token());

    assertThat(ledgers.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(ledgers);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items)
        .extracting(item -> item.get("id"))
        .containsExactly(scene.li().ledgerId().toString());
    assertThat(body.get("currentLedgerId")).isEqualTo(scene.li().ledgerId().toString());
    assertThat(body.get("fellBackToPersonal")).isEqualTo(true);
  }

  @Test
  @DisplayName("解散后 li 能再创建家庭，wang 能凭夹具加入别的家庭（FAM-I43 的库内事实）")
  void afterDissolveMembersCanCreateOrJoinAgain() throws Exception {
    DissolutionScene scene = createScene();
    HttpResponse<String> dissolved =
        http.postJson(
            "/api/v1/families/current/dissolve", scene.zhang().token(), Map.of("name", "张家"));
    assertThat(dissolved.statusCode()).isEqualTo(200);
    TestAccounts.TestAccount zhao = testAccounts.create("famdjz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    // 接受邀请的编排最后要装家庭账本的标识，李家得有一本（接受用例的隐含前置）
    testFamilies.createFamilyLedger(otherFamilyId, "李家", zhao.userId());

    HttpResponse<String> created =
        http.postJson("/api/v1/families", scene.li().token(), Map.of("name", "新家"));
    // wang 接受别的家庭的邀请走接口（FAM-I43）：李家的管理员生成邀请，wang 凭码新建档案加入
    HttpResponse<String> issued =
        http.postNoBody("/api/v1/families/current/invitations", zhao.token(), Map.of());
    assertThat(issued.statusCode()).as("前置：李家的邀请已生成").isEqualTo(201);
    String code = (String) readMap(issued).get("code");
    HttpResponse<String> joined =
        http.postJson(
            "/api/v1/invitations/accept",
            scene.wang().token(),
            Map.of("code", code, "newProfile", Map.of("name", "小王")));

    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    assertThat(joined.statusCode()).as("wang 凭邀请加入，响应正文：%s", joined.body()).isEqualTo(200);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND family_id = ?::uuid AND status = 'ACTIVE'",
                Integer.class,
                scene.li().userId().toString(),
                UUID.fromString((String) readMap(created).get("id")).toString()))
        .as("li 在新建的家庭里有状态正常的成员关系")
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE user_id = ?::uuid"
                    + " AND family_id = ?::uuid AND status = 'ACTIVE'",
                Integer.class,
                scene.wang().userId().toString(),
                otherFamilyId.toString()))
        .as("wang 在李家有状态正常的成员关系")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("解散家庭写了一条审计：动作 FAMILY_DISSOLVED、对象是家庭的标识（FAM-I44）")
  void dissolveIsAudited() throws Exception {
    DissolutionScene scene = createScene();
    int before = auditCount(scene.zhang().userId(), "FAMILY_DISSOLVED");

    HttpResponse<String> response =
        http.postJson(
            "/api/v1/families/current/dissolve", scene.zhang().token(), Map.of("name", "张家"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(auditCount(scene.zhang().userId(), "FAMILY_DISSOLVED")).isEqualTo(before + 1);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT target, result FROM audit_logs"
                + " WHERE user_id = ?::uuid AND action = 'FAMILY_DISSOLVED'"
                + " ORDER BY created_at DESC LIMIT 1",
            scene.zhang().userId().toString());
    assertThat(audit.get("target")).isEqualTo(scene.familyId().toString());
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
  }

  @Test
  @DisplayName("解散后 zhang、li 请求账本详情和账本下的接口都是 403（FAM-I45）")
  void dissolvedLedgerEndpointsAreForbidden() throws Exception {
    DissolutionScene scene = createScene();
    HttpResponse<String> dissolved =
        http.postJson(
            "/api/v1/families/current/dissolve", scene.zhang().token(), Map.of("name", "张家"));
    assertThat(dissolved.statusCode()).isEqualTo(200);
    List<String> paths =
        List.of(
            "/api/v1/ledgers/" + scene.familyLedgerId(),
            "/api/v1/ledgers/" + scene.familyLedgerId() + "/transactions",
            "/api/v1/ledgers/" + scene.familyLedgerId() + "/accounts",
            "/api/v1/ledgers/" + scene.familyLedgerId() + "/categories",
            "/api/v1/ledgers/" + scene.familyLedgerId() + "/tags");

    for (TestAccounts.TestAccount member : List.of(scene.zhang(), scene.li())) {
      List<HttpResponse<String>> responses = new ArrayList<>();
      for (String path : paths) {
        responses.add(http.get(path, member.token()));
      }
      for (int i = 0; i < responses.size(); i++) {
        http.assertError(responses.get(i), 403, "FORBIDDEN");
      }
    }
  }

  // ---------------------------------------------------------------- PER-I11：转让之后权限互换

  @Test
  @DisplayName("转让之后权限互换：原管理员对五个管理接口都是 403，新管理员生成邀请是 201、改家庭是 200（PER-I11）")
  void rolesSwapAfterAdminTransfer() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famsw" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famswl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    HttpResponse<String> transferred =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", liMembershipId));
    assertThat(transferred.statusCode()).as("前置：转让成功").isEqualTo(200);
    // PER-I11 的清单：原管理员重放管理接口（生成邀请的那一行是 Task 8 加的）
    String liMembershipPath = "/api/v1/families/current/memberships/" + liMembershipId;
    String adminBody = "{\"membershipId\":\"" + liMembershipId + "\"}";
    List<String[]> formerAdminRequests =
        List.of(
            new String[] {"DELETE", liMembershipPath, null},
            new String[] {"PUT", "/api/v1/families/current/admin", adminBody},
            new String[] {"PUT", "/api/v1/families/current", "{\"name\":\"张家\"}"},
            new String[] {"POST", "/api/v1/families/current/dissolve", "{\"name\":\"张家\"}"},
            new String[] {"POST", "/api/v1/families/current/invitations", null});

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (String[] request : formerAdminRequests) {
      responses.add(send(request[0], request[1], zhang.token(), request[2]));
    }

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 403, "FORBIDDEN");
    }
    HttpResponse<String> newAdminIssues =
        http.postNoBody("/api/v1/families/current/invitations", li.token(), Map.of());
    assertThat(newAdminIssues.statusCode()).as("新管理员能生成邀请").isEqualTo(201);
    HttpResponse<String> byNewAdmin =
        http.putJson("/api/v1/families/current", li.token(), Map.of("name", "张家"));
    assertThat(byNewAdmin.statusCode()).as("新管理员能改家庭").isEqualTo(200);
  }

  // ---------------------------------------------------------------- 补充说明：没有 membershipId 的边缘

  @Test
  @DisplayName("转让时没有 membershipId：422 VALIDATION_FAILED，明细 membershipId（边缘 Bean Validation）")
  void transferWithoutMembershipIdIsValidationFailed() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famnv" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> response =
        http.putJson("/api/v1/families/current/admin", zhang.token(), Map.of("name", "张家"));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("membershipId");
    assertThat(body.details().get(0).code()).isEqualTo("NOT_NULL");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM family_memberships WHERE family_id = ?::uuid AND role = 'ADMIN'",
                Integer.class,
                familyId.toString()))
        .as("管理员没有变")
        .isEqualTo(1);
  }

  // ---------------------------------------------------------------- FAM-I41 一组前置（造数）

  /**
   * FAM-I41 到 I45 的前置（用例写的是同一组）：家庭 张家（zhang 管理员、li、wang 成员）、家庭账本 P 里两个账户、三笔流水（一笔已删除未清除）、
   * 一个自定义分类、一个标签，两个档案，一条有效邀请。
   */
  private record DissolutionScene(
      TestAccounts.TestAccount zhang,
      TestAccounts.TestAccount li,
      TestAccounts.TestAccount wang,
      UUID familyId,
      UUID familyLedgerId,
      UUID invitationId) {}

  private DissolutionScene createScene() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famsc" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famscl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    TestAccounts.TestAccount wang = testAccounts.create("famscw" + suffix());
    testFamilies.addMember(familyId, wang.userId());
    testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    UUID invitationId = testFamilies.issueInvitation(familyId, zhang.userId());
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    Account card =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "银行卡", AccountType.DEBIT_CARD, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    testAccounts.recordExpense(
        familyLedgerId, zhang.userId(), cash.getId(), dining, "12.50", DEC_20);
    testAccounts.recordExpense(
        familyLedgerId, zhang.userId(), cash.getId(), dining, "8.00", DEC_20);
    UUID deletedTransaction =
        recordExpense(familyLedgerId, card.getId(), dining, zhang.userId(), "3.30");
    Transaction transaction =
        transactionRepository.findByLedgerIdAndId(familyLedgerId, deletedTransaction).orElseThrow();
    transaction.delete(Instant.now(clock), zhang.userId());
    transactionRepository.save(transaction);
    HttpResponse<String> category =
        http.postJson(
            "/api/v1/ledgers/" + familyLedgerId + "/categories",
            zhang.token(),
            Map.of("type", "EXPENSE", "name", "自留地"));
    assertThat(category.statusCode()).as("前置：自定义分类建好").isEqualTo(201);
    HttpResponse<String> tag =
        http.postJson(
            "/api/v1/ledgers/" + familyLedgerId + "/tags", zhang.token(), Map.of("name", "家用"));
    assertThat(tag.statusCode()).as("前置：标签建好").isEqualTo(201);
    return new DissolutionScene(zhang, li, wang, familyId, familyLedgerId, invitationId);
  }

  /** 记一笔支出（直接经聚合和仓储保存，和 Task 5 的造数一样；账本类型带来的成员档案规则在 Task 9 才有）。 */
  private UUID recordExpense(
      UUID ledgerId, UUID accountId, UUID categoryId, UUID createdBy, String amount) {
    return transactionRepository
        .save(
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
                null,
                null,
                createdBy,
                Instant.now(clock)))
        .getId();
  }

  // ---------------------------------------------------------------- 造数和断言的辅助

  /** 发一个按方法分派的请求（GET、带 JSON 正文的 PUT、带或不带正文的 POST、没有正文的 DELETE）。 */
  private HttpResponse<String> send(String method, String path, String token, String body)
      throws Exception {
    return switch (method) {
      case "DELETE" -> http.delete(path, token, Map.of());
      case "PUT" ->
          http.putRaw(path, token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
      case "POST" ->
          body == null
              ? http.postNoBody(path, token, Map.of())
              : http.postRaw(
                  path, token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
      default -> throw new IllegalArgumentException("不支持的方法：" + method);
    };
  }

  /** 响应的正文解析成键值对。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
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

  /** 一个用户某个动作的审计日志行数（照 FamilyEndpointsIntegrationTest 的写法）。 */
  private int auditCount(UUID userId, String action) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = ?",
            Integer.class,
            userId.toString(),
            action);
    return count == null ? 0 : count;
  }

  /** 一个账本里指定名称的预置分类的标识（照 FamilyEndpointsIntegrationTest.presetCategoryId 的写法）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }
}
