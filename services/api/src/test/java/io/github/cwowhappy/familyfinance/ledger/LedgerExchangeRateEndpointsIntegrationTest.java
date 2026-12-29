package io.github.cwowhappy.familyfinance.ledger;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import io.github.cwowhappy.familyfinance.support.TestLedgers;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
 * 汇率查询的接口（{@code GET /api/v1/ledgers/{ledgerId}/exchange-rates}，F-005 设计 2.3 节）。 用例是
 * CUR-I01、CUR-I02（汇率接口的那一次）、CUR-I04 到 CUR-I08（见 features/F-005-multi-currency/test-cases/币种与汇率.md 第
 * 3 章）； CUR-I09、CUR-I10（启停后的补拉、汇率数据全体账本共用）也在本类。
 *
 * <p>夹具照 README 第 1 章：账本 P（个人账本或家庭账本，本位币人民币）、个人账本 Pz；时间拨到 T0（2026-12-29T01:00:00Z， 上海 09:00），“今天”是
 * 2026-12-29。 汇率的行由启用的当场补拉写入（{@code fixed} 替身，决策 04；窗口是今天 −3 到今天，设计 1.3 节第 4 步），CUR-I05 另直接插窗口之前的一行
 * （汇率表是全体账本共用的，用例前先清掉别的用例留下的行）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class LedgerExchangeRateEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-12-29 01 点，账本时区（Asia/Shanghai）的今天是 2026-12-29。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  private static final LocalDate DEC_29 = LocalDate.of(2026, 12, 29);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private TestLedgers testLedgers;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private Clock clock;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
    // 汇率表是全局的（不分账本），别的用例留下的行会搅乱“最早一条”“最新一条”的判定：每个用例前清掉
    jdbcTemplate.update("DELETE FROM exchange_rates");
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("没有登录时汇率查询是 401（CUR-I01，币种清单的那一次在币种侧的测试类）")
  void exchangeRatesRequireLogin() throws Exception {
    HttpResponse<String> response =
        http.get(
            exchangeRatesPath(UUID.randomUUID()) + "?date=2026-12-29&source=USD&target=CNY", null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，汇率查询是 403、ACC_PASSWORD_CHANGE_REQUIRED（CUR-I02）")
  void mustChangePasswordBlocksExchangeRates() throws Exception {
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("curp" + suffix(), true);

    HttpResponse<String> response =
        http.get(
            exchangeRatesPath(account.ledgerId()) + "?date=2026-12-29&source=USD&target=CNY",
            account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("启用美元后按当天查 USD→CNY：rate 7.2、rateDate 当天、basis ON_DATE（CUR-I04）")
  void onDateRateIsReturnedWithStrippedTrailingZeros() throws Exception {
    // CUR-I04（需求 18；设计 2.3 节）：启用的补拉写入 (USD,CNY,今天,7.20)，rate 削尾零、普通记法、不带指数
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("curo" + suffix());
    assertThat(
            putSettings(
                    account.token(),
                    account.ledgerId(),
                    "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);

    Map<String, Object> body =
        readMap(queryRate(account.token(), account.ledgerId(), DEC_29, "USD", "CNY"));

    assertThat(body.keySet()).containsExactly("requestedDate", "rate", "rateDate", "basis");
    assertThat(body.get("requestedDate")).isEqualTo("2026-12-29");
    assertThat(body.get("rate")).isEqualTo("7.2");
    assertThat(body.get("rateDate")).isEqualTo("2026-12-29");
    assertThat(body.get("basis")).isEqualTo("ON_DATE");
  }

  @Test
  @DisplayName("三段规则：请求日用最近有数据的顶替是 LATEST、晚于最新也是 LATEST、早于最早是 NONE（CUR-I05）")
  void threeSegmentRulesMapToLatestAndNone() throws Exception {
    // CUR-I05（需求 18；GR-14、GR-15；设计 1.2.3、2.3 节）：启用走设置接口，当场补拉写入今天 −3 到今天的四行（12-26 到
    // 12-29，都是 7.2；设计 1.3 节第 4 步）；再直接插补拉窗口之前的 12-20（7.005）一行，三段规则的查询都落在窗口之外
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("curl" + suffix());
    assertThat(
            putSettings(
                    account.token(),
                    account.ledgerId(),
                    "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);
    insertRate("USD", "CNY", LocalDate.of(2026, 12, 20), "7.005");

    // 补拉窗口内的日子命中当天的行（ON_DATE）——这是下面把查询日挪到窗口之外的原因
    Map<String, Object> at28 =
        readMap(
            queryRate(
                account.token(), account.ledgerId(), LocalDate.of(2026, 12, 28), "USD", "CNY"));
    assertThat(at28.get("basis")).isEqualTo("ON_DATE");
    assertThat(at28.get("rateDate")).isEqualTo("2026-12-28");

    Map<String, Object> at21 =
        readMap(
            queryRate(
                account.token(), account.ledgerId(), LocalDate.of(2026, 12, 21), "USD", "CNY"));
    assertThat(at21.get("basis")).isEqualTo("LATEST");
    assertThat(at21.get("rate")).isEqualTo("7.005");
    assertThat(at21.get("rateDate")).isEqualTo("2026-12-20");

    Map<String, Object> at31 =
        readMap(
            queryRate(
                account.token(), account.ledgerId(), LocalDate.of(2026, 12, 31), "USD", "CNY"));
    assertThat(at31.get("basis")).isEqualTo("LATEST");
    assertThat(at31.get("rate")).isEqualTo("7.2");
    assertThat(at31.get("rateDate")).isEqualTo("2026-12-29");

    Map<String, Object> at19 =
        readMap(
            queryRate(
                account.token(), account.ledgerId(), LocalDate.of(2026, 12, 19), "USD", "CNY"));
    assertThat(at19.get("basis")).isEqualTo("NONE");
    assertThat(at19.get("rate")).isNull();
    assertThat(at19.get("rateDate")).isNull();
    assertThat(at19.get("requestedDate")).isEqualTo("2026-12-19");
  }

  @Test
  @DisplayName("同币种返回 1 不查表；交叉汇率按两腿到本位币相除（CUR-I06）")
  void sameCurrencyIsOneAndCrossRateDividesThroughBase() throws Exception {
    // CUR-I06（需求 18、21、22、45；决策 01；设计 1.2.3、2.3 节）：USD→CNY、HKD→CNY 的行由启用的补拉写入
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("curx" + suffix());
    assertThat(
            putSettings(
                    account.token(),
                    account.ledgerId(),
                    "{\"enabledCurrencies\":[\"CNY\",\"USD\",\"HKD\"]}")
                .statusCode())
        .isEqualTo(200);

    Map<String, Object> same =
        readMap(queryRate(account.token(), account.ledgerId(), DEC_29, "CNY", "CNY"));
    assertThat(same.get("rate")).isEqualTo("1");
    assertThat(same.get("rateDate")).isEqualTo("2026-12-29");
    assertThat(same.get("basis")).isEqualTo("ON_DATE");

    Map<String, Object> cross =
        readMap(queryRate(account.token(), account.ledgerId(), DEC_29, "USD", "HKD"));
    // 7.20 ÷ 0.92 = 7.8260869…→ 6 位 HALF_UP
    assertThat(cross.get("rate")).isEqualTo("7.826087");
    assertThat(cross.get("rateDate")).isEqualTo("2026-12-29");
    assertThat(cross.get("basis")).isEqualTo("ON_DATE");
  }

  @Test
  @DisplayName("四种非法参数：缺 date、date 格式错、source 两位、source 不在启用清单（CUR-I07）")
  void invalidParametersMapToTheirDetails() throws Exception {
    // CUR-I07（设计 2.3 节；测试规范第 2 章）：前三个是 VALIDATION_FAILED 各一条明细，最后一个是 SET_CURRENCY_NOT_FOUND
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("curv" + suffix());
    assertThat(
            putSettings(
                    account.token(),
                    account.ledgerId(),
                    "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);
    String path = exchangeRatesPath(account.ledgerId());

    Map<String, Object> missingDate =
        readMap(http.get(path + "?source=USD&target=CNY", account.token()));
    assertThat(missingDate.get("code")).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldCodePairs(detailsOf(missingDate)))
        .containsExactly(fieldCode("date", "REQUIRED"));

    Map<String, Object> badDateFormat =
        readMap(http.get(path + "?date=29-12-2026&source=USD&target=CNY", account.token()));
    assertThat(badDateFormat.get("code")).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldCodePairs(detailsOf(badDateFormat)))
        .containsExactly(fieldCode("date", "INVALID_FORMAT"));

    Map<String, Object> twoLetterSource =
        readMap(http.get(path + "?date=2026-12-29&source=US&target=CNY", account.token()));
    assertThat(twoLetterSource.get("code")).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldCodePairs(detailsOf(twoLetterSource)))
        .containsExactly(fieldCode("source", "INVALID_FORMAT"));

    Map<String, Object> notEnabled =
        readMap(http.get(path + "?date=2026-12-29&source=SGD&target=CNY", account.token()));
    assertThat(notEnabled.get("code")).isEqualTo("SET_CURRENCY_NOT_FOUND");
  }

  @Test
  @DisplayName("家庭成员查家庭账本的汇率是 200；没有家庭的人是 403、正文没有数据（CUR-I08）")
  void familyMemberReadsRatesWhileOutsiderIsForbidden() throws Exception {
    // CUR-I08（GR-05；设计 2.7 节）：li 是家庭账本 P 的成员、wang 没有家庭（照 F-004 的夹具造家庭）
    TestClock.set(T0);
    TestAccounts.TestAccount zhang = testAccounts.create("curf" + suffix());
    UUID p = familyLedgerFor(zhang);
    TestAccounts.TestAccount li = testAccounts.create("curfl" + suffix());
    testFamilies.addMember(familyIdOf(zhang, p), li.userId());
    TestAccounts.TestAccount wang = testAccounts.create("curfw" + suffix());
    assertThat(
            putSettings(zhang.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}").statusCode())
        .isEqualTo(200);

    Map<String, Object> byMember = readMap(queryRate(li.token(), p, DEC_29, "USD", "CNY"));
    assertThat(byMember.get("rate")).isEqualTo("7.2");
    assertThat(byMember.get("basis")).isEqualTo("ON_DATE");

    HttpResponse<String> byNoFamily =
        http.get(exchangeRatesPath(p) + "?date=2026-12-29&source=USD&target=CNY", wang.token());
    http.assertError(byNoFamily, 403, "FORBIDDEN");
    assertThat(http.bodyKeys(byNoFamily))
        .as("403 的正文不带任何数据")
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("启用的当场补拉写入汇率；停用再重新启用后那一行还在、updated_at 刷新（CUR-I09）")
  void disablingThenReEnablingRefreshesTheRateRows() throws Exception {
    // CUR-I09（需求 12、17；设计 1.3 节第 4 步）：启用 USD 当场补拉（fixed 写入最近四天，含 12-29 的行）；
    // 停用不清数据（字典行与汇率数据都不删），重新启用后补拉同键覆盖、updated_at 刷新（不等每天的那一次）
    TestClock.set(T0);
    TestAccounts.TestAccount owner = testAccounts.create("curq" + suffix());
    UUID ledgerId = owner.ledgerId();
    assertThat(
            putSettings(owner.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);
    Map<String, Object> firstQuery =
        readMap(queryRate(owner.token(), ledgerId, DEC_29, "USD", "CNY"));
    assertThat(firstQuery.get("basis")).isEqualTo("ON_DATE");
    assertThat(firstQuery.get("rate")).isEqualTo("7.2");
    OffsetDateTime updatedAtAfterEnable = updatedAtOf("USD", "CNY", DEC_29);
    assertThat(sourceOf("USD", "CNY", DEC_29)).isEqualTo("AUTO");

    assertThat(
            putSettings(owner.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\"]}").statusCode())
        .isEqualTo(200);
    // 时间往前拨一分钟：重新启用的补拉再把 updated_at 推后（不是同一次写入）
    TestClock.advance(java.time.Duration.ofMinutes(1));
    assertThat(
            putSettings(owner.token(), ledgerId, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);

    // (USD,CNY,2026-12-29) 那一行还在、来源仍是 AUTO、updated_at 刷新
    assertThat(countRows("USD", "CNY", DEC_29)).isEqualTo(1);
    assertThat(sourceOf("USD", "CNY", DEC_29)).isEqualTo("AUTO");
    assertThat(updatedAtOf("USD", "CNY", DEC_29)).isAfter(updatedAtAfterEnable);
    Map<String, Object> afterReEnable =
        readMap(queryRate(owner.token(), ledgerId, DEC_29, "USD", "CNY"));
    assertThat(afterReEnable.get("rate")).isEqualTo("7.2");
    assertThat(afterReEnable.get("basis")).isEqualTo("ON_DATE");
  }

  @Test
  @DisplayName("第二个账本启用同一币种不产生第二行：汇率数据全体账本共用（CUR-I10）")
  void secondLedgerEnablingDoesNotCreateARow() throws Exception {
    // CUR-I10（需求 14；补充说明第 15 条；设计 1.2.2 节）：表不分账本（没有 ledger_id），补拉同键覆盖
    TestClock.set(T0);
    TestAccounts.TestAccount owner = testAccounts.create("curg" + suffix());
    UUID p = owner.ledgerId();
    assertThat(
            putSettings(owner.token(), p, "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}").statusCode())
        .isEqualTo(200);
    OffsetDateTime updatedAtAfterFirst = updatedAtOf("USD", "CNY", DEC_29);
    TestClock.advance(java.time.Duration.ofMinutes(1));
    // Pz（另一个用户的个人账本）也启用 USD
    TestAccounts.TestAccount pz = testAccounts.create("curgz" + suffix());
    assertThat(
            putSettings(pz.token(), pz.ledgerId(), "{\"enabledCurrencies\":[\"CNY\",\"USD\"]}")
                .statusCode())
        .isEqualTo(200);

    assertThat(countRows("USD", "CNY", DEC_29)).isEqualTo(1);
    assertThat(sourceOf("USD", "CNY", DEC_29)).isEqualTo("AUTO");
    assertThat(updatedAtOf("USD", "CNY", DEC_29)).isAfter(updatedAtAfterFirst);
  }

  // ---------------------------------------------------------------- 夹具与辅助

  /** 给账号造一本家庭账本 P（账号是管理员）：家庭、账本两步都由夹具完成（不走接口）。 */
  private UUID familyLedgerFor(TestAccounts.TestAccount owner) {
    UUID familyId = testFamilies.createFamily(owner.userId(), "张家");
    return testFamilies.createFamilyLedger(familyId, "张家", owner.userId());
  }

  /** 账本归属的家庭（家庭账本的 family_id）。 */
  private UUID familyIdOf(TestAccounts.TestAccount owner, UUID ledgerId) throws Exception {
    Map<String, Object> body = readMap(http.get("/api/v1/ledgers/" + ledgerId, owner.token()));
    return UUID.fromString(body.get("familyId").toString());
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

  /** 按给定的值插一行汇率（来源 AUTO，时间用注入的时钟）。 */
  private void insertRate(
      String sourceCurrency, String targetCurrency, LocalDate rateDate, String rate) {
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO exchange_rates (id, source_currency, target_currency, rate_date, rate, source, created_at, updated_at)
        VALUES (?::uuid, ?, ?, ?, ?, 'AUTO', ?, ?)
        """,
        UUID.randomUUID().toString(),
        sourceCurrency,
        targetCurrency,
        rateDate,
        new BigDecimal(rate),
        now,
        now);
  }

  /** 查汇率并断言是 200。 */
  private HttpResponse<String> queryRate(
      String token, UUID ledgerId, LocalDate date, String source, String target) throws Exception {
    HttpResponse<String> response =
        http.get(
            exchangeRatesPath(ledgerId)
                + "?date="
                + date
                + "&source="
                + source
                + "&target="
                + target,
            token);
    assertThat(response.statusCode()).as("查询汇率应当 200").isEqualTo(200);
    return response;
  }

  /** 汇率表里一个币种对某一天的行数（CUR-I09、CUR-I10 的“不产生第二行”）。 */
  private int countRows(String sourceCurrency, String targetCurrency, LocalDate rateDate) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM exchange_rates"
                + " WHERE source_currency = ? AND target_currency = ? AND rate_date = ?",
            Integer.class,
            sourceCurrency,
            targetCurrency,
            java.sql.Date.valueOf(rateDate));
    return count == null ? 0 : count;
  }

  /** 汇率表里一个币种对某一天那一行的来源（CUR-I09、CUR-I10 断言来源是 AUTO）。 */
  private String sourceOf(String sourceCurrency, String targetCurrency, LocalDate rateDate) {
    return jdbcTemplate.queryForObject(
        "SELECT source FROM exchange_rates"
            + " WHERE source_currency = ? AND target_currency = ? AND rate_date = ?",
        String.class,
        sourceCurrency,
        targetCurrency,
        java.sql.Date.valueOf(rateDate));
  }

  /** 汇率表里一个币种对某一天那一行的 updated_at（CUR-I09、CUR-I10 断言它被刷新）。 */
  private OffsetDateTime updatedAtOf(
      String sourceCurrency, String targetCurrency, LocalDate rateDate) {
    return jdbcTemplate.queryForObject(
        "SELECT updated_at FROM exchange_rates"
            + " WHERE source_currency = ? AND target_currency = ? AND rate_date = ?",
        OffsetDateTime.class,
        sourceCurrency,
        targetCurrency,
        java.sql.Date.valueOf(rateDate));
  }

  private static String exchangeRatesPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/exchange-rates";
  }

  /** 明细里的 field/code 对。 */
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
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }
}
