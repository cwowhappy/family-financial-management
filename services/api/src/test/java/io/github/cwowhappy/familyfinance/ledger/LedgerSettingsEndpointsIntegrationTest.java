package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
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
import io.github.cwowhappy.familyfinance.support.TestLedgers;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 账本设置的接口（{@code PUT /api/v1/ledgers/{ledgerId}/settings}，F-005 设计 2.2 节）。 用例是 SET-I01 到 SET-I13 和
 * SET-C01（见 features/F-005-multi-currency/test-cases/账本设置.md 第 3、4 章）， 集成层照 FX 系列的做法走整条过滤链。
 *
 * <p>夹具照 README 第 1 章：账本 P（家庭账本，本位币人民币）、个人账本 Pz；时间拨到 T0（2026-12-29T01:00:00Z， 上海 09:00），“今天”是
 * 2026-12-29。 启用币种走设置接口本身（本任务落的接口），汇率行靠保存后的当场补拉（{@code fixed} 替身， 决策 04）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class LedgerSettingsEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-12-29 01 点，账本时区（Asia/Shanghai）的今天是 2026-12-29。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 用例里交易的日期：“今天”（2026-12-29）。 */
  private static final LocalDate DEC_29 = LocalDate.of(2026, 12, 29);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private TestLedgers testLedgers;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private AccountRepository accounts;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private Clock clock;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClockAndCleanUp() {
    // 记一笔的幂等键的行落在共享的测试库里，用完清掉自己的行（照 TransactionForeignCurrencyIntegrationTest 的做法）
    jdbcTemplate.update(
        "DELETE FROM idempotency_keys WHERE user_id IN"
            + " (SELECT id FROM users WHERE username LIKE 'setf%')");
    TestClock.reset();
  }

  // ---------------------------------------------------------------- SET-I01 到 I03：边缘

  @Test
  @DisplayName("没有登录时改设置是 401（SET-I01）")
  void settingsRequireLogin() throws Exception {
    HttpResponse<String> response =
        putSettings(null, UUID.randomUUID(), "{\"enabledCurrencies\":[\"CNY\"]}");

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，改设置是 403、ACC_PASSWORD_CHANGE_REQUIRED（SET-I02）")
  void mustChangePasswordBlocksSettings() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfp" + suffix(), true);

    HttpResponse<String> response =
        putSettings(account.token(), account.ledgerId(), "{\"enabledCurrencies\":[\"CNY\"]}");

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("跨站的请求是 403、设置没有变（SET-I03）")
  void crossSiteRequestIsRejectedWithoutChangingSettings() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfc" + suffix());

    HttpResponse<String> response =
        http.putRaw(
            settingsPath(account.ledgerId()),
            account.token(),
            "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}",
            Map.of(
                HttpHeaders.CONTENT_TYPE,
                "application/json",
                HttpHeaders.ORIGIN,
                "https://evil.example"));

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(enabledCurrenciesOf(account.token(), account.ledgerId())).containsExactly("CNY");
  }

  // ---------------------------------------------------------------- SET-I04：非法正文

  @Test
  @DisplayName("四种非法正文依次被拦：空清单、两位代码、字典外、缺本位币，设置全部没有变（SET-I04）")
  void invalidBodiesAreRejectedInOrder() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfv" + suffix());
    UUID ledgerId = familyLedgerFor(account);

    List<HttpResponse<String>> responses =
        List.of(
            putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[]}"),
            putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"US\"]}"),
            putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"ZZZ\"]}"),
            putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"USD\"]}"));

    Map<String, Object> first = readMap(responses.get(0));
    assertThat(responses.get(0).statusCode()).isEqualTo(422);
    assertThat(first.get("code")).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldCodePairs(detailsOf(first)))
        .containsExactly(fieldCode("enabledCurrencies", "NOT_EMPTY"));

    Map<String, Object> second = readMap(responses.get(1));
    assertThat(responses.get(1).statusCode()).isEqualTo(422);
    assertThat(second.get("code")).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldCodePairs(detailsOf(second)))
        .containsExactly(fieldCode("enabledCurrencies", "INVALID_FORMAT"));

    Map<String, Object> third = readMap(responses.get(2));
    assertThat(responses.get(2).statusCode()).isEqualTo(422);
    assertThat(third.get("code")).isEqualTo("SET_CURRENCY_NOT_FOUND");

    Map<String, Object> fourth = readMap(responses.get(3));
    assertThat(responses.get(3).statusCode()).isEqualTo(422);
    assertThat(fourth.get("code")).isEqualTo("SET_BASE_CURRENCY_NOT_ENABLED");

    // 每一行只有一处违例、各一条明细；四次的设置全部没有变
    assertThat(enabledCurrenciesOf(account.token(), ledgerId)).containsExactly("CNY");
  }

  // ---------------------------------------------------------------- SET-I05：在用被拒

  @Test
  @DisplayName("停用在用的币种被拒：明细带在用账户名（含已归档的账户），设置没有变（SET-I05）")
  void disablingCurrencyInUseIsRejectedWithAccountNames() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfu" + suffix());
    UUID ledgerId = familyLedgerFor(account);
    testLedgers.enableCurrencies(ledgerId, "CNY", "USD");
    testAccounts.createAccount(
        ledgerId, account.userId(), "美元现金", AccountType.CASH, "USD", null, "500.00", OPENING_DEC_1);
    // 已归档的美元账户（夹具没有归档外币的变体，造好之后归档再保存）
    Account archived =
        testAccounts.createAccount(
            ledgerId,
            account.userId(),
            "旧美元卡",
            AccountType.CASH,
            "USD",
            null,
            "100.00",
            OPENING_DEC_1);
    archived.archive(Instant.now(clock));
    accounts.save(archived);

    HttpResponse<String> response =
        putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\"]}");

    Map<String, Object> body = readMap(response);
    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(body.get("code")).isEqualTo("SET_CURRENCY_IN_USE");
    assertThat(detailsOf(body)).hasSize(1);
    @SuppressWarnings("unchecked")
    Map<String, Object> detail = ((List<Map<String, Object>>) body.get("details")).get(0);
    assertThat(detail.get("field")).isEqualTo("enabledCurrencies");
    assertThat(detail.get("code")).isEqualTo("IN_USE");
    assertThat(String.valueOf(detail.get("message")))
        .contains("USD")
        .contains("美元现金")
        .contains("旧美元卡");
    assertThat(enabledCurrenciesOf(account.token(), ledgerId)).containsExactly("CNY", "USD");
  }

  // ---------------------------------------------------------------- SET-I06：立即生效与两本账本互不影响

  @Test
  @DisplayName("启用欧元后立即生效：响应按字典序，紧接着记一笔欧元支出用当场补拉的汇率；个人账本不受影响（SET-I06）")
  void enablingTakesEffectImmediatelyAndLedgersAreIndependent() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("setfz" + suffix());
    UUID p = familyLedgerFor(zhang);
    testLedgers.enableCurrencies(p, "CNY", "USD");
    TestAccounts.TestAccount pz = testAccounts.create("setfpz" + suffix());

    HttpResponse<String> enabled =
        putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\",\"EUR\"]}");

    assertThat(enabled.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(enabled);
    assertThat(body.get("baseCurrency")).isEqualTo("CNY");
    assertThat(body.get("enabledCurrencies")).isEqualTo(List.of("CNY", "EUR", "USD"));

    // 账户 E 是启用欧元之后建的欧元现金账户；家庭账本记账要本人绑定的成员档案（F-004），
    // 张（管理员）的档案经夹具造好再带上（照家庭记账用例的做法）
    UUID membershipId = activeMembershipId(zhang.userId());
    UUID profileId = testFamilies.addMemberProfile(familyIdOf(zhang, p), membershipId, "张三");
    var euroCash =
        testAccounts.createAccount(
            p, zhang.userId(), "现金E", AccountType.CASH, "EUR", null, "100.00", OPENING_DEC_1);
    UUID dining = presetCategoryId(p, "餐饮");
    HttpResponse<String> recorded =
        post(zhang, p, expenseBody(euroCash.getId(), dining, "10.00", profileId));

    assertThat(recorded.statusCode()).isEqualTo(201);
    Map<String, Object> transaction = readMap(recorded);
    assertThat(transaction.get("currency")).isEqualTo("EUR");
    assertThat(transaction.get("baseAmount")).isEqualTo("78.00");

    // 个人账本和家庭账本各一份、互不影响
    Map<String, Object> personal = readMap(http.get(ledgerPath(pz.ledgerId()), pz.token()));
    assertThat(personal.get("baseCurrency")).isEqualTo("CNY");
    assertThat(personal.get("enabledCurrencies")).isEqualTo(List.of("CNY"));
  }

  // ---------------------------------------------------------------- SET-I07：审计正文

  @Test
  @DisplayName("两次改动落两条审计：动作、操作者、对象、结果都在，detail 只带改前改后启用的币种（SET-I07）")
  void twoChangesLeaveTwoAuditsWithBeforeAndAfter() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("setfa" + suffix());
    UUID p = familyLedgerFor(zhang);
    testLedgers.enableCurrencies(p, "CNY", "USD");

    assertThat(
            putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\",\"EUR\"]}")
                .statusCode())
        .isEqualTo(200);
    // 两次改动各落一条审计：把时钟往前拨，两条的 created_at 不相同（取回的次序不依赖时间戳排序、也不依赖同刻下标识的次序）
    TestClock.advance(java.time.Duration.ofMinutes(1));
    assertThat(
            putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}").statusCode())
        .isEqualTo(200);

    List<Map<String, Object>> audits = ledgerAudits(zhang.userId(), p);
    assertThat(audits).hasSize(2);
    for (Map<String, Object> audit : audits) {
      assertThat(audit.get("action")).isEqualTo("LEDGER_SETTINGS_CHANGED");
      assertThat(audit.get("result")).isEqualTo("SUCCESS");
      assertThat(audit.get("user_id")).isEqualTo(zhang.userId().toString());
      assertThat(audit.get("target")).isEqualTo(p.toString());
    }
    Map<String, Object> firstDetail =
        objectMapper.readValue(
            (String) audits.get(0).get("detail"),
            new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
    Map<String, Object> secondDetail =
        objectMapper.readValue(
            (String) audits.get(1).get("detail"),
            new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
    assertThat(enabledListOf(firstDetail, "before")).isEqualTo(List.of("CNY", "USD"));
    assertThat(enabledListOf(firstDetail, "after")).isEqualTo(List.of("CNY", "EUR", "USD"));
    assertThat(enabledListOf(secondDetail, "before")).isEqualTo(List.of("CNY", "EUR", "USD"));
    assertThat(enabledListOf(secondDetail, "after")).isEqualTo(List.of("CNY", "USD"));
    // 正文只有改前改后启用的币种两块（本位币不在改动范围里、正文不带）
    assertThat(firstDetail.keySet()).containsExactly("before", "after");
  }

  // ---------------------------------------------------------------- SET-I10：类型不改

  @Test
  @DisplayName("改设置之后类型不变：请求体里没有类型字段（SET-I10）")
  void settingsDoNotChangeTheLedgerType() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("setft" + suffix());
    UUID p = familyLedgerFor(zhang);

    HttpResponse<String> response =
        putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}");

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(http.get(ledgerPath(p), zhang.token()));
    assertThat(body.get("type")).isEqualTo("FAMILY");
    assertThat(body.get("enabledCurrencies")).isEqualTo(List.of("CNY", "USD"));
  }

  // ---------------------------------------------------------------- SET-I12：新建账本默认值

  @Test
  @DisplayName("新建的个人账本和家庭账本都是 CNY、只启用 CNY（SET-I12）")
  void newLedgersDefaultToCnyOnly() throws Exception {
    TestClock.set(T0);
    // 新注册的个人账本（注册时建的那本）；新建家庭的家庭账本（建家庭的步骤照 F-004 的 FAM-I04 的数据形状，用夹具造）
    TestAccounts.TestAccount newUser = testAccounts.create("setfn" + suffix());
    TestAccounts.TestAccount creator = testAccounts.create("setfc2" + suffix());
    UUID familyId = testFamilies.createFamily(creator.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", creator.userId());

    Map<String, Object> personal =
        readMap(http.get(ledgerPath(newUser.ledgerId()), newUser.token()));
    Map<String, Object> family = readMap(http.get(ledgerPath(familyLedgerId), creator.token()));

    assertThat(personal.get("baseCurrency")).isEqualTo("CNY");
    assertThat(personal.get("enabledCurrencies")).isEqualTo(List.of("CNY"));
    assertThat(family.get("baseCurrency")).isEqualTo("CNY");
    assertThat(family.get("enabledCurrencies")).isEqualTo(List.of("CNY"));
  }

  // ---------------------------------------------------------------- SET-I13：多带本位币参数被忽略

  @Test
  @DisplayName("请求多带 baseCurrency 被忽略：200、响应和库里的本位币都不变（SET-I13）")
  void extraBaseCurrencyFieldIsIgnored() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfb" + suffix());
    UUID ledgerId = familyLedgerFor(account);

    HttpResponse<String> response =
        putSettings(
            account.token(),
            ledgerId,
            "{\"baseCurrency\":\"USD\",\"enabledCurrencies\":[\"CNY\",\"USD\"]}");

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("baseCurrency")).isEqualTo("CNY");
    assertThat(body.get("enabledCurrencies")).isEqualTo(List.of("CNY", "USD"));
    String baseCurrency =
        jdbcTemplate.queryForObject(
            "SELECT base_currency FROM ledgers WHERE id = ?::uuid",
            String.class,
            ledgerId.toString());
    assertThat(baseCurrency).isEqualTo("CNY");
  }

  // ---------------------------------------------------------------- SET-I08：403 矩阵

  @Test
  @DisplayName("成员、别的家庭的管理员、没有家庭的人、别的用户的个人账本都是 403 且正文没有数据；本人改个人账本 200（SET-I08）")
  void settingsAre403ForOutsidersAnd200ForTheOwner() throws Exception {
    TestClock.set(T0);
    // 甲是 F1 的管理员、乙是成员、zhao 是另一个家庭 F2 的管理员、wang 没有家庭（照 F-004 的夹具）
    TestAccounts.TestAccount zhang = testAccounts.create("setfo" + suffix());
    UUID p = familyLedgerFor(zhang);
    TestAccounts.TestAccount li = testAccounts.create("setfl" + suffix());
    testFamilies.addMember(familyIdOf(zhang, p), li.userId());
    TestAccounts.TestAccount zhao = testAccounts.create("setfc3" + suffix());
    testFamilies.createFamily(zhao.userId(), "李家");
    TestAccounts.TestAccount wang = testAccounts.create("setfw" + suffix());
    TestAccounts.TestAccount other = testAccounts.create("setfx" + suffix());
    String body = "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}";

    HttpResponse<String> byMember = putSettings(li.token(), p, body);
    HttpResponse<String> byOtherAdmin = putSettings(zhao.token(), p, body);
    HttpResponse<String> byNoFamily = putSettings(wang.token(), p, body);
    // 甲改别人的个人账本
    HttpResponse<String> byOwnerForOthers = putSettings(zhang.token(), other.ledgerId(), body);

    for (HttpResponse<String> response :
        List.of(byMember, byOtherAdmin, byNoFamily, byOwnerForOthers)) {
      http.assertError(response, 403, "FORBIDDEN");
      assertThat(http.bodyKeys(response))
          .as("403 的正文不带任何数据")
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    // 家庭账本的设置没有变
    assertThat(enabledCurrenciesOf(zhang.token(), p)).containsExactly("CNY");
    // 本人改自己的个人账本是 200
    HttpResponse<String> own = putSettings(zhang.token(), zhang.ledgerId(), body);
    assertThat(own.statusCode()).isEqualTo(200);
    assertThat(enabledCurrenciesOf(zhang.token(), zhang.ledgerId())).containsExactly("CNY", "USD");
  }

  // ---------------------------------------------------------------- SET-I09：停用不影响已有交易

  @Test
  @DisplayName("停用在用的币种只看账户不看交易：两笔美元外币消费照旧、汇率数据没有删（SET-I09）")
  void disablingCurrencyKeepsExistingTransactions() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("setfd" + suffix());
    UUID ledgerId = account.ledgerId();
    Account cash =
        testAccounts.createAccount(
            ledgerId,
            account.userId(),
            "现金A",
            AccountType.CASH,
            "CNY",
            null,
            "1000.00",
            OPENING_DEC_1);
    UUID dining = presetCategoryId(ledgerId, "餐饮");
    UUID salary = presetCategoryId(ledgerId, "工资收入");
    // 先启用美元（当场补拉写入 USD→CNY 的行），再在人民币账户上记两笔美元外币消费（带实扣金额）；没有币种是 USD 的账户
    assertThat(
            putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);
    HttpResponse<String> expense =
        post(
            account,
            ledgerId,
            expenseBody(
                cash.getId(),
                dining,
                "100.00",
                null,
                Map.of("currency", "USD", "settledAmount", "720.00")));
    HttpResponse<String> income =
        post(
            account,
            ledgerId,
            incomeBody(
                cash.getId(),
                salary,
                "10.00",
                null,
                Map.of("currency", "USD", "settledAmount", "72.00")));
    assertThat(expense.statusCode()).as("前置：外币消费记上了").isEqualTo(201);
    assertThat(income.statusCode()).as("前置：外币收入记上了").isEqualTo(201);
    Map<String, Object> expenseRow = readMap(expense);
    Map<String, Object> incomeRow = readMap(income);

    HttpResponse<String> disabled =
        putSettings(account.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\"]}");

    // 停用只看账户的币种，不看交易用过的币种
    assertThat(disabled.statusCode()).isEqualTo(200);
    // 两笔 USD 交易照旧列出，币种、金额、汇率、本位币金额与停用前一致
    Map<String, Object> list =
        readMap(http.get(ledgerPath(ledgerId) + "/transactions", account.token()));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) list.get("items");
    Map<String, Object> listedExpense = itemById(items, String.valueOf(expenseRow.get("id")));
    Map<String, Object> listedIncome = itemById(items, String.valueOf(incomeRow.get("id")));
    assertThat(listedExpense.get("currency")).isEqualTo("USD");
    assertThat(listedExpense.get("amount")).isEqualTo(expenseRow.get("amount"));
    assertThat(listedExpense.get("exchangeRate")).isEqualTo(expenseRow.get("exchangeRate"));
    assertThat(listedExpense.get("baseAmount")).isEqualTo(expenseRow.get("baseAmount"));
    assertThat(listedIncome.get("currency")).isEqualTo("USD");
    assertThat(listedIncome.get("baseAmount")).isEqualTo(incomeRow.get("baseAmount"));
    // exchange_rates 的 USD→CNY 行没有删（字典行与汇率数据都不删）
    Integer rateRows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM exchange_rates WHERE source_currency = 'USD' AND target_currency = 'CNY'",
            Integer.class);
    assertThat(rateRows).isGreaterThanOrEqualTo(1);
  }

  // ---------------------------------------------------------------- SET-I11：改名联动

  @Test
  @DisplayName("家庭改名后家庭账本的名称是新名称，个人账本还是“我的账本”；设置请求体没有名称、图标字段（SET-I11）")
  void familyRenameAlsoRenamesTheFamilyLedgerOnly() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("setfr" + suffix());
    UUID p = familyLedgerFor(zhang);

    HttpResponse<String> renamed =
        http.putJson("/api/v1/families/current", zhang.token(), Map.of("name", "新张家"));

    assertThat(renamed.statusCode()).isEqualTo(200);
    Map<String, Object> familyLedger = readMap(http.get(ledgerPath(p), zhang.token()));
    assertThat(familyLedger.get("name")).isEqualTo("新张家");
    Map<String, Object> personal = readMap(http.get(ledgerPath(zhang.ledgerId()), zhang.token()));
    assertThat(personal.get("name")).isEqualTo("我的账本");
    // 设置接口的请求体里没有名称、图标字段（设置页不提供改名称、图标的入口）——契约里 ChangeLedgerSettingsRequest 的属性只有 enabledCurrencies
    Map<String, Object> docs = readMap(http.get("/v3/api-docs", zhang.token()));
    @SuppressWarnings("unchecked")
    Map<String, Object> schemas =
        (Map<String, Object>) ((Map<String, Object>) docs.get("components")).get("schemas");
    @SuppressWarnings("unchecked")
    Map<String, Object> requestSchema =
        (Map<String, Object>) schemas.get("ChangeLedgerSettingsRequest");
    assertThat(requestSchema).isNotNull();
    assertThat(((Map<String, Object>) requestSchema.get("properties")).keySet())
        .containsExactly("enabledCurrencies");
  }

  // ---------------------------------------------------------------- SET-C01：同一账本两次设置改动串行

  @Test
  @DisplayName("两个线程同时改设置：都 200、最终清单是后提交的那次、两条审计首尾相接（SET-C01）")
  void concurrentSettingChangesSerializeOnTheLedgerRowLock() throws Exception {
    // SET-C01（设计 1.6 节；需求 5、47）：账本行的排它锁让同一账本的两次设置改动串行，
    // 后提交的不会整体覆盖先提交的启用清单；并发照 RegistrationIntegrationTest 的写法（ExecutorService 加 CyclicBarrier）
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("setcc" + suffix());
    UUID p = familyLedgerFor(zhang);
    testLedgers.enableCurrencies(p, "CNY", "USD");
    Set<String> initial = Set.of("CNY", "USD");

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> putOne =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"EUR\"]}");
        };
    Callable<HttpResponse<String>> putTwo =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"JPY\",\"GBP\"]}");
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    HttpResponse<String> one;
    HttpResponse<String> two;
    try {
      Future<HttpResponse<String>> first = executor.submit(putOne);
      Future<HttpResponse<String>> second = executor.submit(putTwo);
      one = first.get(30, TimeUnit.SECONDS);
      two = second.get(30, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    // 两个都 200；最终的启用清单等于其中一次请求的集合（后提交的那次）
    assertThat(one.statusCode()).isEqualTo(200);
    assertThat(two.statusCode()).isEqualTo(200);
    Set<String> oneSet = Set.of("CNY", "EUR");
    Set<String> twoSet = Set.of("CNY", "JPY", "GBP");
    Set<String> finalSet = new java.util.HashSet<>(enabledCurrenciesOf(zhang.token(), p));
    assertThat(finalSet).isIn(Set.of(oneSet, twoSet));

    // 两条审计首尾相接：一条的“改前”是初始的 {CNY,USD}、另一条的“改后”是最终的清单，
    // 且一条的“改后”等于另一条的“改前”（取回按 created_at、id，不依赖时间戳排序）
    List<Map<String, Object>> audits = ledgerAudits(zhang.userId(), p);
    assertThat(audits).hasSize(2);
    Set<String> before1 = setOf(enabledListOf(readDetail(audits.get(0)), "before"));
    Set<String> after1 = setOf(enabledListOf(readDetail(audits.get(0)), "after"));
    Set<String> before2 = setOf(enabledListOf(readDetail(audits.get(1)), "before"));
    Set<String> after2 = setOf(enabledListOf(readDetail(audits.get(1)), "after"));
    boolean firstCommittedFirst =
        before1.equals(initial) && after2.equals(finalSet) && after1.equals(before2);
    boolean secondCommittedFirst =
        before2.equals(initial) && after1.equals(finalSet) && after2.equals(before1);
    assertThat(firstCommittedFirst || secondCommittedFirst)
        .as("两条审计正文应首尾相接：got %s / %s", before1 + "->" + after1, before2 + "->" + after2)
        .isTrue();
  }

  // ---------------------------------------------------------------- 夹具与辅助

  /** 给账号造一本家庭账本 P（账号是管理员）：家庭、账本两步都由夹具完成（不走接口）。 */
  private UUID familyLedgerFor(TestAccounts.TestAccount owner) {
    UUID familyId = testFamilies.createFamily(owner.userId(), "张家");
    return testFamilies.createFamilyLedger(familyId, "张家", owner.userId());
  }

  /** 改设置的 PUT（JSON 正文原文）。 */
  private HttpResponse<String> putSettings(String token, UUID ledgerId, String body)
      throws Exception {
    return http.putRaw(
        settingsPath(ledgerId), token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 记一笔（带幂等键的 JSON POST，走真实的过滤链）。 */
  private HttpResponse<String> post(TestAccounts.TestAccount owner, UUID ledgerId, String body)
      throws Exception {
    return http.postRaw(
        ledgerPath(ledgerId) + "/transactions",
        owner.token(),
        body,
        Map.of(
            HttpHeaders.CONTENT_TYPE,
            "application/json",
            "Idempotency-Key",
            UUID.randomUUID().toString()));
  }

  /** 支出的请求体（SET-I06 的欧元支出，同币种不带实扣；家庭账本记账带成员档案）。 */
  private String expenseBody(UUID accountId, UUID categoryId, String amount, UUID memberProfileId) {
    return expenseBody(accountId, categoryId, amount, memberProfileId, Map.of());
  }

  /** 支出的请求体：额外字段由用例给（currency、settledAmount；memberProfileId 传 null 就不带，个人账本的用例）。 */
  private String expenseBody(
      UUID accountId,
      UUID categoryId,
      String amount,
      UUID memberProfileId,
      Map<String, Object> extra) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "EXPENSE");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    if (memberProfileId != null) {
      body.put("memberProfileId", memberProfileId.toString());
    }
    body.put("transactionDate", DEC_29.toString());
    body.putAll(extra);
    return json(body);
  }

  /** 收入的请求体：额外字段由用例给（SET-I09 的外币收入）。 */
  private String incomeBody(
      UUID accountId,
      UUID categoryId,
      String amount,
      UUID memberProfileId,
      Map<String, Object> extra) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "INCOME");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    if (memberProfileId != null) {
      body.put("memberProfileId", memberProfileId.toString());
    }
    body.put("transactionDate", DEC_29.toString());
    body.putAll(extra);
    return json(body);
  }

  /** 用户在家庭里的状态正常的成员关系的标识（SET-I06 给张绑定档案用）。 */
  private UUID activeMembershipId(UUID userId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM family_memberships WHERE user_id = ?::uuid AND status = 'ACTIVE'",
            String.class,
            userId.toString()));
  }

  /** 账本归属的家庭（家庭账本的 family_id）。 */
  private UUID familyIdOf(TestAccounts.TestAccount owner, UUID ledgerId) throws Exception {
    Map<String, Object> body = readMap(http.get(ledgerPath(ledgerId), owner.token()));
    return UUID.fromString(body.get("familyId").toString());
  }

  /** 账本里第一个指定名称的预置分类（餐饮在预置里）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }

  /** GET 账本详情并解析。 */
  private List<String> enabledCurrenciesOf(String token, UUID ledgerId) throws Exception {
    Map<String, Object> body = readMap(http.get(ledgerPath(ledgerId), token));
    @SuppressWarnings("unchecked")
    List<String> enabled = (List<String>) body.get("enabledCurrencies");
    return enabled;
  }

  /** audit_logs 里一个用户对一个账本的动作记录（按 created_at、id 取回，SET-I07/C01 共用）。 */
  private List<Map<String, Object>> ledgerAudits(UUID userId, UUID ledgerId) {
    return jdbcTemplate.queryForList(
        "SELECT action, result, user_id::text AS user_id, target, detail FROM audit_logs"
            + " WHERE user_id = ?::uuid AND target = ? AND action = 'LEDGER_SETTINGS_CHANGED'"
            + " ORDER BY created_at, id",
        userId.toString(),
        ledgerId.toString());
  }

  /** detail 正文里 before/after 的启用清单。 */
  @SuppressWarnings("unchecked")
  private static List<String> enabledListOf(Map<String, Object> detail, String key) {
    return (List<String>) ((Map<String, Object>) detail.get(key)).get("enabledCurrencies");
  }

  /** 交易列表里按标识找一项（SET-I09 断言停用前后的行一致）。 */
  private static Map<String, Object> itemById(List<Map<String, Object>> items, String id) {
    return items.stream()
        .filter(item -> id.equals(String.valueOf(item.get("id"))))
        .findFirst()
        .orElseThrow(() -> new AssertionError("交易不在列表里：" + id));
  }

  /** detail 正文解析成 Map。 */
  private Map<String, Object> readDetail(Map<String, Object> audit) throws Exception {
    return objectMapper.readValue(
        (String) audit.get("detail"),
        new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
  }

  /** 清单转集合（SET-C01 的比对不看来西次序）。 */
  private static Set<String> setOf(List<String> codes) {
    return new java.util.HashSet<>(codes);
  }

  /** 明细里的 field/code 对（SET-I04 断言“哪一处违例”用，不带 message）。 */
  private static Map<String, String> fieldCode(String field, String code) {
    return Map.of("field", field, "code", code);
  }

  /** 明细列表的 field/code 对。 */
  private static List<Map<String, String>> fieldCodePairs(List<Map<String, Object>> details) {
    return details.stream()
        .map(detail -> fieldCode((String) detail.get("field"), (String) detail.get("code")))
        .toList();
  }

  private static List<Map<String, Object>> detailsOf(Map<String, Object> body) {
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> details = (List<Map<String, Object>>) body.get("details");
    return details;
  }

  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(
        response.body(), new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
  }

  private String json(Map<String, Object> body) {
    return objectMapper.writeValueAsString(body);
  }

  private static String settingsPath(UUID ledgerId) {
    return ledgerPath(ledgerId) + "/settings";
  }

  private static String ledgerPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId;
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
