package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * 家庭账本上的角色和隔离（PER-I10、PER-I12 到 PER-I14，GR-05、GR-02、GR-01、GR-03； 见 test-cases/账本与权限.md 第 2.3、2.4
 * 节）： 成员在家庭账本里能管账户、分类、标签、取默认值； 个人账本对别的家庭成员是 403；没有家庭的人和别的家庭的管理员对别人的家庭账本也是 403，账本里没有变化。
 *
 * <p>这些接口（账户、分类、标签、流水）是 F-002、F-003 就有的，权限判定经 {@code LedgerAccessService} 在 Task 3
 * 已经认家庭成员的角色，这里用夹具建好的家庭对着真实的库核对。用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class FamilyLedgerAccessIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-27 18 点，账本时区的今天是 2026-12-28（GR-26）。 */
  private static final Instant DECEMBER_27_EVENING = Instant.parse("2026-12-27T18:00:00Z");

  /** 记一笔用的交易日期和账户的期初日期：都在拨动的“今天”之前。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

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

  @Test
  @DisplayName("成员在家庭账本里能管账户、分类、标签、取默认值（PER-I10）")
  void memberManagesFamilyLedgerData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fer10z" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    TestAccounts.TestAccount li = testAccounts.create("fer10l" + suffix());
    testFamilies.addMember(familyId, li.userId());

    HttpResponse<String> createdAccount =
        http.postJson(
            accountsPath(familyLedgerId),
            li.token(),
            Map.of(
                "name",
                "储蓄罐",
                "type",
                "CASH",
                "openingBalance",
                "0",
                "openingDate",
                DEC_1.toString()));
    HttpResponse<String> renamedAccount =
        http.putJson(
            accountPath(familyLedgerId, cash.getId()),
            li.token(),
            Map.of(
                "name", "零钱",
                "type", "CASH",
                "currency", "CNY",
                "icon", "wallet",
                "sortOrder", 1,
                "openingBalance", "100",
                "openingDate", DEC_1.toString()));
    HttpResponse<String> createdCategory =
        http.postJson(
            categoriesPath(familyLedgerId), li.token(), Map.of("type", "EXPENSE", "name", "自留地"));
    HttpResponse<String> createdTag =
        http.postJson(tagsPath(familyLedgerId), li.token(), Map.of("name", "可报销"));
    HttpResponse<String> defaults =
        http.get("/api/v1/ledgers/" + familyLedgerId + "/transaction-defaults", li.token());

    assertThat(createdAccount.statusCode()).as("响应正文：%s", createdAccount.body()).isEqualTo(201);
    assertThat(renamedAccount.statusCode()).as("响应正文：%s", renamedAccount.body()).isEqualTo(200);
    assertThat(createdCategory.statusCode()).as("响应正文：%s", createdCategory.body()).isEqualTo(201);
    assertThat(createdTag.statusCode()).as("响应正文：%s", createdTag.body()).isEqualTo(201);
    assertThat(defaults.statusCode()).as("响应正文：%s", defaults.body()).isEqualTo(200);
  }

  @Test
  @DisplayName("zhang 访问成员 li 的个人账本：七个读接口都是 403，正文里没有任何数据；账本列表里没有 Pl（PER-I12）")
  void familyAdminCannotReadMembersPersonalLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fer12z" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("fer12l" + suffix());
    testFamilies.addMember(familyId, li.userId());
    Account cash =
        testAccounts.createAccount(
            li.ledgerId(), li.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    UUID dining = presetCategoryId(li.ledgerId(), "餐饮");
    testAccounts.recordExpense(li.ledgerId(), li.userId(), cash.getId(), dining, "12.50", DEC_20);
    List<String> readPaths =
        List.of(
            "/api/v1/ledgers/" + li.ledgerId(),
            "/api/v1/ledgers/" + li.ledgerId() + "/transactions",
            "/api/v1/ledgers/" + li.ledgerId() + "/transactions/" + UUID.randomUUID(),
            "/api/v1/ledgers/" + li.ledgerId() + "/transaction-defaults",
            "/api/v1/ledgers/" + li.ledgerId() + "/accounts",
            "/api/v1/ledgers/" + li.ledgerId() + "/categories",
            "/api/v1/ledgers/" + li.ledgerId() + "/tags");

    List<HttpResponse<String>> responses = new ArrayList<>();
    for (String path : readPaths) {
      responses.add(http.get(path, zhang.token()));
    }
    HttpResponse<String> ledgers = http.get("/api/v1/ledgers", zhang.token());

    for (int i = 0; i < responses.size(); i++) {
      http.assertError(responses.get(i), 403, "FORBIDDEN");
      assertThat(http.bodyKeys(responses.get(i)))
          .as("第 %d 个接口的正文里没有任何数据", i + 1)
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    Map<String, Object> ledgerList = readMap(ledgers);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) ledgerList.get("items");
    assertThat(items).hasSize(2);
    assertThat(ledgerList.get("currentLedgerId")).isNotNull();
    assertThat(ledgerList.toString())
        .as("账本列表里只有 Pz 和 P，没有 Pl")
        .doesNotContain(li.ledgerId().toString());
    assertThat(ledgerList.toString()).contains(familyLedgerId.toString());
  }

  @Test
  @DisplayName("成员读管理员的个人账本、管理员往成员的个人账本里写：都是 403，两边的账本里没有多出来的东西（PER-I13）")
  void personalLedgerDataStaysUntouchedAcrossMembers() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fer13z" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("fer13l" + suffix());
    testFamilies.addMember(familyId, li.userId());
    Account zhangCash =
        testAccounts.createAccount(
            zhang.ledgerId(), zhang.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    UUID zhangDining = presetCategoryId(zhang.ledgerId(), "餐饮");
    testAccounts.recordExpense(
        zhang.ledgerId(), zhang.userId(), zhangCash.getId(), zhangDining, "3.00", DEC_20);
    Account liCash =
        testAccounts.createAccount(
            li.ledgerId(), li.userId(), "现金", AccountType.CASH, null, "50", DEC_1);
    UUID liDining = presetCategoryId(li.ledgerId(), "餐饮");
    testAccounts.recordExpense(
        li.ledgerId(), li.userId(), liCash.getId(), liDining, "4.00", DEC_20);

    HttpResponse<String> liReadsZhangTransactions =
        http.get("/api/v1/ledgers/" + zhang.ledgerId() + "/transactions", li.token());
    HttpResponse<String> liReadsZhangAccounts =
        http.get("/api/v1/ledgers/" + zhang.ledgerId() + "/accounts", li.token());
    HttpResponse<String> zhangWritesLiAccount =
        http.postJson(
            accountsPath(li.ledgerId()),
            zhang.token(),
            Map.of(
                "name",
                "偷偷建的",
                "type",
                "CASH",
                "openingBalance",
                "0",
                "openingDate",
                DEC_1.toString()));
    HttpResponse<String> zhangWritesLiTransaction =
        http.postRaw(
            "/api/v1/ledgers/" + li.ledgerId() + "/transactions",
            zhang.token(),
            expenseBody(UUID.randomUUID(), UUID.randomUUID(), "9.99", DEC_20.toString()),
            Map.of(
                HttpHeaders.CONTENT_TYPE,
                "application/json",
                "Idempotency-Key",
                UUID.randomUUID().toString()));

    http.assertError(liReadsZhangTransactions, 403, "FORBIDDEN");
    http.assertError(liReadsZhangAccounts, 403, "FORBIDDEN");
    http.assertError(zhangWritesLiAccount, 403, "FORBIDDEN");
    http.assertError(zhangWritesLiTransaction, 403, "FORBIDDEN");
    assertThat(countOf("accounts", "ledger_id", li.ledgerId())).as("Pl 里没有多出来的账户").isEqualTo(1);
    assertThat(countOf("transactions", "ledger_id", li.ledgerId())).as("Pl 里没有多出来的流水").isEqualTo(1);
    assertThat(countOf("transactions", "ledger_id", zhang.ledgerId())).as("Pz 里的流水都在").isEqualTo(1);
  }

  @Test
  @DisplayName("没有家庭的人和别的家庭的管理员对 P 的一切请求都是 403，P 里没有变化（PER-I14）")
  void outsidersCannotTouchFamilyLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("fer14z" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "100", DEC_1);
    UUID dining = presetCategoryId(familyLedgerId, "餐饮");
    testAccounts.recordExpense(
        familyLedgerId, zhang.userId(), cash.getId(), dining, "12.50", DEC_20);
    TestAccounts.TestAccount wang = testAccounts.create("fer14w" + suffix());
    TestAccounts.TestAccount zhao = testAccounts.create("fer14c" + suffix());
    testFamilies.createFamily(zhao.userId(), "李家");
    List<String> readPaths =
        List.of(
            "/api/v1/ledgers/" + familyLedgerId,
            "/api/v1/ledgers/" + familyLedgerId + "/transactions",
            "/api/v1/ledgers/" + familyLedgerId + "/transaction-defaults",
            "/api/v1/ledgers/" + familyLedgerId + "/accounts",
            "/api/v1/ledgers/" + familyLedgerId + "/categories",
            "/api/v1/ledgers/" + familyLedgerId + "/tags");

    for (TestAccounts.TestAccount outsider : List.of(wang, zhao)) {
      List<HttpResponse<String>> responses = new ArrayList<>();
      for (String path : readPaths) {
        responses.add(http.get(path, outsider.token()));
      }
      responses.add(
          http.postJson(
              accountsPath(familyLedgerId),
              outsider.token(),
              Map.of(
                  "name",
                  "别人的",
                  "type",
                  "CASH",
                  "openingBalance",
                  "0",
                  "openingDate",
                  DEC_1.toString())));
      responses.add(
          http.postRaw(
              "/api/v1/ledgers/" + familyLedgerId + "/transactions",
              outsider.token(),
              expenseBody(cash.getId(), dining, "1.00", DEC_20.toString()),
              Map.of(
                  HttpHeaders.CONTENT_TYPE,
                  "application/json",
                  "Idempotency-Key",
                  UUID.randomUUID().toString())));
      responses.add(
          http.putJson(
              "/api/v1/ledgers/" + familyLedgerId + "/transactions/" + UUID.randomUUID(),
              outsider.token(),
              Map.of(
                  "type",
                  "EXPENSE",
                  "amount",
                  "2.00",
                  "accountId",
                  cash.getId(),
                  "categoryId",
                  dining,
                  "transactionDate",
                  DEC_20.toString())));
      responses.add(
          http.delete(
              "/api/v1/ledgers/" + familyLedgerId + "/transactions/" + UUID.randomUUID(),
              outsider.token(),
              Map.of()));

      for (int i = 0; i < responses.size(); i++) {
        http.assertError(responses.get(i), 403, "FORBIDDEN");
      }
    }
    assertThat(countOf("accounts", "ledger_id", familyLedgerId)).as("P 里只有一个账户").isEqualTo(1);
    assertThat(countOf("transactions", "ledger_id", familyLedgerId)).as("P 里只有一笔流水").isEqualTo(1);
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 响应的正文解析成键值对。 */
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

  /** 一个账本里指定名称的预置分类的标识（餐饮在预置里；照 TagEndpointsIntegrationTest.presetId 的写法）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }

  /** 支出的请求体（照 TransactionEndpointsIntegrationTest.expenseBody 的写法）。 */
  private static String expenseBody(UUID accountId, UUID categoryId, String amount, String date) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "EXPENSE");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date);
    return IntegrationHttp.json(body);
  }

  private String accountsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/accounts";
  }

  private String accountPath(UUID ledgerId, UUID accountId) {
    return accountsPath(ledgerId) + "/" + accountId;
  }

  private String categoriesPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories";
  }

  private String tagsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/tags";
  }
}
