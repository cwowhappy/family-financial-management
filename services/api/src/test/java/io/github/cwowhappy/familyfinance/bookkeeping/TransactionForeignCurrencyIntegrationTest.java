package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.json;
import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestLedgers;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
 * 记外币的账（F-005 设计 1.4.2、2.4、2.5 节）：币种、按日期的自动汇率、手动汇率、实际扣款金额、 手续费的代建、金额按币种的小数位输出、幂等， 和“系统代建的行怎么找分类”
 * 的三个情形。用例是 FX-I01 到 FX-I13、FX-I15、FX-I16（FX-I14 的字段集在跨币种转账的任务）， 见
 * features/F-005-multi-currency/test-cases/外币记账.md 第 3 章。
 *
 * <p>夹具照 README 第 1 章：账本 P（本位币人民币），账户 A（现金人民币、期初 1000.00）、C（现金美元、期初 500.00）、D（现金日元、期初
 * 10000）、F（现金新加坡元）； 时间拨到 T0（2026-12-29T01:00:00Z，上海 09:00），“今天”是 2026-12-29。 启用外币经 {@link
 * TestLedgers#enableCurrencies}（不走接口）， 汇率行直接 {@code upsert}（账本设置保存后的补拉是后面的任务，这个任务里没有），
 * 交易本身走接口（和真实请求同一条链路）。响应按 {@code Map} 逐字段断言—— 交易侧的金额按设计 2.5 节是字符串断言，账户余额和合计按数值比较（控制者更正
 * 4：账户侧按币种位输出在账户的任务里）。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionForeignCurrencyIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-12-29 01 点，账本时区（Asia/Shanghai）的今天是 2026-12-29。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 用例里交易的日期：“今天”（2026-12-29）。 */
  private static final LocalDate DEC_29 = LocalDate.of(2026, 12, 29);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 预置行“手续费”的固定标识（V0007；决策 18）：FX-I16 里核对补建出的分类带着它。 */
  private static final String FEE_TEMPLATE_ID = "00000000-0000-0000-0000-000000000040";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestLedgers testLedgers;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private ExchangeRateRepository exchangeRates;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClockAndCleanUp() {
    // 记一笔的幂等键的行落在共享的测试库里，用完清掉自己的行（照 TransactionEndpointsIntegrationTest 的做法）
    jdbcTemplate.update(
        "DELETE FROM idempotency_keys WHERE user_id IN"
            + " (SELECT id FROM users WHERE username LIKE 'fxf%')");
    TestClock.reset();
  }

  // ---------------------------------------------------------------- FX-I01：只启用人民币的账本行为不变

  @Test
  @DisplayName("只启用人民币的账本、正文不带新字段：201，响应只多出取空值或默认值的字段（FX-I01）")
  void cnyOnlyLedgerWithoutNewFieldsBehavesAsBefore() throws Exception {
    // FX-I01（需求 21、51；补充说明第 19 条；设计 2.4 节）：币种缺省账户币种、同币种没有实扣、来源自动、汇率 1
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfz" + suffix());
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");

    HttpResponse<String> response =
        post(account, expenseBody(a.getId(), dining, "100.00", DEC_29, Map.of()));

    assertThat(response.statusCode()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("amount")).isEqualTo("100.00");
    assertThat(body.get("currency")).isEqualTo("CNY");
    assertThat(body.get("exchangeRate")).isEqualTo("1");
    assertThat(body.get("settledAmount")).isNull();
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("baseAmount")).isEqualTo("100.00");
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("900");
  }

  // ---------------------------------------------------------------- FX-I02、I03：外币消费按实扣进余额

  @Test
  @DisplayName("外币消费、实扣是表单的默认值：汇率自动 7.2、实扣进余额（FX-I02）")
  void foreignCurrencyExpenseUsesAutoRateAndSettledAmount() throws Exception {
    // FX-I02（需求 22 到 24、41；设计 1.4.2、2.5 节）：不带 exchangeRate 是自动；账户按实扣记账；
    // 交易侧金额按币种位输出（字符串断言），余额和合计按数值比较（控制者更正 4）
    TestClock.set(T0);
    P p = pWithUsd("fxfa");
    BigDecimal before = balanceOf(p.account(), p.cash().getId());

    HttpResponse<String> response =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.00")));

    assertThat(response.statusCode()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("amount")).isEqualTo("100.00");
    assertThat(body.get("currency")).isEqualTo("USD");
    assertThat(body.get("exchangeRate")).isEqualTo("7.2");
    assertThat(body.get("settledAmount")).isEqualTo("720.00");
    assertThat(body.get("baseAmount")).isEqualTo("720.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .as("账户按实扣记账：1000.00 − 720.00 = 280.00")
        .isEqualByComparingTo(before.subtract(new BigDecimal("720")));
    Map<String, Object> totals = totalsOf(p.account());
    assertThat(new BigDecimal(totals.get("cashBalance").toString()))
        .as("totals.cashBalance 同步按实扣算")
        .isEqualByComparingTo(before.subtract(new BigDecimal("720")));
  }

  @Test
  @DisplayName("外币消费、实扣改过：按改过的实扣进余额（FX-I03）")
  void foreignCurrencyExpenseWithAdjustedSettledAmount() throws Exception {
    // FX-I03（需求 22；设计 1.4.2 节）：实扣可改，账户币种就是本位币、baseAmount 等于实扣
    TestClock.set(T0);
    P p = pWithUsd("fxfb");
    BigDecimal before = balanceOf(p.account(), p.cash().getId());

    HttpResponse<String> response =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "721.50")));

    assertThat(response.statusCode()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("settledAmount")).isEqualTo("721.50");
    assertThat(body.get("baseAmount")).isEqualTo("721.50");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .isEqualByComparingTo(before.subtract(new BigDecimal("721.50")));
  }

  // ---------------------------------------------------------------- FX-I04：手续费的代建与独立改删

  @Test
  @DisplayName("实扣大于折算、勾选手续费：同一事务代建一笔 0.50 的支出，独立改删（FX-I04）")
  void recordFeeCreatesIndependentFeeTransaction() throws Exception {
    // FX-I04（需求 25；补充说明第 12 条；决策 17；设计 1.4.2、2.4 节）：差额 720.50 − 720.00 = 0.50、
    // 落在预置的“手续费”上、同账户同日期、来源 MANUAL、没有 related_transaction_id（它是汇兑损益专用）；
    // 手续费是独立的一笔：可以单独修改和删除，删除原交易不带动它
    TestClock.set(T0);
    P p = pWithUsd("fxfc");
    UUID feeCategory = presetCategoryId(p.account().ledgerId(), "手续费");
    BigDecimal before = balanceOf(p.account(), p.cash().getId());

    HttpResponse<String> response =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.50", "recordFee", true)));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    String feeTransactionId = (String) body.get("feeTransactionId");
    assertThat(feeTransactionId).as("响应带着代建的手续费行的标识").isNotNull();
    assertThat(body.get("settledAmount")).isEqualTo("720.50");
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .isEqualByComparingTo(
            before.subtract(new BigDecimal("720.50")).subtract(new BigDecimal("0.50")));

    // 手续费行：金额 0.50、“手续费”、账户 A、同日期、来源 MANUAL（Transaction.record 的默认值）
    Map<String, Object> fee =
        readMap(http.get(txPath(p.account().ledgerId(), feeTransactionId), p.account().token()));
    assertThat(fee.get("amount")).isEqualTo("0.50");
    assertThat(fee.get("currency")).isEqualTo("CNY");
    assertThat(fee.get("type")).isEqualTo("EXPENSE");
    assertThat(fee.get("categoryId")).isEqualTo(feeCategory.toString());
    assertThat(fee.get("accountId")).isEqualTo(p.cash().getId().toString());
    assertThat(fee.get("transactionDate")).isEqualTo("2026-12-29");
    assertThat(fee.get("source")).isEqualTo("MANUAL");
    assertThat(fee.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(fee.get("settledAmount")).isNull();
    assertThat(fee.get("note")).isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT related_transaction_id FROM transactions WHERE id = ?::uuid",
                Object.class,
                feeTransactionId))
        .as("手续费行不写 related_transaction_id（那是汇兑损益专用）")
        .isNull();
    assertThat(transactionRows(p.account().ledgerId())).isEqualTo(2);

    // 独立的一笔：单独改成 0.60
    HttpResponse<String> edited =
        http.putRaw(
            txPath(p.account().ledgerId(), feeTransactionId),
            p.account().token(),
            expenseBody(p.cash().getId(), feeCategory, "0.60", DEC_29, Map.of()),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    assertThat(edited.statusCode()).isEqualTo(200);
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .isEqualByComparingTo(
            before.subtract(new BigDecimal("720.50")).subtract(new BigDecimal("0.60")));

    // 删除原交易不带动手续费行
    HttpResponse<String> deleted =
        http.delete(
            txPath(p.account().ledgerId(), (String) body.get("id")), p.account().token(), Map.of());
    assertThat(deleted.statusCode()).isEqualTo(204);
    assertThat(
            http.get(txPath(p.account().ledgerId(), feeTransactionId), p.account().token())
                .statusCode())
        .as("手续费行还在")
        .isEqualTo(200);

    // 最后删掉手续费行
    HttpResponse<String> feeDeleted =
        http.delete(
            txPath(p.account().ledgerId(), feeTransactionId), p.account().token(), Map.of());
    assertThat(feeDeleted.statusCode()).isEqualTo(204);
  }

  // ---------------------------------------------------------------- FX-I05：差额不大于 0 带 recordFee

  @Test
  @DisplayName("实扣不大于折算时勾选手续费：两次都是 422 VALIDATION_FAILED、明细恰好一条 recordFee（FX-I05）")
  void recordFeeWithNonPositiveDifferenceIsRejected() throws Exception {
    // FX-I05（需求 25；设计 1.4.2 节）：差额 0 和 −0.01 都不大于零，没有手续费可记；
    // 差额先按账户币种的小数位舍入再比（决策 17）
    TestClock.set(T0);
    P p = pWithUsd("fxfd");

    ErrorResponse zero =
        http.assertError(
            post(
                p.account(),
                expenseBody(
                    p.cash().getId(),
                    p.expenseCategory(),
                    "100.00",
                    DEC_29,
                    Map.of("currency", "USD", "settledAmount", "720.00", "recordFee", true))),
            422,
            "VALIDATION_FAILED");
    ErrorResponse negative =
        http.assertError(
            post(
                p.account(),
                expenseBody(
                    p.cash().getId(),
                    p.expenseCategory(),
                    "100.00",
                    DEC_29,
                    Map.of("currency", "USD", "settledAmount", "719.99", "recordFee", true))),
            422,
            "VALIDATION_FAILED");

    assertThat(zero.details())
        .as("差额 = 720.00 − 720.00 = 0")
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("recordFee", "UNEXPECTED"));
    assertThat(negative.details())
        .as("差额 = 719.99 − 720.00 = −0.01")
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("recordFee", "UNEXPECTED"));
    assertThat(transactionRows(p.account().ledgerId())).isZero();
  }

  // ---------------------------------------------------------------- FX-I06：手动汇率只作用于当笔

  @Test
  @DisplayName("手动汇率 7.25 只落在交易上、不进汇率表；第二笔自动取 7.2（FX-I06）")
  void manualRateStaysOnTheTransaction() throws Exception {
    // FX-I06（需求 20；BR-14；设计 1.7 节）：手动汇率不写进 exchange_rates（表只有 AUTO 的行），
    // 不影响别的交易
    TestClock.set(T0);
    P p = pWithUsd("fxfe");

    HttpResponse<String> manual =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "exchangeRate", "7.25", "settledAmount", "725.00")));

    assertThat(manual.statusCode()).isEqualTo(201);
    Map<String, Object> manualBody = readMap(manual);
    assertThat(manualBody.get("exchangeRate")).isEqualTo("7.25");
    assertThat(manualBody.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(rateRowCount("USD", "CNY", DEC_29))
        .as("exchange_rates 里还是只有夹具写的那一行 7.20（按那一天的键数）")
        .isEqualTo(1);

    HttpResponse<String> automatic =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.00")));

    assertThat(automatic.statusCode()).isEqualTo(201);
    Map<String, Object> automaticBody = readMap(automatic);
    assertThat(automaticBody.get("exchangeRate")).isEqualTo("7.2");
    assertThat(automaticBody.get("exchangeRateSource")).isEqualTo("AUTO");
  }

  // ---------------------------------------------------------------- FX-I07：汇率的校验

  @Test
  @DisplayName("汇率 0 和 −1 走领域兜底 TXN_EXCHANGE_RATE_INVALID，7 位小数被 @Digits 拦成 DIGITS（FX-I07）")
  void exchangeRateValidationRows() throws Exception {
    // FX-I07（需求 40；设计 1.4.3、2.4 节）：不是正数的汇率接口层不拦（@Digits 管不了符号），
    // 走到领域兜底；小数位超限的先被请求对象的 @Digits(fraction = 6) 拦下（明细码用约束的名字）
    TestClock.set(T0);
    P p = pWithUsd("fxff");

    ErrorResponse zero =
        http.assertError(
            post(
                p.account(),
                expenseBody(
                    p.cash().getId(),
                    p.expenseCategory(),
                    "100.00",
                    DEC_29,
                    Map.of("currency", "USD", "exchangeRate", "0", "settledAmount", "720.00"))),
            422,
            "TXN_EXCHANGE_RATE_INVALID");
    ErrorResponse negative =
        http.assertError(
            post(
                p.account(),
                expenseBody(
                    p.cash().getId(),
                    p.expenseCategory(),
                    "100.00",
                    DEC_29,
                    Map.of("currency", "USD", "exchangeRate", "-1", "settledAmount", "720.00"))),
            422,
            "TXN_EXCHANGE_RATE_INVALID");
    ErrorResponse tooManyDecimals =
        http.assertError(
            post(
                p.account(),
                expenseBody(
                    p.cash().getId(),
                    p.expenseCategory(),
                    "100.00",
                    DEC_29,
                    Map.of(
                        "currency",
                        "USD",
                        "exchangeRate",
                        "7.1234567",
                        "settledAmount",
                        "720.00"))),
            422,
            "VALIDATION_FAILED");

    assertThat(zero.message()).isNotBlank();
    assertThat(negative.message()).isNotBlank();
    assertThat(tooManyDecimals.details())
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("exchangeRate", "DIGITS"));
    assertThat(transactionRows(p.account().ledgerId())).isZero();
  }

  // ---------------------------------------------------------------- FX-I08：取不到汇率不能保存

  @Test
  @DisplayName("外币消费缺实扣是 REQUIRED；给了实扣、自动汇率取不到是 TXN_EXCHANGE_RATE_REQUIRED（FX-I08）")
  void missingSettledAndMissingRateAreRejected() throws Exception {
    // FX-I08（需求 19；设计 2.4 节）：SGD 在账本启用了、汇率表里没有它的行——
    // 币种与账户不同时实扣必填；自动汇率取不到、用户也没给手动就不能保存
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfh" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "SGD");
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");

    ErrorResponse withoutSettled =
        http.assertError(
            post(account, expenseBody(a.getId(), dining, "10", DEC_29, Map.of("currency", "SGD"))),
            422,
            "VALIDATION_FAILED");
    ErrorResponse withoutRate =
        http.assertError(
            post(
                account,
                expenseBody(
                    a.getId(),
                    dining,
                    "10",
                    DEC_29,
                    Map.of("currency", "SGD", "settledAmount", "5.00"))),
            422,
            "TXN_EXCHANGE_RATE_REQUIRED");

    assertThat(withoutSettled.details())
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("settledAmount", "REQUIRED"));
    assertThat(withoutRate.message()).isNotBlank();
    assertThat(transactionRows(account.ledgerId())).as("两笔都没有保存出交易").isZero();
  }

  // ---------------------------------------------------------------- FX-I09：账户币种不是本位币、交易币种和账户相同

  @Test
  @DisplayName("美元账户记美元：按自动汇率折算；不认手动汇率；同币种取不到汇率不能保存（FX-I09）")
  void sameCurrencyOnForeignAccount() throws Exception {
    // FX-I09（需求 26；补充说明第 13 条；设计 1.4.2 节）：交易币种和账户相同时只按自动汇率折算，
    // 这个情形不提供手动汇率（带了是 UNEXPECTED）；取不到汇率（SGD→CNY 没有行）不能保存
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfi" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD", "SGD");
    Account c = cashIn(account, "现金C", "500", "USD");
    Account f = cashIn(account, "现金F", "200", "SGD");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");

    HttpResponse<String> automatic =
        post(account, expenseBody(c.getId(), dining, "100.00", DEC_29, Map.of()));

    assertThat(automatic.statusCode()).as("响应正文：%s", automatic.body()).isEqualTo(201);
    Map<String, Object> body = readMap(automatic);
    assertThat(body.get("currency")).isEqualTo("USD");
    assertThat(body.get("baseAmount")).isEqualTo("720.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("settledAmount")).as("同币种没有实扣").isNull();

    ErrorResponse manual =
        http.assertError(
            post(
                account,
                expenseBody(c.getId(), dining, "100.00", DEC_29, Map.of("exchangeRate", "7.25"))),
            422,
            "VALIDATION_FAILED");
    assertThat(manual.details())
        .as("应用服务的 UNEXPECTED 只报先命中的那一条")
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("exchangeRate", "UNEXPECTED"));

    ErrorResponse noRate =
        http.assertError(
            post(account, expenseBody(f.getId(), dining, "10", DEC_29, Map.of())),
            422,
            "TXN_EXCHANGE_RATE_REQUIRED");
    assertThat(noRate.message()).isNotBlank();
  }

  // ---------------------------------------------------------------- FX-I10：金额按币种的小数位

  @Test
  @DisplayName("日元账户记 1000：金额输出 0 位、汇率 0.048、本位币 48.00；1000.5 被拦（FX-I10）")
  void jpyAmountScale() throws Exception {
    // FX-I10（需求 38、39、42；设计 1.4.3、2.5 节）：金额按交易币种 0 位输出、汇率削尾零、本位币按 2 位；
    // 说明保持领域服务现有的那句（控制者更正 9：接口的断言只核错误码）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfj" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "JPY");
    Account d = cashIn(account, "现金D", "10000", "JPY");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("JPY", "CNY", DEC_29, "0.048");

    HttpResponse<String> response =
        post(account, expenseBody(d.getId(), dining, "1000", DEC_29, Map.of()));

    assertThat(response.statusCode()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("amount")).as("按币种 0 位输出、不带小数").isEqualTo("1000");
    assertThat(body.get("currency")).isEqualTo("JPY");
    assertThat(body.get("exchangeRate")).isEqualTo("0.048");
    assertThat(body.get("baseAmount")).isEqualTo("48.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");

    ErrorResponse overScale =
        http.assertError(
            post(account, expenseBody(d.getId(), dining, "1000.5", DEC_29, Map.of())),
            422,
            "TXN_AMOUNT_SCALE_EXCEEDED");
    assertThat(overScale.message()).isNotBlank();
  }

  // ---------------------------------------------------------------- FX-I11、FX-I12：编辑时的汇率语义

  @Test
  @DisplayName("编辑自动来源的外币消费、改日期不带汇率字段：按新日期重取、实扣回默认（FX-I11）")
  void updateAutoSourceRefetchesRateForNewDate() throws Exception {
    // FX-I11（需求 28；设计 1.4.6 节）：12-22 是 7.00、12-26 是 7.10、别无 USD 行（直接 upsert）；
    // 原交易是 12-29 的自动行（自动取到 12-26 的 7.10）。改日期到 12-24：没有那天的行、
    // 用 12-22 的 7.00 顶替；来源是自动的行重取汇率后实扣回到新汇率的默认值（请求没带 settledAmount）
    TestClock.set(T0);
    P p = pWithUsdRates("fxfp");
    HttpResponse<String> created =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "710.00")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    Map<String, Object> original = readMap(created);
    assertThat(original.get("exchangeRate")).as("12-29 自动取到的是 12-26 的 7.10").isEqualTo("7.1");

    HttpResponse<String> updated =
        http.putRaw(
            txPath(p.account().ledgerId(), (String) original.get("id")),
            p.account().token(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                LocalDate.of(2026, 12, 24),
                Map.of("currency", "USD")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("transactionDate")).isEqualTo("2026-12-24");
    assertThat(body.get("exchangeRate")).as("12-24 没有行，用 12-22 的 7.00 顶替").isEqualTo("7");
    assertThat(body.get("settledAmount")).as("实扣回到新汇率的默认值 100 × 7.00").isEqualTo("700.00");
    assertThat(body.get("baseAmount")).isEqualTo("700.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
  }

  @Test
  @DisplayName("编辑手动来源的外币消费：不带汇率字段保持手动，带 restoreAutoRate 换回自动（FX-I12）")
  void updateManualSourceKeepsRateUntilRestore() throws Exception {
    // FX-I12（需求 27、28；设计 1.4.6 节）：手动的按新日期不重取（汇率 7.25 不变、实扣沿用 725.00）；
    // restoreAutoRate:true 把汇率换回交易日期的自动值（12-24 是 12-22 的 7.00）、实扣回默认、来源改 AUTO
    TestClock.set(T0);
    P p = pWithUsdRates("fxfq");
    HttpResponse<String> created =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "exchangeRate", "7.25", "settledAmount", "725.00")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    Map<String, Object> original = readMap(created);
    assertThat(original.get("exchangeRateSource")).isEqualTo("MANUAL");
    String path = txPath(p.account().ledgerId(), (String) original.get("id"));

    HttpResponse<String> keepManual =
        http.putRaw(
            path,
            p.account().token(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                LocalDate.of(2026, 12, 24),
                Map.of("currency", "USD")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(keepManual.statusCode()).as("响应正文：%s", keepManual.body()).isEqualTo(200);
    Map<String, Object> manualBody = readMap(keepManual);
    assertThat(manualBody.get("exchangeRate")).as("手动的按新日期不重取").isEqualTo("7.25");
    assertThat(manualBody.get("settledAmount")).as("实扣沿用原值").isEqualTo("725.00");
    assertThat(manualBody.get("exchangeRateSource")).isEqualTo("MANUAL");

    HttpResponse<String> restored =
        http.putRaw(
            path,
            p.account().token(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                LocalDate.of(2026, 12, 24),
                Map.of("currency", "USD", "restoreAutoRate", true)),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(restored.statusCode()).as("响应正文：%s", restored.body()).isEqualTo(200);
    Map<String, Object> restoredBody = readMap(restored);
    assertThat(restoredBody.get("exchangeRate")).as("换回 12-24 的自动 7.00").isEqualTo("7");
    assertThat(restoredBody.get("settledAmount")).as("实际扣款金额回到默认值").isEqualTo("700.00");
    assertThat(restoredBody.get("exchangeRateSource")).isEqualTo("AUTO");
  }

  // ---------------------------------------------------------------- FX-I13：收入也可以是外币

  @Test
  @DisplayName("外币收入：实扣（实收）360.00 进余额（FX-I13）")
  void foreignCurrencyIncome() throws Exception {
    // FX-I13（需求 29；设计 1.4.2 节）：收入和支出都可以是外币，实扣按同一套规则
    TestClock.set(T0);
    P p = pWithUsd("fxfk");
    UUID salary = presetCategoryId(p.account().ledgerId(), "工资收入");
    BigDecimal before = balanceOf(p.account(), p.cash().getId());

    HttpResponse<String> response =
        post(
            p.account(),
            incomeBody(
                p.cash().getId(),
                salary,
                "50.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "360.00")));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("type")).isEqualTo("INCOME");
    assertThat(body.get("currency")).isEqualTo("USD");
    assertThat(body.get("settledAmount")).isEqualTo("360.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .as("收入按实收金额进余额")
        .isEqualByComparingTo(before.add(new BigDecimal("360")));
  }

  // ---------------------------------------------------------------- FX-I15：手续费两行的幂等

  @Test
  @DisplayName("同一个幂等键发两次：两次响应逐字段相同、feeTransactionId 相同、库里只有两行（FX-I15）")
  void feeCreationIsIdempotent() throws Exception {
    // FX-I15（决策 17；设计 2.4 节）：存进幂等键的正文带着 feeTransactionId，
    // 重放时原交易和手续费两行的标识都不变
    TestClock.set(T0);
    P p = pWithUsd("fxfl");
    String key = UUID.randomUUID().toString();
    String body =
        expenseBody(
            p.cash().getId(),
            p.expenseCategory(),
            "100.00",
            DEC_29,
            Map.of("currency", "USD", "settledAmount", "720.50", "recordFee", true));

    HttpResponse<String> first =
        http.postRaw(
            txPath(p.account().ledgerId()),
            p.account().token(),
            body,
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", key));
    HttpResponse<String> second =
        http.postRaw(
            txPath(p.account().ledgerId()),
            p.account().token(),
            body,
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", key));

    assertThat(first.statusCode()).isEqualTo(201);
    assertThat(second.statusCode()).isEqualTo(201);
    // 用例的口径是“两次响应逐字段相同”：重放返回的是存进幂等键的正文（jsonb 读回来，键的顺序和空白被
    // PostgreSQL 重排过，RecordTransactionResult 的说明），按解析后的字段比对，不是逐字节比对
    assertThat(readMap(second)).as("重放的响应逐字段相同").isEqualTo(readMap(first));
    Map<String, Object> firstBody = readMap(first);
    String feeTransactionId = (String) firstBody.get("feeTransactionId");
    assertThat(feeTransactionId).as("feeTransactionId 非空").isNotNull();
    assertThat(readMap(second).get("feeTransactionId")).isEqualTo(feeTransactionId);
    assertThat(transactionRows(p.account().ledgerId())).as("库里只有原交易和手续费两行").isEqualTo(2);
  }

  // ---------------------------------------------------------------- FX-I16：手续费分类改名、隐藏、被合并之后照样落得下

  @Test
  @DisplayName("手续费分类改名、隐藏、被合并删除之后，勾选手续费照样落得下（FX-I16）")
  void feeCategoryFoundByLinkNameOrRebuilt() throws Exception {
    // FX-I16（需求 25；补充说明第 21 条；决策 18；设计 1.4.2 节）：三个账本各走一条路——
    // P1 的“手续费”改名成“银行手续费”（按 template_id 找到改了名的）；P2 的“手续费”已隐藏（隐藏的照用）；
    // P3 的“手续费”合并进别的分类再被物理删掉（按预置行补建，状态正常、template_id 是预置行的标识）。
    // P3 的造法照控制者更正 10：合并接口只把来源隐藏，预置分类经接口删除是 CAT_PRESET，
    // 所以合并之后用仓储把那一行物理删掉
    TestClock.set(T0);
    upsertRate("USD", "CNY", DEC_29, "7.20");
    P p1 = pWithUsd("fxfm");
    P p2 = pWithUsd("fxfn");
    P p3 = pWithUsd("fxfo");
    UUID feeInP1 = presetCategoryId(p1.account().ledgerId(), "手续费");
    UUID feeInP2 = presetCategoryId(p2.account().ledgerId(), "手续费");
    UUID feeInP3 = presetCategoryId(p3.account().ledgerId(), "手续费");
    // P1：经接口改名（整体替换：一级、图标清掉、两个标记都是假，和预置行的值一致）
    assertThat(
            http.putJson(
                    categoryPath(p1.account().ledgerId(), feeInP1),
                    p1.account().token(),
                    Map.of("name", "银行手续费"))
                .statusCode())
        .isEqualTo(200);
    // P2：经接口隐藏
    assertThat(
            http.postNoBody(
                    categoryPath(p2.account().ledgerId(), feeInP2) + "/hide",
                    p2.account().token(),
                    Map.of())
                .statusCode())
        .isEqualTo(200);
    // P3：经接口合并进“餐饮”（来源变成已隐藏），再用仓储把那一行物理删掉
    UUID diningInP3 = presetCategoryId(p3.account().ledgerId(), "餐饮");
    assertThat(
            http.postJson(
                    categoryPath(p3.account().ledgerId(), feeInP3) + "/merge",
                    p3.account().token(),
                    Map.of("targetId", diningInP3))
                .statusCode())
        .isEqualTo(200);
    Category merged =
        categoryRepository.findByLedgerIdAndId(p3.account().ledgerId(), feeInP3).orElseThrow();
    categoryRepository.delete(merged);

    Map.Entry<String, Map<String, Object>> fee1 = recordFeeExpense(p1);
    Map.Entry<String, Map<String, Object>> fee2 = recordFeeExpense(p2);
    Map.Entry<String, Map<String, Object>> fee3 = recordFeeExpense(p3);

    // P1：手续费行落在改了名的“银行手续费”上
    Category renamed =
        category(p1.account().ledgerId(), (String) fee1.getValue().get("categoryId"));
    assertThat(renamed.getName()).as("按 template_id 找到改了名的").isEqualTo("银行手续费");
    // P2：落在隐藏着的“手续费”上
    Category hidden = category(p2.account().ledgerId(), (String) fee2.getValue().get("categoryId"));
    assertThat(hidden.getName()).isEqualTo("手续费");
    assertThat(hidden.getStatus()).as("隐藏的照用").isEqualTo(CategoryStatus.HIDDEN);
    // P3：账本里新出现一个状态正常的“手续费”一级分类（按预置行补建），手续费行落在它上面
    Category rebuilt =
        category(p3.account().ledgerId(), (String) fee3.getValue().get("categoryId"));
    assertThat(rebuilt.getName()).isEqualTo("手续费");
    assertThat(rebuilt.getStatus()).as("补建出来的分类状态正常").isEqualTo(CategoryStatus.ACTIVE);
    assertThat(rebuilt.getTemplateId())
        .as("补建出的分类带着预置行的标识")
        .hasValue(UUID.fromString(FEE_TEMPLATE_ID));
    // 三笔的手续费行都是同账户、同日期、来源 MANUAL 的独立一笔
    for (Map.Entry<String, Map<String, Object>> fee : List.of(fee1, fee2, fee3)) {
      assertThat(fee.getValue().get("amount")).isEqualTo("0.50");
      assertThat(fee.getValue().get("source")).isEqualTo("MANUAL");
      assertThat(fee.getValue().get("transactionDate")).isEqualTo("2026-12-29");
    }
    assertThat(transactionRows(p1.account().ledgerId())).isEqualTo(2);
    assertThat(transactionRows(p2.account().ledgerId())).isEqualTo(2);
    assertThat(transactionRows(p3.account().ledgerId())).isEqualTo(2);
  }

  // ---------------------------------------------------------------- 显式传 false 的可选布尔算没带（补充说明第五节）

  @Test
  @DisplayName("转账带 recordFee:false：false 算没带，201 照常转账（补充说明第五节）")
  void transferWithExplicitFalseRecordFeeIsAccepted() throws Exception {
    // 补充说明第五节：“Boolean.TRUE.equals(x) 算‘带了’，false 算没带”——前端把整个表单对象
    // 序列化时会把无操作的 false 一并带上，这类请求应当放行；响应和落库与不带这个字段时一致
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfr" + suffix());
    Account a = cash(account, "现金A", "1000");
    Account a2 = cash(account, "现金A2", "0");

    HttpResponse<String> response =
        post(
            account, transferBody(a.getId(), a2.getId(), "60", DEC_29, Map.of("recordFee", false)));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("type")).isEqualTo("TRANSFER");
    assertThat(body.get("toAccountId")).isEqualTo(a2.getId().toString());
    assertThat(body.get("settledAmount")).as("转账没有实扣").isNull();
    assertThat(body.get("feeTransactionId")).as("false 算没带，不代建手续费").isNull();
    assertThat(transactionRows(account.ledgerId())).isEqualTo(1);
  }

  @Test
  @DisplayName("同币种的支出带 restoreAutoRate:false：false 算没带，201 和不带时一致（补充说明第五节）")
  void sameCurrencyExpenseWithExplicitFalseRestoreAutoRateIsAccepted() throws Exception {
    // 同上：同币种的行不认恢复自动汇率，但显式传 false 算没带、放行
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfs" + suffix());
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");

    HttpResponse<String> response =
        post(
            account,
            expenseBody(a.getId(), dining, "100.00", DEC_29, Map.of("restoreAutoRate", false)));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("currency")).isEqualTo("CNY");
    assertThat(body.get("exchangeRate")).isEqualTo("1");
    assertThat(body.get("settledAmount")).isNull();
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(transactionRows(account.ledgerId())).isEqualTo(1);
  }

  @Test
  @DisplayName("编辑外币支出带 recordFee:false：false 算没带，200、不代建手续费（补充说明第五节）")
  void fxEditWithExplicitFalseRecordFeeIsAccepted() throws Exception {
    // 编辑不代建手续费（需求 25），显式传 false 同样算没带：放行、手续费行不建
    TestClock.set(T0);
    P p = pWithUsd("fxft");
    HttpResponse<String> created =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.00")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    Map<String, Object> original = readMap(created);

    HttpResponse<String> updated =
        http.putRaw(
            txPath(p.account().ledgerId(), (String) original.get("id")),
            p.account().token(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.00", "recordFee", false)),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("settledAmount")).as("和没带这个字段时一致").isEqualTo("720.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("feeTransactionId")).as("false 算没带，不代建手续费").isNull();
    assertThat(transactionRows(p.account().ledgerId())).as("库里只有原交易这一行").isEqualTo(1);
  }

  // ---------------------------------------------------------------- 同币种的行编辑成外币消费、没带实扣

  @Test
  @DisplayName("同币种的行编辑成外币消费、没带实扣：实扣落成默认值（原币 × 汇率按账户币种舍入）")
  void editingSameCurrencyRowIntoForeignCurrencyDefaultsSettledAmount() throws Exception {
    // 控制者核过的口径（Task 4 报告第七节第 2 条）：来源手动、请求没带实扣、原来的实扣是空
    // （同币种的行改成外币消费）——实扣落成默认值（原币金额 × 汇率，按账户币种的小数位 HALF_UP），
    // 外币消费的行必须有实扣（设计 2.4 节的口径）
    TestClock.set(T0);
    P p = pWithUsd("fxfu");
    HttpResponse<String> created =
        post(
            p.account(),
            expenseBody(p.cash().getId(), p.expenseCategory(), "100.00", DEC_29, Map.of()));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    Map<String, Object> original = readMap(created);
    assertThat(original.get("settledAmount")).as("原来的同币种行没有实扣").isNull();

    HttpResponse<String> updated =
        http.putRaw(
            txPath(p.account().ledgerId(), (String) original.get("id")),
            p.account().token(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "exchangeRate", "7.20")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("currency")).isEqualTo("USD");
    assertThat(body.get("exchangeRate")).isEqualTo("7.2");
    assertThat(body.get("settledAmount")).as("实扣落成默认值 100.00 × 7.20").isEqualTo("720.00");
    assertThat(body.get("exchangeRateSource")).as("带 exchangeRate 按手动").isEqualTo("MANUAL");
    assertThat(body.get("baseAmount")).as("账户币种就是本位币，本位币金额等于实扣").isEqualTo("720.00");
    BigDecimal settledInDb =
        jdbcTemplate.queryForObject(
            "SELECT settled_amount FROM transactions WHERE id = ?::uuid",
            BigDecimal.class,
            (String) original.get("id"));
    assertThat(settledInDb).as("库里这一行的 settled_amount 和响应一致").isEqualByComparingTo("720.00");
  }

  // --------------------------------------- FX-I17 到 I20：编辑时币种对变了就按新建的规则重新解析（设计 1.4.6 节 v0.3）

  /**
   * FX-I17 到 I19 的底子：账本启用 {CNY,USD,JPY}、账户 A（人民币、期初 1000）上一笔 12-29 的美元支出 50.00（手动 7.25、实扣 362.50）。
   */
  private Map<String, Object> manualUsdExpenseOnA(
      TestAccounts.TestAccount account, Account a, UUID dining) throws Exception {
    HttpResponse<String> created =
        post(
            account,
            expenseBody(
                a.getId(),
                dining,
                "50.00",
                DEC_29,
                Map.of("currency", "USD", "exchangeRate", "7.25", "settledAmount", "362.50")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    return readMap(created);
  }

  @Test
  @DisplayName("编辑外币消费换成日元账户、不带汇率和实扣：按新币种对重取交叉汇率 150、实扣回默认、来源 AUTO（FX-I17）")
  void editingExpenseToJpyAccountRefetchesCrossRate() throws Exception {
    // FX-I17（需求 27；设计 1.4.6 节）：换了币种的账户不沿用旧值——旧的手动 7.25 和实扣 362.50 属于 USD→CNY，
    // 换成日元账户后按新建的规则重新解析：交叉 7.20 ÷ 0.048 = 150、实扣回默认 7500（日元 0 位）、来源 AUTO
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfv" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD", "JPY");
    Account a = cash(account, "现金A", "1000");
    Account d = cashIn(account, "现金D", "10000", "JPY");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    upsertRate("JPY", "CNY", DEC_29, "0.048");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);
    assertThat(original.get("exchangeRateSource")).isEqualTo("MANUAL");

    HttpResponse<String> updated =
        http.putRaw(
            txPath(account.ledgerId(), (String) original.get("id")),
            account.token(),
            expenseBody(d.getId(), dining, "50.00", DEC_29, Map.of("currency", "USD")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("exchangeRate")).as("USD→JPY 的自动交叉汇率 7.20 ÷ 0.048").isEqualTo("150");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("settledAmount")).as("50.00 × 150 的默认值，日元 0 位").isEqualTo("7500");
    assertThat(body.get("baseAmount")).as("7500 × 0.048").isEqualTo("360.00");
    assertThat(balanceOf(account, a.getId())).as("A 的余额回到期初").isEqualByComparingTo("1000.00");
    assertThat(balanceOf(account, d.getId()))
        .as("D 的余额按实扣 7500 记（数值比较，控制者更正 4）")
        .isEqualByComparingTo("2500");
    assertRowMatchesResponse(
        account.ledgerId(), (String) original.get("id"), "150", "AUTO", "7500");
  }

  @Test
  @DisplayName("编辑外币消费换成同币种的美元账户、不带汇率和实扣：变成同币种的行、没有实扣、来源 AUTO（FX-I18）")
  void editingExpenseToSameCurrencyAccountDropsSettledAmount() throws Exception {
    // FX-I18（需求 27；设计 1.4.6 节）：换成同币种的账户（USD 交易、USD 账户）照同币种的规则——
    // 没有实扣、汇率取 USD→CNY 的自动 7.20、来源 AUTO（现状本来就绿：同币种的分支本来就重取，如实报告）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfw" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account a = cash(account, "现金A", "1000");
    Account c = cashIn(account, "现金C", "500", "USD");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);

    HttpResponse<String> updated =
        http.putRaw(
            txPath(account.ledgerId(), (String) original.get("id")),
            account.token(),
            expenseBody(c.getId(), dining, "50.00", DEC_29, Map.of("currency", "USD")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("settledAmount")).as("同币种的行没有实扣").isNull();
    assertThat(body.get("exchangeRate")).as("USD→CNY 的自动汇率").isEqualTo("7.2");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("baseAmount")).as("50.00 × 7.20").isEqualTo("360.00");
    assertThat(balanceOf(account, c.getId())).isEqualByComparingTo("450.00");
    assertRowMatchesResponse(account.ledgerId(), (String) original.get("id"), "7.2", "AUTO", null);
  }

  @Test
  @DisplayName("编辑外币消费换成日元账户、带手动汇率 148：按手动、实扣回默认 7400、来源 MANUAL（FX-I19）")
  void editingExpenseToJpyAccountWithManualRateUsesIt() throws Exception {
    // FX-I19（需求 27；设计 1.4.6 节）：带了手动汇率按手动处理（币种对变了不影响“带了就按带的”），
    // 实扣没带、币种对变了也不沿用旧值——按新汇率的默认值 50.00 × 148 落库（日元 0 位）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfx" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD", "JPY");
    Account a = cash(account, "现金A", "1000");
    Account d = cashIn(account, "现金D", "10000", "JPY");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    upsertRate("JPY", "CNY", DEC_29, "0.048");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);

    HttpResponse<String> updated =
        http.putRaw(
            txPath(account.ledgerId(), (String) original.get("id")),
            account.token(),
            expenseBody(
                d.getId(),
                dining,
                "50.00",
                DEC_29,
                Map.of("currency", "USD", "exchangeRate", "148")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("exchangeRate")).isEqualTo("148");
    assertThat(body.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(body.get("settledAmount")).as("50.00 × 148 的默认值").isEqualTo("7400");
    assertThat(body.get("baseAmount")).as("7400 × 0.048").isEqualTo("355.20");
    assertRowMatchesResponse(
        account.ledgerId(), (String) original.get("id"), "148", "MANUAL", "7400");
  }

  @Test
  @DisplayName("编辑外币消费把交易的币种改成欧元、账户不变、不带汇率和实扣：重取 EUR→CNY 的 7.8、来源 AUTO（FX-I20）")
  void editingExpenseWithChangedCurrencyRefetchesRate() throws Exception {
    // FX-I20（需求 27；设计 1.4.6 节）：交易的币种变了、币种对不同——不沿用旧的手动 7.25 和实扣 725.00，
    // 按新建的规则重取 EUR→CNY 的自动 7.80、实扣回默认 780.00
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxfy" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD", "EUR");
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    upsertRate("EUR", "CNY", DEC_29, "7.80");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);

    HttpResponse<String> updated =
        http.putRaw(
            txPath(account.ledgerId(), (String) original.get("id")),
            account.token(),
            expenseBody(a.getId(), dining, "100.00", DEC_29, Map.of("currency", "EUR")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("currency")).isEqualTo("EUR");
    assertThat(body.get("exchangeRate")).as("EUR→CNY 的自动汇率").isEqualTo("7.8");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("settledAmount")).as("100.00 × 7.80 的默认值").isEqualTo("780.00");
    assertThat(body.get("baseAmount")).as("账户币种就是本位币，本位币金额等于实扣").isEqualTo("780.00");
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("220.00");
    assertRowMatchesResponse(
        account.ledgerId(), (String) original.get("id"), "7.8", "AUTO", "780.00");
  }

  /**
   * 库里这一行的汇率、来源和实扣和响应一致（FX-I17 到 I20 都核；实扣传 {@code null} 是同币种的行——库里应为空）。 汇率削掉列补的尾零再比较（{@code
   * numeric(24,10)} 的列读出来一律 10 位小数）。
   */
  private void assertRowMatchesResponse(
      UUID ledgerId, String transactionId, String rate, String source, String settled) {
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT exchange_rate::text, exchange_rate_source::text, settled_amount::text"
                + " FROM transactions WHERE id = ?::uuid AND ledger_id = ?::uuid",
            transactionId,
            ledgerId.toString());
    BigDecimal stripped = new BigDecimal((String) row.get("exchange_rate")).stripTrailingZeros();
    assertThat(stripped.scale() < 0 ? stripped.setScale(0) : stripped)
        .isEqualTo(new BigDecimal(rate));
    assertThat(row.get("exchange_rate_source")).isEqualTo(source);
    if (settled == null) {
      assertThat(row.get("settled_amount")).as("同币种的行没有实扣").isNull();
    } else {
      assertThat(new BigDecimal((String) row.get("settled_amount"))).isEqualByComparingTo(settled);
    }
  }

  // --------------------------------------- FX-I21、FX-I22：账本停用了币种之后编辑那个币种的已有交易（需求第 11 条；收尾的评审挑出来）

  @Test
  @DisplayName("账本停用美元后编辑美元的支出、不带 currency：币种、汇率、来源、实扣照旧，只改备注（FX-I21）")
  void editingForeignRowAfterCurrencyDisabledKeepsCurrencyWhenOmitted() throws Exception {
    // FX-I21（需求第 11 条；设计 2.4 节、1.4.6 节）：停用美元不影响已有的交易——表单在只启用人民币的账本里
    // 不渲染币种下拉、也不带 currency；服务端编辑缺省沿用这一笔原来的币种（不是账户币种），
    // 不把 50.00 USD 静默改成 50.00 CNY、丢掉实扣和来源
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxdc" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);
    // 停用美元：账本只剩人民币（没有美元账户，需求第 10 条不拦）
    testLedgers.enableCurrencies(account.ledgerId(), "CNY");

    HttpResponse<String> updated =
        http.putRaw(
            txPath(account.ledgerId(), (String) original.get("id")),
            account.token(),
            expenseBody(a.getId(), dining, "50.00", DEC_29, Map.of("note", "停用之后改备注")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(updated.statusCode()).as("响应正文：%s", updated.body()).isEqualTo(200);
    Map<String, Object> body = readMap(updated);
    assertThat(body.get("currency")).as("币种照旧").isEqualTo("USD");
    assertThat(body.get("amount")).isEqualTo("50.00");
    assertThat(body.get("exchangeRate")).as("手动来源的汇率保持原值").isEqualTo("7.25");
    assertThat(body.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(body.get("settledAmount")).as("实扣沿用原值").isEqualTo("362.50");
    assertThat(body.get("baseAmount")).isEqualTo("362.50");
    assertThat(body.get("note")).isEqualTo("停用之后改备注");
    assertThat(balanceOf(account, a.getId()))
        .as("余额不变：期初 1000 − 实扣 362.50")
        .isEqualByComparingTo("637.50");
    assertRowMatchesResponse(
        account.ledgerId(), (String) original.get("id"), "7.25", "MANUAL", "362.50");
  }

  @Test
  @DisplayName("账本停用美元后把美元的支出改成没启用的欧元：422、明细 currency；改成启用的人民币照常（FX-I22）")
  void editingDisabledCurrencyRowToAnotherDisabledCurrencyIsRejected() throws Exception {
    // FX-I22（需求第 11 条；设计 2.4 节）：没改币种才放行已停用的币种；改成另一个没启用的币种仍按新建的规则拒，
    // 改成启用的（和账户同币种的人民币）照常变成同币种的行
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("fxdr" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account a = cash(account, "现金A", "1000");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");
    upsertRate("USD", "CNY", DEC_29, "7.20");
    Map<String, Object> original = manualUsdExpenseOnA(account, a, dining);
    testLedgers.enableCurrencies(account.ledgerId(), "CNY");
    String path = txPath(account.ledgerId(), (String) original.get("id"));

    HttpResponse<String> rejected =
        http.putRaw(
            path,
            account.token(),
            expenseBody(a.getId(), dining, "50.00", DEC_29, Map.of("currency", "EUR")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    ErrorResponse error = http.assertError(rejected, 422, "VALIDATION_FAILED");
    assertThat(error.details()).hasSize(1);
    assertThat(error.details().get(0).field()).isEqualTo("currency");
    assertThat(error.details().get(0).code()).isEqualTo("UNEXPECTED");
    assertRowMatchesResponse(
        account.ledgerId(), (String) original.get("id"), "7.25", "MANUAL", "362.50");

    HttpResponse<String> toCny =
        http.putRaw(
            path,
            account.token(),
            expenseBody(a.getId(), dining, "50.00", DEC_29, Map.of("currency", "CNY")),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    assertThat(toCny.statusCode()).as("响应正文：%s", toCny.body()).isEqualTo(200);
    Map<String, Object> body = readMap(toCny);
    assertThat(body.get("currency")).isEqualTo("CNY");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("settledAmount")).as("同币种的行没有实扣").isNull();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("950.00");
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 一套“启用了美元的账本”：账本 P（人民币本位币，启用 {CNY, USD}）、现金账户 A（人民币、期初 1000）、支出分类。 */
  private record P(TestAccounts.TestAccount account, Account cash, UUID expenseCategory) {}

  private P pWithUsd(String usernamePrefix) {
    TestAccounts.TestAccount account = testAccounts.create(usernamePrefix + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account cash = cash(account, "现金A", "1000");
    UUID expense = presetCategoryId(account.ledgerId(), "餐饮");
    // 汇率行每条用例自己写（fixed 替身只供补拉用，查询服务读的是表；用例之间互不依赖）
    upsertRate("USD", "CNY", DEC_29, "7.20");
    return new P(account, cash, expense);
  }

  /**
   * 一套“启用了美元的账本”，汇率行只有用例自己写的两行（12-22 的 7.00、12-26 的 7.10，别无 USD 行）： FX-I11、I12 的前置条件——12-29 的自动汇率取
   * 12-26 的 7.10（最新的顶替）。
   */
  private P pWithUsdRates(String usernamePrefix) {
    TestAccounts.TestAccount account = testAccounts.create(usernamePrefix + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account cash = cash(account, "现金A", "1000");
    UUID expense = presetCategoryId(account.ledgerId(), "餐饮");
    // 用例的前置条件是“别无 USD 行”：别的用例（pWithUsd）在共享的测试库里写过 12-29 的 7.20，
    // 先清掉这个币种对的行再写 12-22、12-26——需要 12-29 那行的用例都在自己的前置里重写，互不依赖
    jdbcTemplate.update(
        "DELETE FROM exchange_rates WHERE source_currency = ? AND target_currency = ?",
        "USD",
        "CNY");
    upsertRate("USD", "CNY", LocalDate.of(2026, 12, 22), "7.00");
    upsertRate("USD", "CNY", LocalDate.of(2026, 12, 26), "7.10");
    return new P(account, cash, expense);
  }

  /**
   * FX-I16 的一笔：实扣大于折算、勾选手续费，返回（手续费行的标识，手续费行的详情正文）—— 手续费落在哪个分类要读手续费行自己的 {@code
   * categoryId}（原交易的分类是用户选的那个）。
   */
  private Map.Entry<String, Map<String, Object>> recordFeeExpense(P p) throws Exception {
    HttpResponse<String> response =
        post(
            p.account(),
            expenseBody(
                p.cash().getId(),
                p.expenseCategory(),
                "100.00",
                DEC_29,
                Map.of("currency", "USD", "settledAmount", "720.50", "recordFee", true)));
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    String feeTransactionId = (String) body.get("feeTransactionId");
    assertThat(feeTransactionId).as("手续费行的标识非空").isNotNull();
    HttpResponse<String> feeResponse =
        http.get(txPath(p.account().ledgerId(), feeTransactionId), p.account().token());
    assertThat(feeResponse.statusCode()).isEqualTo(200);
    return Map.entry(feeTransactionId, readMap(feeResponse));
  }

  /** 造一个人民币现金账户，期初日期用用例的 12-01。 */
  private Account cash(TestAccounts.TestAccount owner, String name, String openingBalance) {
    return cashIn(owner, name, openingBalance, "CNY");
  }

  /** 造一个指定币种的现金账户（夹具直接用仓储建账户，账本要先启用这个币种）。 */
  private Account cashIn(
      TestAccounts.TestAccount owner, String name, String openingBalance, String currency) {
    return testAccounts.createAccount(
        owner.ledgerId(),
        owner.userId(),
        name,
        AccountType.CASH,
        currency,
        null,
        openingBalance,
        OPENING_DEC_1);
  }

  /** 写一行自动汇率（账本设置保存后的补拉在后面的任务，这个任务里汇率行直接 upsert）。 */
  private void upsertRate(String source, String target, LocalDate date, String rate) {
    exchangeRates.upsert(
        ExchangeRate.of(
            idGenerator.next(), source, target, date, new BigDecimal(rate), Instant.now(clock)));
  }

  /** exchange_rates 里一个币种对在指定日期的行数（FX-I06 用；别的用例的行日期不同，不掺进来）。 */
  private int rateRowCount(String source, String target, LocalDate date) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM exchange_rates"
                + " WHERE source_currency = ? AND target_currency = ? AND rate_date = ?",
            Integer.class,
            source,
            target,
            java.sql.Date.valueOf(date));
    return count == null ? 0 : count;
  }

  /** 账本里第一个指定名称的预置分类（餐饮、工资收入、手续费都在预置里）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 按标识读一个分类。 */
  private Category category(UUID ledgerId, String categoryId) {
    return categoryRepository
        .findByLedgerIdAndId(ledgerId, UUID.fromString(categoryId))
        .orElseThrow();
  }

  /** 支出的请求体：额外字段由用例给（currency、exchangeRate、settledAmount、recordFee）。 */
  private String expenseBody(
      UUID accountId, UUID categoryId, String amount, LocalDate date, Map<String, Object> extra) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "EXPENSE");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date.toString());
    body.putAll(extra);
    return json(body);
  }

  /** 收入的请求体：额外字段由用例给。 */
  private String incomeBody(
      UUID accountId, UUID categoryId, String amount, LocalDate date, Map<String, Object> extra) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "INCOME");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date.toString());
    body.putAll(extra);
    return json(body);
  }

  /** 转账的请求体：额外字段由用例给。 */
  private String transferBody(
      UUID fromAccountId,
      UUID toAccountId,
      String amount,
      LocalDate date,
      Map<String, Object> extra) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "TRANSFER");
    body.put("amount", amount);
    body.put("fromAccountId", fromAccountId.toString());
    body.put("toAccountId", toAccountId.toString());
    body.put("transactionDate", date.toString());
    body.putAll(extra);
    return json(body);
  }

  /** 记一笔（带幂等键的 JSON POST）。 */
  private HttpResponse<String> post(TestAccounts.TestAccount owner, String body) throws Exception {
    return http.postRaw(
        txPath(owner.ledgerId()),
        owner.token(),
        body,
        Map.of(
            HttpHeaders.CONTENT_TYPE,
            "application/json",
            "Idempotency-Key",
            UUID.randomUUID().toString()));
  }

  /** 现金账户的余额（GET /accounts，含已归档的）。 */
  private BigDecimal balanceOf(TestAccounts.TestAccount owner, UUID accountId) throws Exception {
    Map<String, Object> accounts = readMap(accountsResponse(owner));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) accounts.get("items");
    for (Map<String, Object> item : items) {
      if (UUID.fromString(item.get("id").toString()).equals(accountId)) {
        return new BigDecimal(item.get("balance").toString());
      }
    }
    throw new AssertionError("账户不在列表里：" + accountId);
  }

  /** 账户列表的合计（GET /accounts 的 totals）。 */
  private Map<String, Object> totalsOf(TestAccounts.TestAccount owner) throws Exception {
    Map<String, Object> accounts = readMap(accountsResponse(owner));
    @SuppressWarnings("unchecked")
    Map<String, Object> totals = (Map<String, Object>) accounts.get("totals");
    return totals;
  }

  private HttpResponse<String> accountsResponse(TestAccounts.TestAccount owner) throws Exception {
    return http.get(
        "/api/v1/ledgers/" + owner.ledgerId() + "/accounts?includeArchived=true", owner.token());
  }

  /** transactions 表里这个账本的行数。 */
  private int transactionRows(UUID ledgerId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM transactions WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    return count == null ? 0 : count;
  }

  /** 响应正文读成 Map（逐字段断言用）。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }

  private String txPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transactions";
  }

  private String txPath(UUID ledgerId, String transactionId) {
    return txPath(ledgerId) + "/" + transactionId;
  }

  private String txPath(UUID ledgerId, UUID transactionId) {
    return txPath(ledgerId, transactionId.toString());
  }

  private String categoryPath(UUID ledgerId, UUID categoryId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories/" + categoryId;
  }
}
