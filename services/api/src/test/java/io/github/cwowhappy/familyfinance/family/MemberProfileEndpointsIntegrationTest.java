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
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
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
import java.time.Duration;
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
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 成员档案的六个接口（列表、新增、修改、归档、取消归档、删除）在整条主过滤链上的行为： 401、必须先改密码、403 和 404 由过滤器和权限判定给出（设计 2.6、2.7
 * 节），业务规则对着真实的库核对。 用例是 PROF-I01 到 PROF-I21、PROF-I23、FAM-I01/I02 的第三段和 PER-I15、PER-I16 的第二段， 见
 * test-cases/成员档案.md 和 test-cases/账本与权限.md 第 2.4 节。
 *
 * <p>PROF-I22（退出后重新加入）要接受邀请的接口，在 Task 8；PROF-I13 里响应的 {@code memberProfileName} 由 Task 9
 * 的交易接口补上（详情里断言）。 参数校验的边缘（没有 {@code name}、空白、21 个字、枚举解析不了）在 {@code
 * MemberProfileControllerValidationTest}（切片）， 这里只验边缘拦不到的 {@code AFTER_TODAY}。只读的角色本 feature 不赋（需求第
 * 3 章第 15 条），但接口的口径和权限矩阵（GR-05）一致： 五个写接口对只读的成员是 403，列表照常。响应按 {@code Map} 逐字段断言，写法照 {@code
 * FamilyEndpointsIntegrationTest}。 用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class MemberProfileEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-27 18 点，账本时区的今天是 2026-12-28（GR-26）。 */
  private static final Instant DECEMBER_27_EVENING = Instant.parse("2026-12-27T18:00:00Z");

  /** “今天”（账本时区）：出生日期正好是今天的能建（FS-ACC-06 输入字段），明天的不能。 */
  private static final LocalDate TODAY = LocalDate.parse("2026-12-28");

  /** 明天（账本时区）：出生日期晚于今天被聚合拦下（AFTER_TODAY）。 */
  private static final LocalDate TOMORROW = LocalDate.parse("2026-12-29");

  /** 记一笔用的交易日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

  /** 成员档案的接口路径（设计 2.3 节）。 */
  private static final String PATH_MEMBER_PROFILES = "/api/v1/families/current/member-profiles";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private MemberProfileRepository memberProfileRepository;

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

  // ---------------------------------------------------------------- PROF-I01：登录

  @Test
  @DisplayName("没有登录时成员档案的六个接口都是 401（PROF-I01）")
  void memberProfileEndpointsRejectAnonymousCallers() throws Exception {
    String profilePath = PATH_MEMBER_PROFILES + "/" + UUID.randomUUID();
    List<HttpResponse<String>> responses = new ArrayList<>();
    responses.add(http.get(PATH_MEMBER_PROFILES, null));
    responses.add(http.postJson(PATH_MEMBER_PROFILES, null, Map.of("name", "小张")));
    responses.add(http.putJson(profilePath, null, Map.of("name", "小张")));
    responses.add(http.postNoBody(profilePath + "/archive", null, Map.of()));
    responses.add(http.postNoBody(profilePath + "/unarchive", null, Map.of()));
    responses.add(http.delete(profilePath, null, Map.of()));

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 401, "UNAUTHORIZED");
    }
  }

  // ---------------------------------------------------------------- FAM-I01：登录（六个端点各单独一条）

  @Test
  @DisplayName("没有登录时查档案列表是 401（FAM-I01）")
  void listWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时新增档案是 401（FAM-I01）")
  void createWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response = http.postJson(PATH_MEMBER_PROFILES, null, Map.of("name", "小张"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时修改档案是 401（FAM-I01）")
  void updateWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.putJson(PATH_MEMBER_PROFILES + "/" + UUID.randomUUID(), null, Map.of("name", "小张"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时归档档案是 401（FAM-I01）")
  void archiveWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID() + "/archive", null, Map.of());

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时取消归档是 401（FAM-I01）")
  void unarchiveWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID() + "/unarchive", null, Map.of());

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("没有登录时删除档案是 401（FAM-I01）")
  void deleteWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + UUID.randomUUID(), null, Map.of());

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  // ---------------------------------------------------------------- FAM-I02：必须先改密码（六个端点各单独一条）

  @Test
  @DisplayName("必须先改密码时，查档案列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profl" + suffix(), true);

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，新增档案是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksCreate() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profna" + suffix(), true);

    HttpResponse<String> response =
        http.postJson(PATH_MEMBER_PROFILES, account.token(), Map.of("name", "小张"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，修改档案是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksUpdate() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profup" + suffix(), true);

    HttpResponse<String> response =
        http.putJson(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID(), account.token(), Map.of("name", "小张"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，归档档案是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksArchive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profar" + suffix(), true);

    HttpResponse<String> response =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID() + "/archive", account.token(), Map.of());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，取消归档是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksUnarchive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profun" + suffix(), true);

    HttpResponse<String> response =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID() + "/unarchive",
            account.token(),
            Map.of());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("必须先改密码时，删除档案是 403、ACC_PASSWORD_CHANGE_REQUIRED（FAM-I02）")
  void mustChangePasswordBlocksDelete() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("profde" + suffix(), true);

    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + UUID.randomUUID(), account.token(), Map.of());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  // ---------------------------------------------------------------- PROF-I02：列表和次序

  @Test
  @DisplayName("档案列表：状态正常的在前、已归档的在后，各自按创建时间、标识，字段齐全（PROF-I02）")
  void listOrdersActiveFirstAndArchivedLast() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profli" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("proflil" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID zhangMembershipId = membershipIdOf(zhang.userId(), familyId);
    // 老张最早创建且已归档：归档的排在最后（创建时间比三个正常的都早，若不按状态分组它会排最前）
    UUID laoZhangId = testFamilies.addMemberProfile(familyId, null, "老张");
    archiveProfile(laoZhangId);
    // 冻结的时钟下造数之间拨一点时间：次序断言按创建时间、标识，时钟不动就落到标识的随机位上
    TestClock.advance(Duration.ofMillis(10));
    UUID zhangSanId = testFamilies.addMemberProfile(familyId, zhangMembershipId, "张三");
    TestClock.advance(Duration.ofMillis(10));
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    TestClock.advance(Duration.ofMillis(10));
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, li.token());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items).hasSize(3);
    assertThat(items)
        .extracting(item -> item.get("name"))
        .as("状态正常的在前，按创建时间、标识")
        .containsExactly("张三", "李四", "小张");
    assertThat(items.get(0).get("id")).isEqualTo(zhangSanId.toString());
    assertThat(items.get(1).get("id")).isEqualTo(liSiId.toString());
    assertThat(items.get(2).get("id")).isEqualTo(xiaoZhangId.toString());
    for (int i = 0; i < items.size(); i++) {
      Map<String, Object> item = items.get(i);
      assertThat(item.get("relationship")).as("第 %d 项的关系", i).isEqualTo("OTHER");
      assertThat(item.get("birthDate")).as("第 %d 项的出生日期（夹具没填）", i).isNull();
      assertThat(item.get("status")).as("第 %d 项的状态", i).isEqualTo("ACTIVE");
      assertThat(item.get("createdAt")).as("第 %d 项的创建时间", i).isNotNull();
      assertThat(item.get("updatedAt")).as("第 %d 项的修改时间", i).isNotNull();
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> zhangSanMember = (Map<String, Object>) items.get(0).get("member");
    assertThat(zhangSanMember.get("userId")).isEqualTo(zhang.userId().toString());
    assertThat(zhangSanMember.get("nickname")).isEqualTo(defaultNicknameOf(zhang.userId()));
    assertThat(zhangSanMember.get("username")).isEqualTo(zhang.username());
    @SuppressWarnings("unchecked")
    Map<String, Object> liSiMember = (Map<String, Object>) items.get(1).get("member");
    assertThat(liSiMember.get("userId")).isEqualTo(li.userId().toString());
    assertThat(liSiMember.get("nickname")).isEqualTo(defaultNicknameOf(li.userId()));
    assertThat(liSiMember.get("username")).isEqualTo(li.username());
    assertThat(items.get(2).get("member")).as("小张没有绑定，member 是空").isNull();

    HttpResponse<String> withArchived =
        http.get(PATH_MEMBER_PROFILES + "?includeArchived=true", li.token());
    assertThat(withArchived.statusCode()).isEqualTo(200);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> allItems =
        (List<Map<String, Object>>) readMap(withArchived).get("items");
    assertThat(allItems).hasSize(4);
    assertThat(allItems)
        .extracting(item -> item.get("name"))
        .as("已归档的排最后（老张创建得最早）")
        .containsExactly("张三", "李四", "小张", "老张");
    assertThat(allItems.get(3).get("status")).isEqualTo("ARCHIVED");
    assertThat(allItems.get(3).get("member")).as("老张没有绑定").isNull();
  }

  // ---------------------------------------------------------------- PROF-I03：移除后绑定解空

  @Test
  @DisplayName("li 被移除后再取列表：李四的 member 是空，档案还在（PROF-I03）")
  void removedMembersProfileKeepsButUnbound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profrm" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("profrml" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID zhangSanId =
        testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    // 冻结的时钟下造数之间拨一点时间：断言次序按创建时间、标识，时钟不动就落到标识的随机位上
    TestClock.advance(Duration.ofMillis(10));
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");

    HttpResponse<String> removed =
        http.delete(
            "/api/v1/families/current/memberships/" + liMembershipId, zhang.token(), Map.of());
    assertThat(removed.statusCode()).as("前置：移除成功").isEqualTo(204);

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, zhang.token());

    assertThat(response.statusCode()).isEqualTo(200);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) readMap(response).get("items");
    assertThat(items)
        .extracting(item -> item.get("id"))
        .containsExactly(zhangSanId.toString(), liSiId.toString());
    assertThat(items.get(0).get("member")).as("张三还绑着 zhang").isNotNull();
    assertThat(items.get(1).get("member")).as("李四的绑定为空").isNull();
  }

  // ---------------------------------------------------------------- PROF-I04、I05：新增的正常路径

  @Test
  @DisplayName("新增档案：201，姓名去空白、关系、出生日期、状态、member 都对（PROF-I04）")
  void createReturnsAllFields() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profcr" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response =
        http.postJson(
            PATH_MEMBER_PROFILES,
            zhang.token(),
            Map.of("name", " 小张 ", "relationship", "CHILD", "birthDate", "2018-05-06"));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat((String) body.get("id")).isNotBlank();
    assertThat(body.get("name")).isEqualTo("小张");
    assertThat(body.get("relationship")).isEqualTo("CHILD");
    assertThat(body.get("birthDate")).isEqualTo("2018-05-06");
    assertThat(body.get("status")).isEqualTo("ACTIVE");
    assertThat(body.get("member")).as("新建的档案没有绑定").isNull();
    assertThat(body.get("createdAt")).isNotNull();
    assertThat(body.get("updatedAt")).isNotNull();
    assertThat(profileNameOf(familyId, "小张")).isEqualTo("小张");
  }

  @Test
  @DisplayName("新增档案：不带 relationship 缺省 OTHER；出生日期正好是今天能建（PROF-I05）")
  void createDefaultsRelationshipAndAllowsBirthDateOfToday() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profdf" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> withoutRelationship =
        http.postJson(PATH_MEMBER_PROFILES, zhang.token(), Map.of("name", "小张"));
    HttpResponse<String> bornToday =
        http.postJson(
            PATH_MEMBER_PROFILES,
            zhang.token(),
            Map.of("name", "小张甲", "birthDate", TODAY.toString()));

    assertThat(withoutRelationship.statusCode()).isEqualTo(201);
    assertThat(readMap(withoutRelationship).get("relationship")).isEqualTo("OTHER");
    assertThat(bornToday.statusCode()).as("响应正文：%s", bornToday.body()).isEqualTo(201);
    assertThat(readMap(bornToday).get("birthDate")).isEqualTo(TODAY.toString());
    assertThat(countOfProfiles(familyId)).isEqualTo(2);
  }

  // ---------------------------------------------------------------- PROF-I06 的集成行：出生日期晚于今天

  @Test
  @DisplayName("新增档案的出生日期是明天：422 VALIDATION_FAILED，明细 birthDate、AFTER_TODAY（PROF-I06；边缘的几行在切片测试）")
  void createWithBirthDateOfTomorrowIsRejectedByAggregate() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profbt" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");

    HttpResponse<String> response =
        http.postJson(
            PATH_MEMBER_PROFILES,
            zhang.token(),
            Map.of("name", "小张", "birthDate", TOMORROW.toString()));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("birthDate");
    assertThat(body.details().get(0).code()).isEqualTo("AFTER_TODAY");
    assertThat(countOfProfiles(familyId)).as("没有写进去").isZero();
  }

  // ---------------------------------------------------------------- PROF-I07：档案上限

  @Test
  @DisplayName("已有 19 个档案时新增：第 20 个 201，第 21 个 422 ACC_PROFILE_LIMIT_EXCEEDED（PROF-I07）")
  void createBlocksAtTwentyProfiles() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("proflt" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    for (int i = 1; i <= 19; i++) {
      testFamilies.addMemberProfile(familyId, null, "成员" + i);
    }

    HttpResponse<String> twentieth =
        http.postJson(PATH_MEMBER_PROFILES, zhang.token(), Map.of("name", "小张"));
    HttpResponse<String> twentyFirst =
        http.postJson(PATH_MEMBER_PROFILES, zhang.token(), Map.of("name", "小张甲"));

    assertThat(twentieth.statusCode()).as("响应正文：%s", twentieth.body()).isEqualTo(201);
    ErrorResponse body = http.assertError(twentyFirst, 422, "ACC_PROFILE_LIMIT_EXCEEDED");
    assertThat(body.details()).isNotNull();
    assertThat(countOfProfiles(familyId)).as("只有第 20 个写进去了").isEqualTo(20);
  }

  // ---------------------------------------------------------------- PROF-I08：成员也能增改档案

  @Test
  @DisplayName("成员新增、修改、归档、取消归档、删除档案都成功（PROF-I08）")
  void memberCanManageProfiles() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profmb" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("profmbl" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> created =
        http.postJson(PATH_MEMBER_PROFILES, li.token(), Map.of("name", "小张"));
    assertThat(created.statusCode()).as("成员能新增（响应正文：%s）", created.body()).isEqualTo(201);
    UUID profileId = UUID.fromString((String) readMap(created).get("id"));

    HttpResponse<String> updated =
        http.putJson(PATH_MEMBER_PROFILES + "/" + profileId, li.token(), Map.of("name", "小张甲"));
    HttpResponse<String> archived =
        http.postNoBody(PATH_MEMBER_PROFILES + "/" + profileId + "/archive", li.token(), Map.of());
    HttpResponse<String> unarchived =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + profileId + "/unarchive", li.token(), Map.of());
    HttpResponse<String> deleted =
        http.delete(PATH_MEMBER_PROFILES + "/" + profileId, li.token(), Map.of());

    assertThat(updated.statusCode()).as("成员能修改").isEqualTo(200);
    assertThat(archived.statusCode()).as("成员能归档").isEqualTo(200);
    assertThat(unarchived.statusCode()).as("成员能取消归档").isEqualTo(200);
    assertThat(deleted.statusCode()).as("成员能删除").isEqualTo(204);
    assertThat(countOfProfiles(familyId)).isZero();
  }

  // ---------------------------------------------------------------- PROF-I09、I10：修改

  @Test
  @DisplayName("修改是整体替换：没带的字段按缺省值和空写回去，绑定和状态不变（PROF-I09）")
  void updateReplacesWholeProfile() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profup" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    HttpResponse<String> created =
        http.postJson(
            PATH_MEMBER_PROFILES,
            zhang.token(),
            Map.of("name", "小张", "relationship", "CHILD", "birthDate", "2018-05-06"));
    UUID profileId = UUID.fromString((String) readMap(created).get("id"));

    HttpResponse<String> response =
        http.putJson(PATH_MEMBER_PROFILES + "/" + profileId, zhang.token(), Map.of("name", "小张"));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("id")).isEqualTo(profileId.toString());
    assertThat(body.get("name")).isEqualTo("小张");
    assertThat(body.get("relationship")).as("整体替换：没带的关系落缺省值").isEqualTo("OTHER");
    assertThat(body.get("birthDate")).as("整体替换：没带的出生日期清空").isNull();
    assertThat(body.get("status")).as("状态不变").isEqualTo("ACTIVE");
    assertThat(body.get("member")).as("绑定不变（本来就没有）").isNull();
  }

  @Test
  @DisplayName("修改的出生日期晚于今天：422 VALIDATION_FAILED，明细 birthDate、AFTER_TODAY（PROF-I10；21 个字的行在切片测试）")
  void updateWithBirthDateOfTomorrowIsRejectedByAggregate() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profut" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    HttpResponse<String> created =
        http.postJson(PATH_MEMBER_PROFILES, zhang.token(), Map.of("name", "小张"));
    UUID profileId = UUID.fromString((String) readMap(created).get("id"));

    HttpResponse<String> response =
        http.putJson(
            PATH_MEMBER_PROFILES + "/" + profileId,
            zhang.token(),
            Map.of("name", "小张", "birthDate", TOMORROW.toString()));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("birthDate");
    assertThat(body.details().get(0).code()).isEqualTo("AFTER_TODAY");
    assertThat(profileNameOf(familyId, "小张")).as("档案没有变").isEqualTo("小张");
  }

  // ---------------------------------------------------------------- PROF-I11、I16、I20：不在本家庭的是 404

  @Test
  @DisplayName("修改别的家庭的档案和不存在的标识：都是 404（PROF-I11）")
  void updatingOutOfFamilyProfilesIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profno" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount zhao = testAccounts.create("profnoz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    UUID laoLiId = testFamilies.addMemberProfile(otherFamilyId, null, "老李");

    HttpResponse<String> inOtherFamily =
        http.putJson(PATH_MEMBER_PROFILES + "/" + laoLiId, zhang.token(), Map.of("name", "改的"));
    HttpResponse<String> unknown =
        http.putJson(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID(), zhang.token(), Map.of("name", "改的"));

    http.assertError(inOtherFamily, 404, "NOT_FOUND");
    http.assertError(unknown, 404, "NOT_FOUND");
    assertThat(profileNameOf(otherFamilyId, "老李")).as("老李没有变").isEqualTo("老李");
  }

  @Test
  @DisplayName("归档别的家庭的档案和不存在的标识：都是 404（PROF-I16）")
  void archivingOutOfFamilyProfilesIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profna" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount zhao = testAccounts.create("profanz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    UUID laoLiId = testFamilies.addMemberProfile(otherFamilyId, null, "老李");

    HttpResponse<String> inOtherFamily =
        http.postNoBody(PATH_MEMBER_PROFILES + "/" + laoLiId + "/archive", zhang.token(), Map.of());
    HttpResponse<String> unknown =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + UUID.randomUUID() + "/archive", zhang.token(), Map.of());

    http.assertError(inOtherFamily, 404, "NOT_FOUND");
    http.assertError(unknown, 404, "NOT_FOUND");
    assertThat(profileStatusOf(laoLiId)).as("老李没有变").isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("删除别的家庭的档案：404，老李还在（PROF-I20）")
  void deletingOutOfFamilyProfileIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profnd" + suffix());
    testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount zhao = testAccounts.create("profndz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    UUID laoLiId = testFamilies.addMemberProfile(otherFamilyId, null, "老李");

    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + laoLiId, zhang.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(countOf("member_profiles", "id", laoLiId)).as("老李还在").isEqualTo(1);
  }

  // ---------------------------------------------------------------- PROF-I12：已归档的也能改

  @Test
  @DisplayName("修改已归档的档案：200，状态还是 ARCHIVED（PROF-I12）")
  void updateArchivedProfileKeepsStatus() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profar" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID laoZhangId = testFamilies.addMemberProfile(familyId, null, "老张");
    archiveProfile(laoZhangId);

    HttpResponse<String> response =
        http.putJson(
            PATH_MEMBER_PROFILES + "/" + laoZhangId, zhang.token(), Map.of("name", "老张新名"));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("name")).isEqualTo("老张新名");
    assertThat(body.get("status")).isEqualTo("ARCHIVED");
    assertThat(profileStatusOf(laoZhangId)).isEqualTo("ARCHIVED");
  }

  // ---------------------------------------------------------------- PROF-I13 到 I15：归档和取消归档

  @Test
  @DisplayName("归档：200、状态 ARCHIVED，流水还引用着它，默认列表没有、带归档的有（PROF-I13）")
  void archiveKeepsTransactionReference() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profa" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    UUID transactionId =
        recordExpenseWithProfile(familyLedgerId, cash.getId(), dining, xiaoZhangId, zhang.userId());

    HttpResponse<String> response =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/archive", zhang.token(), Map.of());

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    assertThat(readMap(response).get("status")).isEqualTo("ARCHIVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT member_profile_id FROM transactions WHERE id = ?::uuid",
                String.class,
                transactionId.toString()))
        .as("那一笔流水的成员档案还是小张")
        .isEqualTo(xiaoZhangId.toString());
    // 归档之后那一笔流水的详情里成员还是小张、姓名还是“小张”（PROF-I13 的响应那一半，交易接口在 Task 9 带上了成员字段）
    Map<String, Object> transaction =
        readMap(
            http.get(
                "/api/v1/ledgers/" + familyLedgerId + "/transactions/" + transactionId,
                zhang.token()));
    assertThat(transaction.get("memberProfileId")).isEqualTo(xiaoZhangId.toString());
    assertThat(transaction.get("memberProfileName")).isEqualTo("小张");
    HttpResponse<String> defaultList = http.get(PATH_MEMBER_PROFILES, zhang.token());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> defaultItems =
        (List<Map<String, Object>>) readMap(defaultList).get("items");
    assertThat(defaultItems).as("默认列表里没有小张").isEmpty();
    HttpResponse<String> withArchived =
        http.get(PATH_MEMBER_PROFILES + "?includeArchived=true", zhang.token());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> allItems =
        (List<Map<String, Object>>) readMap(withArchived).get("items");
    assertThat(allItems)
        .extracting(item -> item.get("id"))
        .as("带归档的有小张")
        .containsExactly(xiaoZhangId.toString());
  }

  @Test
  @DisplayName("归档绑定中的档案是 422 ACC_PROFILE_IN_USE，状态不变（PROF-I14）")
  void archivingBoundProfileIsBlocked() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profb" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("profbl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");

    HttpResponse<String> response =
        http.postNoBody(PATH_MEMBER_PROFILES + "/" + liSiId + "/archive", zhang.token(), Map.of());

    ErrorResponse body = http.assertError(response, 422, "ACC_PROFILE_IN_USE");
    assertThat(body.details()).isNotNull();
    assertThat(profileStatusOf(liSiId)).as("状态不变").isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("取消归档：200、ACTIVE；对已归档的再归档、对正常的再取消归档都是 200 且状态不变（PROF-I15）")
  void unarchiveAndIdempotentTransitions() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profua" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");
    archiveProfile(xiaoZhangId);
    String archivePath = PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/archive";
    String unarchivePath = PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/unarchive";

    HttpResponse<String> unarchived = http.postNoBody(unarchivePath, zhang.token(), Map.of());
    assertThat(unarchived.statusCode()).as("响应正文：%s", unarchived.body()).isEqualTo(200);
    assertThat(readMap(unarchived).get("status")).as("第一个：取消归档后是 ACTIVE").isEqualTo("ACTIVE");

    HttpResponse<String> archived = http.postNoBody(archivePath, zhang.token(), Map.of());
    assertThat(archived.statusCode()).as("归档回去").isEqualTo(200);
    Instant updatedAtAfterArchive = Instant.parse((String) readMap(archived).get("updatedAt"));
    // 时钟推进一下：已经是目标状态时若仍写了一次，修改时间会变（冻结时钟下比不出来）
    TestClock.advance(Duration.ofMillis(10));

    HttpResponse<String> archivedAgain = http.postNoBody(archivePath, zhang.token(), Map.of());
    assertThat(archivedAgain.statusCode()).as("对已归档的再归档：200").isEqualTo(200);
    assertThat(readMap(archivedAgain).get("status")).isEqualTo("ARCHIVED");
    assertThat(Instant.parse((String) readMap(archivedAgain).get("updatedAt")))
        .as("已经是目标状态时不做任何事，修改时间不变")
        .isEqualTo(updatedAtAfterArchive);

    HttpResponse<String> unarchivedBack = http.postNoBody(unarchivePath, zhang.token(), Map.of());
    assertThat(unarchivedBack.statusCode()).isEqualTo(200);
    Instant updatedAtAfterUnarchive =
        Instant.parse((String) readMap(unarchivedBack).get("updatedAt"));
    TestClock.advance(Duration.ofMillis(10));
    HttpResponse<String> unarchivedAgain = http.postNoBody(unarchivePath, zhang.token(), Map.of());
    assertThat(unarchivedAgain.statusCode()).as("对正常的再取消归档：200").isEqualTo(200);
    assertThat(readMap(unarchivedAgain).get("status")).isEqualTo("ACTIVE");
    assertThat(Instant.parse((String) readMap(unarchivedAgain).get("updatedAt")))
        .as("已经是目标状态时不做任何事，修改时间不变")
        .isEqualTo(updatedAtAfterUnarchive);
  }

  // ---------------------------------------------------------------- PROF-I17 到 I19：删除

  @Test
  @DisplayName("删除没有绑定、名下没有交易的档案：204，库里没有这一行，再取是 404（PROF-I17）")
  void deleteRemovesProfilePhysically() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profdl" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");

    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + xiaoZhangId, zhang.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(countOf("member_profiles", "id", xiaoZhangId)).as("库里没有这一行").isZero();
    HttpResponse<String> fetched =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/archive", zhang.token(), Map.of());
    http.assertError(fetched, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("删除名下有已删除、还没清除的流水的档案是 422 ACC_PROFILE_IN_USE，行还在（PROF-I18）")
  void deleteBlockedByDeletedTransaction() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profdt" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "0", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    UUID transactionId =
        recordExpenseWithProfile(familyLedgerId, cash.getId(), dining, xiaoZhangId, zhang.userId());
    Transaction transaction =
        transactionRepository.findByLedgerIdAndId(familyLedgerId, transactionId).orElseThrow();
    transaction.delete(Instant.now(clock), zhang.userId());
    transactionRepository.save(transaction);

    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + xiaoZhangId, zhang.token(), Map.of());

    ErrorResponse body = http.assertError(response, 422, "ACC_PROFILE_IN_USE");
    assertThat(body.details()).isNotNull();
    assertThat(countOf("member_profiles", "id", xiaoZhangId))
        .as("行还在（含已删除未清除的流水，GR-19）")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("删除绑定中的档案是 422 ACC_PROFILE_IN_USE（PROF-I19）")
  void deleteBlockedByBinding() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profdb" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("profdbl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");

    HttpResponse<String> response =
        http.delete(PATH_MEMBER_PROFILES + "/" + liSiId, zhang.token(), Map.of());

    http.assertError(response, 422, "ACC_PROFILE_IN_USE");
    assertThat(countOf("member_profiles", "id", liSiId)).isEqualTo(1);
  }

  // ---------------------------------------------------------------- PROF-I21、I23：档案和成员的联动

  @Test
  @DisplayName("创建家庭后取列表：恰好一项，姓名是创建人的昵称、关系 SELF、member 是创建人（PROF-I21）")
  void creatorProfileIsSelfAndBound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profps" + suffix());
    HttpResponse<String> created =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
    assertThat(created.statusCode()).as("前置：家庭建好").isEqualTo(201);

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, zhang.token());

    assertThat(response.statusCode()).isEqualTo(200);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) readMap(response).get("items");
    assertThat(items).hasSize(1);
    Map<String, Object> item = items.get(0);
    assertThat(item.get("name")).isEqualTo(defaultNicknameOf(zhang.userId()));
    assertThat(item.get("relationship")).isEqualTo("SELF");
    @SuppressWarnings("unchecked")
    Map<String, Object> member = (Map<String, Object>) item.get("member");
    assertThat(member.get("userId")).isEqualTo(zhang.userId().toString());
    assertThat(member.get("nickname")).isEqualTo(defaultNicknameOf(zhang.userId()));
    assertThat(member.get("username")).isEqualTo(zhang.username());
  }

  @Test
  @DisplayName("创建人转让并退出后：张三的关系还是 SELF，member 是空（PROF-I23）")
  void creatorLeavingKeepsSelfRelationship() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("proftr" + suffix());
    HttpResponse<String> created =
        http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
    UUID familyId = UUID.fromString((String) readMap(created).get("id"));
    TestAccounts.TestAccount li = testAccounts.create("proftrl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    HttpResponse<String> transferred =
        http.putJson(
            "/api/v1/families/current/admin",
            zhang.token(),
            Map.of("membershipId", liMembershipId));
    assertThat(transferred.statusCode()).as("前置：转让成功").isEqualTo(200);
    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", zhang.token(), Map.of());
    assertThat(left.statusCode()).as("前置：zhang 退出成功").isEqualTo(204);

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, li.token());

    assertThat(response.statusCode()).isEqualTo(200);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) readMap(response).get("items");
    assertThat(items).hasSize(1);
    Map<String, Object> item = items.get(0);
    assertThat(item.get("relationship")).as("创建人退出后档案的关系不变").isEqualTo("SELF");
    assertThat(item.get("member")).as("创建人退出后绑定为空").isNull();
  }

  // ---------------------------------------------------------------- 只读的成员（GR-05，控制者的裁决，没有用例编号）

  @Test
  @DisplayName("只读的成员不能增改档案（GR-05）：五个写接口都是 403，列表照常")
  void readOnlyMemberCanOnlyList() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("profro" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("profrol" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");
    jdbcTemplate.update(
        "UPDATE family_memberships SET role = 'READ_ONLY' WHERE id = ?::uuid",
        liMembershipId.toString());

    HttpResponse<String> created =
        http.postJson(PATH_MEMBER_PROFILES, li.token(), Map.of("name", "新档案"));
    HttpResponse<String> updated =
        http.putJson(PATH_MEMBER_PROFILES + "/" + xiaoZhangId, li.token(), Map.of("name", "改的"));
    HttpResponse<String> archived =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/archive", li.token(), Map.of());
    HttpResponse<String> unarchived =
        http.postNoBody(
            PATH_MEMBER_PROFILES + "/" + xiaoZhangId + "/unarchive", li.token(), Map.of());
    HttpResponse<String> deleted =
        http.delete(PATH_MEMBER_PROFILES + "/" + xiaoZhangId, li.token(), Map.of());
    HttpResponse<String> list = http.get(PATH_MEMBER_PROFILES, li.token());

    http.assertError(created, 403, "FORBIDDEN");
    http.assertError(updated, 403, "FORBIDDEN");
    http.assertError(archived, 403, "FORBIDDEN");
    http.assertError(unarchived, 403, "FORBIDDEN");
    http.assertError(deleted, 403, "FORBIDDEN");
    assertThat(list.statusCode()).as("只读的成员能看列表").isEqualTo(200);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) readMap(list).get("items");
    assertThat(items)
        .extracting(item -> item.get("id"))
        .as("列表里还是那份档案")
        .containsExactly(xiaoZhangId.toString());
    assertThat(profileNameOf(familyId, "小张")).as("写接口都没有生效").isEqualTo("小张");
    assertThat(profileStatusOf(xiaoZhangId)).isEqualTo("ACTIVE");
    assertThat(countOfProfiles(familyId)).isEqualTo(1);
  }

  // ---------------------------------------------------------------- PER-I15、I16 的第二段：隔离

  @Test
  @DisplayName("别的家庭的管理员取档案列表：只有 F2 的档案，没有 F1 的任何数据（PER-I15 的第二段）")
  void otherFamilysAdminSeesOnlyOwnProfiles() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("ferp" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("ferpl" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    TestAccounts.TestAccount zhao = testAccounts.create("ferpz" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    TestAccounts.TestAccount qian = testAccounts.create("ferpq" + suffix());
    UUID qianMembershipId = testFamilies.addMember(otherFamilyId, qian.userId());
    testFamilies.addMemberProfile(otherFamilyId, qianMembershipId, "钱五");

    HttpResponse<String> response = http.get(PATH_MEMBER_PROFILES, zhao.token());

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items).extracting(item -> item.get("name")).as("只有 F2 的档案").containsExactly("钱五");
    assertThat(body.toString()).as("没有 F1 的任何档案和成员").doesNotContain("张三", "李四");
    assertThat(body.toString()).doesNotContain(zhang.userId().toString(), li.userId().toString());
  }

  @Test
  @DisplayName("已退出的人取档案列表、改档案都是 404，李四没有变（PER-I16 的第二段）")
  void leftMemberGetsNotFoundOnProfileEndpoints() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("ferq" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("ferql" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");

    HttpResponse<String> left =
        http.delete("/api/v1/families/current/memberships/me", li.token(), Map.of());
    assertThat(left.statusCode()).as("前置：li 已退出").isEqualTo(204);
    HttpResponse<String> list = http.get(PATH_MEMBER_PROFILES, li.token());
    HttpResponse<String> updated =
        http.putJson(PATH_MEMBER_PROFILES + "/" + liSiId, li.token(), Map.of("name", "改名"));

    http.assertError(list, 404, "NOT_FOUND");
    http.assertError(updated, 404, "NOT_FOUND");
    assertThat(profileNameOf(familyId, "李四")).as("李四没有变").isEqualTo("李四");
  }

  // ---------------------------------------------------------------- 造数和断言的辅助

  /** 把一份档案归档（FS-ACC-06 处理逻辑第 2 步，不经接口）：夹具造的档案读出来归档再存回去。 */
  private void archiveProfile(UUID profileId) {
    MemberProfile profile = memberProfileRepository.findById(profileId).orElseThrow();
    profile.archive(Instant.now(clock));
    memberProfileRepository.save(profile);
  }

  /** 在家庭账本里记一笔带成员档案的支出（直接经聚合和仓储保存；成员档案的接口规则在 Task 9 才有）。 */
  private UUID recordExpenseWithProfile(
      UUID ledgerId, UUID accountId, UUID categoryId, UUID profileId, UUID createdBy) {
    return transactionRepository
        .save(
            Transaction.record(
                idGenerator.next(),
                ledgerId,
                TransactionType.EXPENSE,
                Money.of("12.50", "CNY"),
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
                Instant.now(clock)))
        .getId();
  }

  /** 一个家庭里指定姓名的档案的姓名（造数和断言辅助：查库，不经接口）。 */
  private String profileNameOf(UUID familyId, String name) {
    return jdbcTemplate.queryForObject(
        "SELECT name FROM member_profiles WHERE family_id = ?::uuid AND name = ?",
        String.class,
        familyId.toString(),
        name);
  }

  /** 一份档案的状态（查库）。 */
  private String profileStatusOf(UUID profileId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM member_profiles WHERE id = ?::uuid",
        String.class,
        profileId.toString());
  }

  /** 一个家庭的档案数（含已归档的）。 */
  private int countOfProfiles(UUID familyId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM member_profiles WHERE family_id = ?::uuid",
            Integer.class,
            familyId.toString());
    return count == null ? 0 : count;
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

  /** TestAccounts 造的账号昵称是缺省值：“用户”加标识的后四位（Q-36 默认处理第 5 条）。 */
  private static String defaultNicknameOf(UUID userId) {
    String idString = userId.toString();
    return "用户" + idString.substring(idString.length() - 4);
  }

  /** 一个账本里指定名称的预置分类的标识（照 FamilyEndpointsIntegrationTest.presetCategoryId 的写法）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }

  /** 响应的正文解析成键值对。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }
}
