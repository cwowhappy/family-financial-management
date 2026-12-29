package io.github.cwowhappy.familyfinance.bookkeeping;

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
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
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
 * 账户余额与合计的折算（{@code GET /ledgers/{ledgerId}/accounts}，F-005 设计 1.4.4、2.5 节）。 用例是
 * BAL-I01、BAL-I02、BAL-I04（见 features/F-005-multi-currency/test-cases/余额与合计.md 第 3 章）； BAL-I05 的两个
 * 201 放行分支在 {@code AccountEndpointsIntegrationTest} （那条用例分两步变绿），BAL-U01、BAL-U02 的单元在 {@code
 * AccountServiceTest}。
 *
 * <p>夹具照 README 第 1 章：账本 P（本位币人民币）、个人账本 Pz（只启用人民币）； 账户 A（现金人民币）、C（现金美元）、D（现金日元）、F（现金新加坡元）； {@code
 * fixed} 汇率对人民币：美元 7.20、日元 0.048，SGD 表外取不到； 时间拨到 T0（2026-12-29T01:00:00Z，上海 09:00），“今天”是
 * 2026-12-29。 启用币种走设置接口（保存后的当场补拉把 12-26 到 12-29 的汇率行写进全局的汇率表——它是全体账本共用的，
 * 用例前先清掉别的用例留下的行）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class AccountBalanceConversionIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-12-29 01 点，账本时区（Asia/Shanghai）的今天是 2026-12-29。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 用例里交易的日期：在期初之后、今天之前。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private ObjectMapper objectMapper;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
    // 汇率表是全局的（不分账本）：别的用例留下的行（比如迁移测试插的 7.10）会搅乱折算的取数，每个用例前清掉
    jdbcTemplate.update("DELETE FROM exchange_rates");
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("折算余额与折算日期：金额按币种位输出、外币账户带 baseBalance（BAL-I01）")
  void accountsCarryConvertedBalanceAndAsOfDate() throws Exception {
    // BAL-I01（需求 41、45；补充说明第 20 条；设计 2.5 节）：汇率行由启用的补拉写入（fixed：USD 7.20、JPY 0.048）
    TestClock.set(T0);
    TestAccounts.TestAccount owner = testAccounts.create("bala" + suffix());
    UUID ledgerId = owner.ledgerId();
    assertThat(
            putSettings(
                    owner.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"USD\",\"JPY\"]}")
                .statusCode())
        .isEqualTo(200);
    Account a = account(owner, "现金A", "CNY", "1000.00");
    Account c = account(owner, "美元现金C", "USD", "500.00");
    Account d = account(owner, "日元现金D", "JPY", "10000");
    testAccounts.recordExpense(
        ledgerId, owner.userId(), a.getId(), categoryId(ledgerId, "餐饮"), "100", DEC_20);
    testAccounts.recordIncome(
        ledgerId, owner.userId(), c.getId(), categoryId(ledgerId, "工资收入"), "13.89", DEC_20);
    testAccounts.recordExpense(
        ledgerId, owner.userId(), d.getId(), categoryId(ledgerId, "餐饮"), "1000", DEC_20);

    Map<String, Object> list = readMap(http.get(accountsPath(ledgerId), owner.token()));

    // A：900.00；C：513.89（美元 2 位）→ 3700.01（513.89 × 7.20 = 3700.008，HALF_UP）；D：9000（日元 0 位）→ 432.00
    Map<String, Object> itemA = itemByName(list, "现金A");
    assertThat(itemA.get("balance")).isEqualTo("900.00");
    assertThat(itemA.get("baseBalance")).isEqualTo("900.00");
    assertThat(itemA.get("baseBalanceAsOf")).isEqualTo("2026-12-29");
    Map<String, Object> itemC = itemByName(list, "美元现金C");
    assertThat(itemC.get("balance")).isEqualTo("513.89");
    assertThat(itemC.get("baseBalance")).isEqualTo("3700.01");
    assertThat(itemC.get("baseBalanceAsOf")).isEqualTo("2026-12-29");
    Map<String, Object> itemD = itemByName(list, "日元现金D");
    assertThat(itemD.get("balance")).isEqualTo("9000");
    assertThat(itemD.get("baseBalance")).isEqualTo("432.00");
    // 金额字段都不再带列的 4 位小数
    assertThat(String.valueOf(list)).doesNotContain("900.0000").doesNotContain("513.8900");

    Map<String, Object> detail = readMap(http.get(accountPath(ledgerId, c.getId()), owner.token()));
    assertThat(detail.get("balance")).isEqualTo("513.89");
    assertThat(detail.get("baseBalance")).isEqualTo("3700.01");
    assertThat(detail.get("baseBalanceAsOf")).isEqualTo("2026-12-29");
  }

  @Test
  @DisplayName("合计是本位币口径：各项先折算再相加，折不出的账户注明（BAL-I02）")
  void totalsAreBaseCurrencyAndUnconvertedAccountsAreListed() throws Exception {
    // BAL-I02（需求 44、45；设计 2.5 节）：900.00 + 3700.01 + 432.00 = 5032.01；F（SGD）表外取不到、不计入
    TestClock.set(T0);
    TestAccounts.TestAccount owner = testAccounts.create("balb" + suffix());
    UUID ledgerId = owner.ledgerId();
    assertThat(
            putSettings(
                    owner.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"USD\",\"JPY\"]}")
                .statusCode())
        .isEqualTo(200);
    Account a = account(owner, "现金A", "CNY", "1000.00");
    Account c = account(owner, "美元现金C", "USD", "500.00");
    Account d = account(owner, "日元现金D", "JPY", "10000");
    account(owner, "新加坡现金F", "SGD", "10.00");
    // 余额照 BAL-U01 的前置：A 900.00、C 513.89（500 + 13.89）、D 9000（10000 − 1000）
    testAccounts.recordExpense(
        ledgerId, owner.userId(), a.getId(), categoryId(ledgerId, "餐饮"), "100", DEC_20);
    testAccounts.recordIncome(
        ledgerId, owner.userId(), c.getId(), categoryId(ledgerId, "工资收入"), "13.89", DEC_20);
    testAccounts.recordExpense(
        ledgerId, owner.userId(), d.getId(), categoryId(ledgerId, "餐饮"), "1000", DEC_20);

    Map<String, Object> list = readMap(http.get(accountsPath(ledgerId), owner.token()));

    Map<String, Object> totals = totalsOf(list);
    assertThat(totals.get("cashBalance")).isEqualTo("5032.01");
    assertThat(totals.get("creditOutstanding")).isEqualTo("0.00");
    assertThat(totals.get("unconvertedAccountNames")).isEqualTo(List.of("新加坡现金F"));
    // F 本身的 baseBalance 为空（折不出）
    assertThat(itemByName(list, "新加坡现金F").get("baseBalance")).isNull();
  }

  @Test
  @DisplayName("只启用人民币的账本：baseBalance 等于 balance、未折算名单为空、记账照旧（BAL-I04）")
  void cnyOnlyLedgerCarriesOnlyDefaults() throws Exception {
    // BAL-I04（需求 51；补充说明第 19 条；设计 2.5 节）：响应只多出空值或默认值的字段，行为不变
    TestClock.set(T0);
    TestAccounts.TestAccount pz = testAccounts.create("balz" + suffix());
    UUID ledgerId = pz.ledgerId();
    Account a = account(pz, "现金A", "CNY", "100.00");
    Account a2 = account(pz, "现金A2", "CNY", "0");
    testAccounts.recordExpense(
        ledgerId, pz.userId(), a.getId(), categoryId(ledgerId, "餐饮"), "30.00", DEC_20);
    testAccounts.transfer(ledgerId, pz.userId(), a.getId(), a2.getId(), "10.00", DEC_20);

    Map<String, Object> list = readMap(http.get(accountsPath(ledgerId), pz.token()));

    Map<String, Object> itemA = itemByName(list, "现金A");
    assertThat(itemA.get("balance")).isEqualTo("60.00");
    assertThat(itemA.get("baseBalance")).isEqualTo("60.00");
    assertThat(itemA.get("baseBalanceAsOf")).isEqualTo("2026-12-29");
    Map<String, Object> itemA2 = itemByName(list, "现金A2");
    assertThat(itemA2.get("balance")).isEqualTo("10.00");
    assertThat(itemA2.get("baseBalance")).isEqualTo("10.00");
    Map<String, Object> totals = totalsOf(list);
    assertThat(totals.get("unconvertedAccountNames")).isEqualTo(List.of());
    assertThat(totals.get("cashBalance")).isEqualTo("70.00");

    // 不带新参数记一笔（新建账户）：201、金额输出 2 位
    HttpResponse<String> created =
        http.postJson(accountsPath(ledgerId), pz.token(), Map.of("name", "现金新", "type", "CASH"));
    assertThat(created.statusCode()).isEqualTo(201);
    Map<String, Object> createdBody = readMap(created);
    assertThat(createdBody.get("openingBalance")).isEqualTo("0.00");
    assertThat(createdBody.get("balance")).isEqualTo("0.00");
  }

  // ---------------------------------------------------------------- 夹具与辅助

  /** 造一个指定币种的现金账户（不经接口），期初日期用安全的一月一号。 */
  private Account account(
      TestAccounts.TestAccount owner, String name, String currency, String opening) {
    return testAccounts.createAccount(
        owner.ledgerId(),
        owner.userId(),
        name,
        AccountType.CASH,
        currency,
        null,
        opening,
        OPENING_DEC_1);
  }

  /** 改设置的 PUT（JSON 正文原文）。 */
  private HttpResponse<String> putSettings(String token, UUID ledgerId, String body)
      throws Exception {
    return http.putRaw(
        "/api/v1/ledgers/" + ledgerId + "/settings",
        token,
        body,
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 账本里指定名称的预置分类（餐饮、工资收入在预置里）。 */
  private UUID categoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .map(Category::getId)
        .orElseThrow();
  }

  /** 列表响应里的 totals。 */
  private static Map<String, Object> totalsOf(Map<String, Object> list) {
    @SuppressWarnings("unchecked")
    Map<String, Object> totals = (Map<String, Object>) list.get("totals");
    return totals;
  }

  /** 列表里按名称找一项（夹具造的账户名在这个账本里唯一）。 */
  private static Map<String, Object> itemByName(Map<String, Object> list, String name) {
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) list.get("items");
    return items.stream()
        .filter(item -> name.equals(item.get("name")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("列表里没有账户：" + name));
  }

  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }

  private static String accountsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/accounts";
  }

  private static String accountPath(UUID ledgerId, UUID accountId) {
    return accountsPath(ledgerId) + "/" + accountId;
  }
}
