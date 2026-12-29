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
 * 跨币种转账与汇兑损益（F-005 决策 06；设计 1.4.5 节）：同币种不变、自动交叉汇率、给汇率或给转入金额、 两条变动的本位币金额、损益行的生成与属性、损益行不能单独改删、
 * 编辑重算的联动、删除联动、同一种外币的两个账户、分类改名或被合并之后照样落得下、字段集。 用例是 TRF-I01 到 TRF-I12 和 FX-I14（FX-I14
 * 的字段集在跨币种转账的任务），见 features/F-005-multi-currency/test-cases/跨币种转账.md 第 3 章和 外币记账.md 第 3 章。
 *
 * <p>夹具照 README 第 1 章：账本 P（本位币人民币），账户 A（现金人民币、期初 1000.00）、A2（现金人民币、期初 0）、 C（现金美元、期初
 * 500.00）、D（现金日元、期初 10000）、F（现金新加坡元）、G（现金美元）； 时间拨到 T0（2026-12-29T01:00:00Z，上海 09:00），“今天”是
 * 2026-12-29。 启用外币经 {@link TestLedgers#enableCurrencies}（不走接口），汇率行直接 {@code upsert}，交易走接口。 响应按
 * {@code Map} 逐字段断言；账户余额按数值比较（控制者更正 4：账户侧按币种位输出在账户的任务里）。 用例之间互不依赖，各自造数据。
 *
 * <p>多条用例共用 (USD,CNY,2026-12-29,7.20)、(JPY,CNY,2026-12-29,0.048) 这两行汇率——共享的测试库里同键的行被 {@code upsert}
 * 成同一个值（评审轻微 5 点名的口径）：断言依赖的是“这一天的值”，不是“只有这一行”。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransferCrossCurrencyIntegrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-12-29 01 点，账本时区（Asia/Shanghai）的今天是 2026-12-29。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 用例里交易的日期：“今天”（2026-12-29）。 */
  private static final LocalDate DEC_29 = LocalDate.of(2026, 12, 29);

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 预置行“汇兑收益”的固定标识（V0007；决策 18）：TRF-I12 里核对补建出的分类带着它。 */
  private static final String GAIN_TEMPLATE_ID = "00000000-0000-0000-0000-000000000023";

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
    // 记一笔的幂等键的行落在共享的测试库里，用完清掉自己的行（照 TransactionForeignCurrencyIntegrationTest 的做法）
    jdbcTemplate.update(
        "DELETE FROM idempotency_keys WHERE user_id IN"
            + " (SELECT id FROM users WHERE username LIKE 'trf%')");
    TestClock.reset();
  }

  // ---------------------------------------------------------------- TRF-I01：同币种的转账行为不变

  @Test
  @DisplayName(
      "同币种转账不带新字段：201、两腿按同币种补全（conversionRate 1、toAmount = 金额）；带 toAmount 是 UNEXPECTED（TRF-I01）")
  void sameCurrencyTransferCompletesBothLegs() throws Exception {
    // TRF-I01（需求 30；设计 2.4 节）：账户 A、A2 都人民币（控制者更正 4：A2 是现金、B 是信用卡不能作为交易的账户）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("trfa" + suffix());
    Account a = cash(account, "现金A", "1000");
    Account a2 = cash(account, "现金A2", "0");

    HttpResponse<String> response =
        post(account, transferBody(a.getId(), a2.getId(), "100.00", DEC_29, Map.of()));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("toCurrency")).as("同币种：toCurrency = 账户币种").isEqualTo("CNY");
    assertThat(body.get("toAmount")).as("同币种：toAmount = 金额").isEqualTo("100.00");
    assertThat(body.get("conversionRate")).isEqualTo("1");
    assertThat(body.get("toExchangeRate")).as("TRF-I01 期望 \"1\"").isEqualTo("1");
    assertThat(body.get("baseAmount")).isEqualTo("100.00");
    assertThat(body.get("toBaseAmount")).isEqualTo("100.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("relatedTransactionId")).as("转账行没有关联交易").isNull();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("900");
    assertThat(balanceOf(account, a2.getId())).isEqualByComparingTo("100");

    // 第二次：同款带 toAmount 是 UNEXPECTED（同币种转账带跨币种字段；应用服务的 UNEXPECTED 只报先命中的那一条）
    ErrorResponse unexpected =
        http.assertError(
            post(
                account,
                transferBody(a.getId(), a2.getId(), "100.00", DEC_29, Map.of("toAmount", "10.00"))),
            422,
            "VALIDATION_FAILED");
    assertThat(unexpected.details())
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("toAmount", "UNEXPECTED"));
    assertThat(transactionRows(account.ledgerId())).as("第二次没有保存出交易").isEqualTo(1);
  }

  // ---------------------------------------------------------------- TRF-I02：自动交叉汇率与损益行

  @Test
  @DisplayName("跨币种转账不给汇率和转入金额：自动交叉 0.138889、转入 13.89、两腿 100.00/100.01、损益行收入 0.01 挂 C（TRF-I02）")
  void crossCurrencyTransferWithAutoRateCreatesGainRow() throws Exception {
    // TRF-I02（需求 31 到 34；决策 06；设计 1.4.5 节）：交叉 = 1 ÷ 7.20 → 6 位 HALF_UP；转入 100 × 0.138889 = 13.8889
    // → 13.89；
    // 转入腿 13.89 × 7.20 = 100.008 → 100.01；差额 +0.01 记收入，挂在转入账户名下、不改变余额
    TestClock.set(T0);
    P p = pWithUsd("trfb");
    UUID gainCategory = presetCategoryId(p.account().ledgerId(), "汇兑收益");

    HttpResponse<String> response =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("conversionRate")).as("1 ÷ 7.20 → 0.138889").isEqualTo("0.138889");
    assertThat(body.get("toAmount")).as("100 × 0.138889 → 13.89").isEqualTo("13.89");
    assertThat(body.get("toCurrency")).isEqualTo("USD");
    assertThat(body.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(body.get("baseAmount")).isEqualTo("100.00");
    assertThat(body.get("toBaseAmount")).as("13.89 × 7.20 = 100.008 → 100.01").isEqualTo("100.01");
    String transferId = (String) body.get("id");

    // 损益行：收入 0.01、“汇兑收益”、币种 CNY、挂 C、指向这笔转账、汇率 1、来源 FX_GAIN_LOSS
    Map<String, Object> fxRow = fxRowOf(p.account().ledgerId(), transferId);
    assertThat(fxRow.get("type")).isEqualTo("INCOME");
    assertThat((BigDecimal) fxRow.get("amount")).as("差额的绝对值").isEqualByComparingTo("0.01");
    assertThat(fxRow.get("currency")).as("损益行按本位币记（补充说明第 11 条）").isEqualTo("CNY");
    assertThat(fxRow.get("categoryId")).isEqualTo(gainCategory.toString());
    assertThat(fxRow.get("accountId")).as("挂在转入账户名下（需求 34）").isEqualTo(p.usd().getId().toString());
    assertThat(fxRow.get("relatedTransactionId")).isEqualTo(transferId);
    assertThat(fxRow.get("exchangeRate")).isEqualTo("1");
    assertThat(fxRow.get("source")).isEqualTo("FX_GAIN_LOSS");
    assertThat(fxRow.get("principalAmount")).as("不计本金往来（需求 34）").isNull();
    assertThat(fxRow.get("createdBy")).as("系统生成的行为空").isNull();
    assertThat(transactionRows(p.account().ledgerId())).isEqualTo(2);

    // 损益不改余额：A 900.00、C 513.89（500 + 13.89，0.01 不计）
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .as("A 的余额（数值比较，控制者更正 4）")
        .isEqualByComparingTo("900.00");
    assertThat(balanceOf(p.account(), p.usd().getId()))
        .as("C 的余额不含损益的 0.01")
        .isEqualByComparingTo("513.89");
  }

  // ---------------------------------------------------------------- TRF-I03：只给转入金额，反算汇率

  @Test
  @DisplayName("跨币种转账只给转入金额 14.00：反算汇率 0.14、来源手动、转入腿 100.80、损益行收入 0.80（TRF-I03）")
  void crossCurrencyTransferWithToAmountReversesRate() throws Exception {
    // TRF-I03（需求 31；设计 1.4.5 节）：反算 14.00 ÷ 100 = 0.14（6 位 HALF_UP）；14.00 × 7.20 = 100.80
    TestClock.set(T0);
    P p = pWithUsd("trfc");

    HttpResponse<String> response =
        post(
            p.account(),
            transferBody(
                p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of("toAmount", "14.00")));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("conversionRate")).as("14.00 ÷ 100 = 0.14").isEqualTo("0.14");
    assertThat(body.get("toAmount")).isEqualTo("14.00");
    assertThat(body.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(body.get("toBaseAmount")).isEqualTo("100.80");
    Map<String, Object> fxRow = fxRowOf(p.account().ledgerId(), (String) body.get("id"));
    assertThat(fxRow.get("type")).isEqualTo("INCOME");
    assertThat((BigDecimal) fxRow.get("amount"))
        .as("100.80 − 100.00 = 0.80")
        .isEqualByComparingTo("0.80");
  }

  // ---------------------------------------------------------------- TRF-I04：只给汇率，转入金额按它算

  @Test
  @DisplayName("跨币种转账只给汇率 0.15：转入金额 15.00、来源手动、手动汇率不进汇率数据（TRF-I04）")
  void crossCurrencyTransferWithConversionRateComputesToAmount() throws Exception {
    // TRF-I04（需求 20、31；设计 1.4.5 节）：100 × 0.15 = 15.00（按转入币种 2 位）；手动汇率只作用于当笔（BR-14）
    TestClock.set(T0);
    P p = pWithUsd("trfd");

    HttpResponse<String> response =
        post(
            p.account(),
            transferBody(
                p.cash().getId(),
                p.usd().getId(),
                "100.00",
                DEC_29,
                Map.of("conversionRate", "0.15")));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("toAmount")).isEqualTo("15.00");
    assertThat(body.get("conversionRate")).isEqualTo("0.15");
    assertThat(body.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(rateRowCount("USD", "CNY", DEC_29))
        .as("exchange_rates 没有新行（手动汇率不进汇率数据）")
        .isEqualTo(1);
  }

  // ---------------------------------------------------------------- TRF-I05：两个都给，以转入金额为准

  @Test
  @DisplayName("跨币种转账同时给汇率 0.15 和转入金额 13.89：以转入金额为准、汇率反算成 0.1389（TRF-I05）")
  void crossCurrencyTransferWithBothFieldsPrefersToAmount() throws Exception {
    // TRF-I05（需求 31；设计 1.4.5 节）：以转入金额为准，请求里的汇率被反算覆盖（13.89 ÷ 100 = 0.1389）
    TestClock.set(T0);
    P p = pWithUsd("trfe");

    HttpResponse<String> response =
        post(
            p.account(),
            transferBody(
                p.cash().getId(),
                p.usd().getId(),
                "100.00",
                DEC_29,
                Map.of("conversionRate", "0.15", "toAmount", "13.89")));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("conversionRate")).as("反算覆盖请求里的 0.15").isEqualTo("0.1389");
    assertThat(body.get("toAmount")).isEqualTo("13.89");
    assertThat(body.get("exchangeRateSource")).isEqualTo("MANUAL");
  }

  // ---------------------------------------------------------------- TRF-I06：取不到汇率不能保存

  @Test
  @DisplayName("跨币种转账取不到自动汇率、用户也没给：422 TXN_EXCHANGE_RATE_REQUIRED，没有保存出交易（TRF-I06）")
  void transferWithoutRateOrToAmountWhenRateUnavailableIsRejected() throws Exception {
    // TRF-I06（需求 37；设计 2.4 节）：SGD 表外取不到（网关没有它的行）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("trff" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "SGD");
    Account a = cash(account, "现金A", "1000");
    Account f = cashIn(account, "现金F", "200", "SGD");

    ErrorResponse error =
        http.assertError(
            post(account, transferBody(a.getId(), f.getId(), "100.00", DEC_29, Map.of())),
            422,
            "TXN_EXCHANGE_RATE_REQUIRED");

    assertThat(error.message()).isNotBlank();
    assertThat(transactionRows(account.ledgerId())).as("没有保存出交易").isZero();
  }

  // ----------------------------------------------------------------
  // TRF-I07、BAL-I03：损益行按分类筛得出、计入收支合计

  @Test
  @DisplayName("按分类筛出损益行（挂 C 名下）；收支合计含 0.01 的损益、转账本体不计；C 的余额不含它（TRF-I07、BAL-I03）")
  void gainRowIsFilterableByCategoryAndCountsInTotals() throws Exception {
    // TRF-I07（需求 34；补充说明第 10、11 条；设计 1.4.4、1.4.5 节）、BAL-I03（需求 44；设计 1.4.4 节）：
    // 损益行是收支流水、计入收支合计（恒等式的补口）；转账本体不计；余额排除损益
    TestClock.set(T0);
    P p = pWithUsd("trfg");
    UUID gainCategory = presetCategoryId(p.account().ledgerId(), "汇兑收益");
    HttpResponse<String> transfer =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(transfer.statusCode()).as("响应正文：%s", transfer.body()).isEqualTo(201);
    // 一笔普通支出让支出合计非零（200.00，走 A 账户）
    post(
        p.account(),
        expenseBody(p.cash().getId(), p.expenseCategory(), "200.00", DEC_29, Map.of()));

    HttpResponse<String> byCategory =
        http.get(
            "/api/v1/ledgers/"
                + p.account().ledgerId()
                + "/transactions?categoryId="
                + gainCategory,
            p.account().token());
    Map<String, Object> filtered = readMap(byCategory);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> filteredItems = (List<Map<String, Object>>) filtered.get("items");
    assertThat(filteredItems).as("按分类筛出的是损益行").hasSize(1);
    assertThat(filteredItems.getFirst().get("accountId"))
        .as("挂在 C 名下")
        .isEqualTo(p.usd().getId().toString());
    assertThat(filteredItems.getFirst().get("relatedTransactionId"))
        .as("指向这笔转账")
        .isEqualTo(readMap(transfer).get("id"));

    Map<String, Object> list =
        readMap(http.get(txPath(p.account().ledgerId()), p.account().token()));
    // 合计是接口里按本位币 2 位小数输出的字符串（BAL-I03）：按字符串比，形状也钉住
    assertThat(list.get("incomeTotal")).as("收入合计含损益行的 0.01，转账本体不计").isEqualTo("0.01");
    assertThat(list.get("expenseTotal")).as("支出合计按各行 base_amount 之和").isEqualTo("200.00");
    assertThat(balanceOf(p.account(), p.usd().getId()))
        .as("C 的余额只按转账两腿、不含 0.01")
        .isEqualByComparingTo("513.89");
  }

  // ---------------------------------------------------------------- TRF-I08：损益行不能单独改删

  @Test
  @DisplayName("PUT、DELETE 汇兑损益行都是 422 TXN_FX_NOT_EDITABLE，两行都没变（TRF-I08）")
  void fxRowCannotBeEditedOrDeletedDirectly() throws Exception {
    // TRF-I08（需求 34；设计 2.4 节）：对有权限的用户也拦
    TestClock.set(T0);
    P p = pWithUsd("trfh");
    HttpResponse<String> transfer =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(transfer.statusCode()).isEqualTo(201);
    String fxRowId = fxRowIdOf(p.account().ledgerId(), (String) readMap(transfer).get("id"));
    UUID gainCategory = presetCategoryId(p.account().ledgerId(), "汇兑收益");

    HttpResponse<String> edited =
        http.putRaw(
            txPath(p.account().ledgerId(), fxRowId),
            p.account().token(),
            incomeBody(p.usd().getId(), gainCategory, "0.02", DEC_29, Map.of()),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    assertThat(edited.statusCode()).as("响应正文：%s", edited.body()).isEqualTo(422);
    assertThat(objectMapper.readValue(edited.body(), ErrorResponse.class).code())
        .isEqualTo("TXN_FX_NOT_EDITABLE");

    HttpResponse<String> deleted =
        http.delete(txPath(p.account().ledgerId(), fxRowId), p.account().token(), Map.of());
    assertThat(deleted.statusCode()).as("响应正文：%s", deleted.body()).isEqualTo(422);
    assertThat(objectMapper.readValue(deleted.body(), ErrorResponse.class).code())
        .isEqualTo("TXN_FX_NOT_EDITABLE");

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id = ?::uuid AND deleted_at IS NULL",
                Integer.class,
                fxRowId))
        .as("损益行没有被改动")
        .isEqualTo(1);
    assertThat(transactionRows(p.account().ledgerId())).isEqualTo(2);
  }

  // ---------------------------------------------------------------- TRF-I09：编辑重算与联动的四行

  @Test
  @DisplayName("编辑跨币种转账：同向改金额、没有的补建、方向变了删旧建新、差额 0 的删除（TRF-I09）")
  void editingTransferRecalculatesLegsAndLinksTheFxRow() throws Exception {
    // TRF-I09（需求 33、35；设计 1.4.5 节）：四笔转账依次编辑——两腿本位币金额和损益整行重算
    TestClock.set(T0);
    P p = pWithJpyAndUsd("trfi");
    UUID gainCategory = presetCategoryId(p.account().ledgerId(), "汇兑收益");
    UUID lossCategory = presetCategoryId(p.account().ledgerId(), "汇兑损失");

    // ① A→C auto（收益 0.01），改成转入 14.00：损益行金额改成 0.80（还是收益）
    HttpResponse<String> first =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(first.statusCode()).isEqualTo(201);
    String firstFxRow = fxRowIdOf(p.account().ledgerId(), (String) readMap(first).get("id"));
    Map<String, Object> firstEdited =
        readMap(
            putTransfer(
                p,
                p.cash().getId(),
                p.usd().getId(),
                (String) readMap(first).get("id"),
                "100.00",
                Map.of("toAmount", "14.00")));
    assertThat(firstEdited.get("conversionRate")).as("反算 14.00 ÷ 100").isEqualTo("0.14");
    assertThat(firstEdited.get("toBaseAmount")).as("14.00 × 7.20 = 100.80").isEqualTo("100.80");
    Map<String, Object> firstRow = fxRowDetail(p.account(), firstFxRow);
    assertThat(new BigDecimal(firstRow.get("amount").toString()))
        .as("100.80 − 100.00")
        .isEqualByComparingTo("0.80");
    assertThat(firstRow.get("type")).as("还是收益").isEqualTo("INCOME");
    assertThat(firstRow.get("categoryId")).isEqualTo(gainCategory.toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE related_transaction_id = ?::uuid"
                    + " AND deleted_at IS NULL",
                Integer.class,
                (String) readMap(first).get("id")))
        .as("还是同一行（同向用 change，不删旧建新）")
        .isEqualTo(1);

    // ② D→A 1000 JPY auto（两腿 48.00/48.00、没有损益行），改成转入 50.00：补上损益行收入 2.00
    HttpResponse<String> second =
        post(
            p.account(), transferBody(p.jpy().getId(), p.cash().getId(), "1000", DEC_29, Map.of()));
    assertThat(second.statusCode()).as("响应正文：%s", second.body()).isEqualTo(201);
    String secondId = (String) readMap(second).get("id");
    assertThat(fxRowIdOptional(p.account().ledgerId(), secondId)).as("两腿相等时没有损益行").isNull();
    Map<String, Object> secondEdited =
        readMap(
            putTransfer(
                p,
                p.jpy().getId(),
                p.cash().getId(),
                secondId,
                "1000",
                Map.of("toAmount", "50.00")));
    assertThat(secondEdited.get("conversionRate")).as("反算 50.00 ÷ 1000").isEqualTo("0.05");
    assertThat(secondEdited.get("exchangeRateSource")).isEqualTo("MANUAL");
    Map<String, Object> secondRow = fxRowOf(p.account().ledgerId(), secondId);
    assertThat(secondRow.get("type")).isEqualTo("INCOME");
    assertThat(new BigDecimal(secondRow.get("amount").toString()))
        .as("50.00 − 48.00")
        .isEqualByComparingTo("2.00");
    assertThat(secondRow.get("categoryId")).isEqualTo(gainCategory.toString());

    // ③ A→C 带转入 13.00（两腿 100.00/93.60、损失 6.40），改成转入 14.00：方向变了删旧建新（收入 0.80）
    HttpResponse<String> third =
        post(
            p.account(),
            transferBody(
                p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of("toAmount", "13.00")));
    assertThat(third.statusCode()).as("响应正文：%s", third.body()).isEqualTo(201);
    String thirdId = (String) readMap(third).get("id");
    Map<String, Object> thirdRowBefore = fxRowOf(p.account().ledgerId(), thirdId);
    assertThat(thirdRowBefore.get("type")).isEqualTo("EXPENSE");
    assertThat(new BigDecimal(thirdRowBefore.get("amount").toString()))
        .as("100.00 − 93.60")
        .isEqualByComparingTo("6.40");
    assertThat(thirdRowBefore.get("categoryId")).isEqualTo(lossCategory.toString());
    String thirdRowBeforeId = (String) thirdRowBefore.get("id");
    readMap(
        putTransfer(
            p, p.cash().getId(), p.usd().getId(), thirdId, "100.00", Map.of("toAmount", "14.00")));
    Map<String, Object> thirdRowAfter = fxRowOf(p.account().ledgerId(), thirdId);
    assertThat(thirdRowAfter.get("type")).as("换成收益").isEqualTo("INCOME");
    assertThat(new BigDecimal(thirdRowAfter.get("amount").toString())).isEqualByComparingTo("0.80");
    assertThat(thirdRowAfter.get("categoryId")).isEqualTo(gainCategory.toString());
    assertThat(thirdRowAfter.get("id")).as("是新的一行（类型不能改，删旧建新）").isNotEqualTo(thirdRowBeforeId);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id = ?::uuid AND deleted_at IS NOT NULL",
                Integer.class,
                thirdRowBeforeId))
        .as("旧行逻辑删除")
        .isEqualTo(1);

    // ④ D→A 带转入 50.00（两腿 48.00/50.00、收益 2.00），改成转入 48.00：差额变 0、损益行删除
    HttpResponse<String> fourth =
        post(
            p.account(),
            transferBody(
                p.jpy().getId(), p.cash().getId(), "1000", DEC_29, Map.of("toAmount", "50.00")));
    assertThat(fourth.statusCode()).isEqualTo(201);
    String fourthId = (String) readMap(fourth).get("id");
    assertThat(new BigDecimal(fxRowOf(p.account().ledgerId(), fourthId).get("amount").toString()))
        .isEqualByComparingTo("2.00");
    readMap(
        putTransfer(
            p, p.jpy().getId(), p.cash().getId(), fourthId, "1000", Map.of("toAmount", "48.00")));
    assertThat(fxRowIdOptional(p.account().ledgerId(), fourthId))
        .as("差额变 0、损益行删除（流水列表里不再出现）")
        .isNull();
  }

  // ---------------------------------------------------------------- TRF-I10：删除转账带走损益行

  @Test
  @DisplayName("删除转账：转账行和损益行的 deleted_at 都置、列表里都不再出现、余额回退（TRF-I10）")
  void deletingTransferDeletesTheLinkedFxRow() throws Exception {
    // TRF-I10（需求 34；GR-20；设计 1.4.5 节）：同一事务联动删除
    TestClock.set(T0);
    P p = pWithUsd("trfj");
    HttpResponse<String> transfer =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(transfer.statusCode()).isEqualTo(201);
    String transferId = (String) readMap(transfer).get("id");
    String fxRowId = fxRowIdOf(p.account().ledgerId(), transferId);

    HttpResponse<String> deleted =
        http.delete(txPath(p.account().ledgerId(), transferId), p.account().token(), Map.of());

    assertThat(deleted.statusCode()).isEqualTo(204);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id IN (?::uuid, ?::uuid)"
                    + " AND deleted_at IS NOT NULL",
                Integer.class,
                transferId,
                fxRowId))
        .as("转账行和损益行的 deleted_at 都置了")
        .isEqualTo(2);
    Map<String, Object> list =
        readMap(http.get(txPath(p.account().ledgerId()), p.account().token()));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) list.get("items");
    assertThat(items).as("列表里两行都不再出现").isEmpty();
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .as("转账腿随删除回退")
        .isEqualByComparingTo("1000.00");
    assertThat(balanceOf(p.account(), p.usd().getId())).isEqualByComparingTo("500.00");
  }

  // ---------------------------------------------------------------- TRF-I11：同一种外币的两个账户

  @Test
  @DisplayName("美元账户之间的转账：conversionRate 1、两腿 720.00/720.00、没有损益行（TRF-I11）")
  void transferBetweenSameForeignCurrencyAccountsHasNoGainRow() throws Exception {
    // TRF-I11（需求 36；设计 1.4.5 节）：两个账户是同一种外币的转账不产生汇兑损益；
    // 同币种的腿按外币→本位币的自动汇率折算（100 × 7.20 = 720.00）
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("trfk" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");
    Account c = cashIn(account, "现金C", "500", "USD");
    Account g = cashIn(account, "现金G", "0", "USD");
    upsertRate("USD", "CNY", DEC_29, "7.20");

    HttpResponse<String> response =
        post(account, transferBody(c.getId(), g.getId(), "100.00", DEC_29, Map.of()));

    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    Map<String, Object> body = readMap(response);
    assertThat(body.get("conversionRate")).isEqualTo("1");
    assertThat(body.get("toAmount")).isEqualTo("100.00");
    assertThat(body.get("toCurrency")).isEqualTo("USD");
    assertThat(body.get("baseAmount")).as("100 × 7.20").isEqualTo("720.00");
    assertThat(body.get("toBaseAmount")).isEqualTo("720.00");
    assertThat(body.get("exchangeRate")).as("转出腿的汇率是美元→人民币").isEqualTo("7.2");
    assertThat(transactionRows(account.ledgerId())).as("差额 0 → 没有损益行").isEqualTo(1);
  }

  // ---------------------------------------------------------------- TRF-I12：分类被合并或改名之后照样落得下

  @Test
  @DisplayName("汇兑收益被合并删除之后补建一个、汇兑损失改名成“汇率差”按链接找到：两笔损益都落得下（TRF-I12）")
  void gainCategoryMergedOrRenamedStillFoundByTemplateLink() throws Exception {
    // TRF-I12（需求 33；补充说明第 21 条；决策 18；设计 1.4.2、1.4.5 节）：
    // “汇兑收益已合并进别的分类并被删除”造法照 FX-I16 的 P3（经接口合并、再用仓储物理删）；“汇兑损失已改名”经接口改名
    TestClock.set(T0);
    P p = pWithUsd("trfl");
    UUID gainCategory = presetCategoryId(p.account().ledgerId(), "汇兑收益");
    UUID lossCategory = presetCategoryId(p.account().ledgerId(), "汇兑损失");
    // P 的“汇兑收益”经接口合并进“工资收入”（同为收入类——合并要求类型一致；来源变成已隐藏），再用仓储把那一行物理删掉
    UUID salary = presetCategoryId(p.account().ledgerId(), "工资收入");
    assertThat(
            http.postJson(
                    categoryPath(p.account().ledgerId(), gainCategory) + "/merge",
                    p.account().token(),
                    Map.of("targetId", salary))
                .statusCode())
        .isEqualTo(200);
    Category merged =
        categoryRepository.findByLedgerIdAndId(p.account().ledgerId(), gainCategory).orElseThrow();
    categoryRepository.delete(merged);
    // P 的“汇兑损失”经接口改名成“汇率差”（template_id 还在）
    assertThat(
            http.putJson(
                    categoryPath(p.account().ledgerId(), lossCategory),
                    p.account().token(),
                    Map.of("name", "汇率差"))
                .statusCode())
        .isEqualTo(200);

    // 第一笔：A→C 100.00（自动 0.138889、转入 13.89，两腿 100.00/100.01，差额 +0.01）→ 补建“汇兑收益”
    HttpResponse<String> first =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(first.statusCode()).as("响应正文：%s", first.body()).isEqualTo(201);
    Map<String, Object> firstRow =
        fxRowOf(p.account().ledgerId(), (String) readMap(first).get("id"));
    Category rebuilt =
        categoryRepository
            .findByLedgerIdAndId(
                p.account().ledgerId(), UUID.fromString((String) firstRow.get("categoryId")))
            .orElseThrow();
    assertThat(rebuilt.getName()).as("账本里新出现状态正常的“汇兑收益”一级分类").isEqualTo("汇兑收益");
    assertThat(rebuilt.getStatus()).as("补建出来的分类状态正常").isEqualTo(CategoryStatus.ACTIVE);
    assertThat(rebuilt.getTemplateId())
        .as("template_id 是预置行的标识")
        .hasValue(UUID.fromString(GAIN_TEMPLATE_ID));
    assertThat((BigDecimal) firstRow.get("amount")).isEqualByComparingTo("0.01");

    // 第二笔：C→A 13.89、转入 100.00（两腿 100.01/100.00，差额 −0.01）→ 按 template_id 找到改了名的“汇率差”
    HttpResponse<String> second =
        post(
            p.account(),
            transferBody(
                p.usd().getId(), p.cash().getId(), "13.89", DEC_29, Map.of("toAmount", "100.00")));
    assertThat(second.statusCode()).as("响应正文：%s", second.body()).isEqualTo(201);
    Map<String, Object> secondRow =
        fxRowOf(p.account().ledgerId(), (String) readMap(second).get("id"));
    Category renamed =
        categoryRepository
            .findByLedgerIdAndId(
                p.account().ledgerId(), UUID.fromString((String) secondRow.get("categoryId")))
            .orElseThrow();
    assertThat(renamed.getName()).as("按 template_id 找到改了名的“汇兑损失”").isEqualTo("汇率差");
    assertThat(secondRow.get("type")).isEqualTo("EXPENSE");
    assertThat((BigDecimal) secondRow.get("amount")).isEqualByComparingTo("0.01");
  }

  // ---------------------------------------------------------------- FX-I14：字段集

  @Test
  @DisplayName("收入支出带 toAmount、同币种转账带跨币种字段：都是 UNEXPECTED、明细恰好一条且先命中（FX-I14）")
  void fxFieldSetsOnIncomeExpenseAndSameCurrencyTransfer() throws Exception {
    // FX-I14（需求 29；设计 2.4 节的字段集）：应用服务的 UNEXPECTED 一次只报先命中的那一条；
    // 转账的正文 {toAmount, conversionRate, settledAmount, recordFee} 先命中 toAmount；逐字段各发一次各是 UNEXPECTED
    TestClock.set(T0);
    TestAccounts.TestAccount account = testAccounts.create("trfm" + suffix());
    Account a = cash(account, "现金A", "1000");
    Account a2 = cash(account, "现金A2", "0");
    UUID dining = presetCategoryId(account.ledgerId(), "餐饮");

    ErrorResponse expenseWithToAmount =
        http.assertError(
            post(
                account,
                expenseBody(a.getId(), dining, "100.00", DEC_29, Map.of("toAmount", "10.00"))),
            422,
            "VALIDATION_FAILED");
    assertThat(expenseWithToAmount.details())
        .as("收入支出的第一个请求先命中 toAmount")
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("toAmount", "UNEXPECTED"));

    ErrorResponse expenseWithConversionRate =
        http.assertError(
            post(
                account,
                expenseBody(a.getId(), dining, "100.00", DEC_29, Map.of("conversionRate", "1"))),
            422,
            "VALIDATION_FAILED");
    assertThat(expenseWithConversionRate.details())
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("conversionRate", "UNEXPECTED"));

    Map<String, Object> allFour = new LinkedHashMap<>();
    allFour.put("toAmount", "10.00");
    allFour.put("conversionRate", "1");
    allFour.put("settledAmount", "10.00");
    allFour.put("recordFee", true);
    ErrorResponse transferWithAll =
        http.assertError(
            post(account, transferBody(a.getId(), a2.getId(), "100.00", DEC_29, allFour)),
            422,
            "VALIDATION_FAILED");
    assertThat(transferWithAll.details())
        .as("转账的正文先命中 toAmount（补充说明更正 3 的次序）")
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("toAmount", "UNEXPECTED"));

    for (String field : List.of("conversionRate", "settledAmount")) {
      ErrorResponse one =
          http.assertError(
              post(
                  account,
                  transferBody(
                      a.getId(),
                      a2.getId(),
                      "100.00",
                      DEC_29,
                      Map.of(field, "conversionRate".equals(field) ? "1" : "10.00"))),
              422,
              "VALIDATION_FAILED");
      assertThat(one.details())
          .as("同币种转账带 %s：明细恰好一条", field)
          .hasSize(1)
          .extracting(ErrorDetail::field, ErrorDetail::code)
          .containsExactly(org.assertj.core.groups.Tuple.tuple(field, "UNEXPECTED"));
    }
    ErrorResponse transferWithFee =
        http.assertError(
            post(
                account,
                transferBody(a.getId(), a2.getId(), "100.00", DEC_29, Map.of("recordFee", true))),
            422,
            "VALIDATION_FAILED");
    assertThat(transferWithFee.details())
        .hasSize(1)
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("recordFee", "UNEXPECTED"));

    assertThat(transactionRows(account.ledgerId())).as("五个请求都没有保存出交易").isZero();
  }

  // ------------------------------------------- 编辑时的币种对（设计 1.4.6 节 v0.3 的“币种对变了按新建的规则重新解析”）

  @Test
  @DisplayName("编辑同币种对的 MANUAL 转账、两个都不带：沿用库里的汇率和转入金额、只重算两腿（修复轮 ①）")
  void editingTransferKeepingPairAndManualSourceKeepsRateAndToAmount() throws Exception {
    // 修复轮 ①（设计 1.4.6 节：“保持原来源、沿用原值”只在币种对没变时适用）：币种对没变、来源手动、
    // 只改转出金额 80 → 沿用 0.14 和 14.00（两腿 80.00/100.80、收益 20.80）
    TestClock.set(T0);
    P p = pWithUsd("trfn");
    HttpResponse<String> created =
        post(
            p.account(),
            transferBody(
                p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of("toAmount", "14.00")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    String transferId = (String) readMap(created).get("id");

    Map<String, Object> edited =
        readMap(putTransfer(p, p.cash().getId(), p.usd().getId(), transferId, "80.00", Map.of()));

    assertThat(edited.get("conversionRate")).as("沿用库里的汇率").isEqualTo("0.14");
    assertThat(edited.get("toAmount")).as("沿用库里的转入金额").isEqualTo("14.00");
    assertThat(edited.get("exchangeRateSource")).isEqualTo("MANUAL");
    assertThat(edited.get("toBaseAmount")).as("14.00 × 7.20 = 100.80").isEqualTo("100.80");
    Map<String, Object> fxRow = fxRowOf(p.account().ledgerId(), transferId);
    assertThat(fxRow.get("type")).isEqualTo("INCOME");
    assertThat((BigDecimal) fxRow.get("amount"))
        .as("100.80 − 80.00 = 20.80")
        .isEqualByComparingTo("20.80");
    Map<String, Object> row = transferRowInDb(p.account().ledgerId(), transferId);
    assertThat(plainRate((String) row.get("conversion_rate"))).as("库里的汇率和响应一致").isEqualTo("0.14");
    assertThat(new BigDecimal((String) row.get("to_amount"))).isEqualByComparingTo("14.00");
    assertThat(row.get("exchange_rate_source")).isEqualTo("MANUAL");
  }

  @Test
  @DisplayName("编辑同币种对的 AUTO 转账、两个都不带、改日期到 12-24：交叉汇率按新日期重取、转入金额回默认（修复轮 ②）")
  void editingTransferKeepingPairAndAutoSourceRefetchesForNewDate() throws Exception {
    // 修复轮 ②（需求 28 的转账版）：币种对没变、来源自动、改日期 12-29 → 12-24（那天写了 7.00）→
    // 交叉汇率 1 ÷ 7.00 = 0.142857、转入金额回默认 14.29（100 × 0.142857）、来源仍 AUTO
    TestClock.set(T0);
    P p = pWithUsd("trfo");
    upsertRate("USD", "CNY", LocalDate.of(2026, 12, 24), "7.00");
    HttpResponse<String> created =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    String transferId = (String) readMap(created).get("id");

    Map<String, Object> edited =
        readMap(
            putTransfer(
                p,
                p.cash().getId(),
                p.usd().getId(),
                transferId,
                "100.00",
                Map.of("transactionDate", "2026-12-24")));

    assertThat(edited.get("transactionDate")).isEqualTo("2026-12-24");
    assertThat(edited.get("conversionRate")).as("12-24 的交叉汇率 1 ÷ 7.00").isEqualTo("0.142857");
    assertThat(edited.get("toAmount")).as("转入金额回默认值").isEqualTo("14.29");
    assertThat(edited.get("exchangeRateSource")).as("来源仍是自动").isEqualTo("AUTO");
    assertThat(edited.get("toBaseAmount")).as("14.29 × 7.00 = 100.03").isEqualTo("100.03");
    Map<String, Object> fxRow = fxRowOf(p.account().ledgerId(), transferId);
    assertThat((BigDecimal) fxRow.get("amount"))
        .as("两腿 100.00/100.03、收益 0.03")
        .isEqualByComparingTo("0.03");
    Map<String, Object> row = transferRowInDb(p.account().ledgerId(), transferId);
    assertThat(plainRate((String) row.get("conversion_rate"))).isEqualTo("0.142857");
    assertThat(new BigDecimal((String) row.get("to_amount"))).isEqualByComparingTo("14.29");
    assertThat(row.get("exchange_rate_source")).isEqualTo("AUTO");
  }

  @Test
  @DisplayName("编辑转账换了转入账户、币种对变了、两个都不带：按新币种对重取交叉汇率、转入金额回默认、来源 AUTO（修复轮 ③）")
  void editingTransferWithChangedPairRefetchesCrossRate() throws Exception {
    // 修复轮 ③（设计 1.4.6 节：币种对变了不沿用旧值，按新建的规则重新解析）：A→C（人民币→美元）的手动行
    // 把转入账户换成 D（日元现金）→ 交叉汇率 CNY→JPY = 1 ÷ 0.048 = 20.833333、转入金额 2083（日元 0 位）、来源 AUTO；
    // 两腿 100.00/99.98（2083 × 0.048 = 99.984 → 99.98）、差额 −0.02 → 损益行从收益换成损失（方向变了删旧建新）
    TestClock.set(T0);
    P p = pWithJpyAndUsd("trfp");
    HttpResponse<String> created =
        post(
            p.account(),
            transferBody(
                p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of("toAmount", "13.89")));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    String transferId = (String) readMap(created).get("id");
    String oldFxRowId = fxRowIdOf(p.account().ledgerId(), transferId);

    Map<String, Object> edited =
        readMap(putTransfer(p, p.cash().getId(), p.jpy().getId(), transferId, "100.00", Map.of()));

    assertThat(edited.get("toCurrency")).isEqualTo("JPY");
    assertThat(edited.get("conversionRate"))
        .as("CNY→JPY = 1 ÷ 0.048，6 位 HALF_UP")
        .isEqualTo("20.833333");
    assertThat(edited.get("toAmount")).as("100 × 20.833333 = 2083.3333 → 日元 0 位").isEqualTo("2083");
    assertThat(edited.get("exchangeRateSource")).as("币种对变了、请求没带 → 自动").isEqualTo("AUTO");
    assertThat(edited.get("toBaseAmount")).as("2083 × 0.048 = 99.984 → 99.98").isEqualTo("99.98");
    // 损益行：方向变了删旧建新——旧的（收益 0.01）逻辑删，新的（损失 0.02）挂在 D 名下
    Map<String, Object> newFxRow = fxRowOf(p.account().ledgerId(), transferId);
    assertThat((String) newFxRow.get("id")).as("方向变了是新的一行").isNotEqualTo(oldFxRowId);
    assertThat(newFxRow.get("type")).isEqualTo("EXPENSE");
    assertThat((BigDecimal) newFxRow.get("amount"))
        .as("100.00 − 99.98")
        .isEqualByComparingTo("0.02");
    assertThat(newFxRow.get("accountId")).isEqualTo(p.jpy().getId().toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id = ?::uuid AND deleted_at IS NOT NULL",
                Integer.class,
                oldFxRowId))
        .as("旧的收益行逻辑删除")
        .isEqualTo(1);
    Map<String, Object> row = transferRowInDb(p.account().ledgerId(), transferId);
    assertThat(plainRate((String) row.get("conversion_rate"))).isEqualTo("20.833333");
    assertThat(new BigDecimal((String) row.get("to_amount"))).isEqualByComparingTo("2083");
    assertThat(row.get("exchange_rate_source")).isEqualTo("AUTO");
  }

  @Test
  @DisplayName("同向编辑换了转入账户、又只改日期：损益行还是那一行、账户和日期跟着转账走（修复轮）")
  void editingTransferSameDirectionMovesFxRowWithTheTransfer() throws Exception {
    // 修复轮（设计 1.4.5 节的不变量：损益行挂在转账当前的转入账户名下、日期随引发它的转账）：
    // A→C auto（收益 0.01 挂 C）→ 换转入账户 G、转入金额 14.00（同向、收益 0.80）：还是原来那一行、account_id 变 G；
    // 再只改日期 12-29 → 12-26（那天写了 7.20，两腿不变）：金额不变也把日期跟着改
    TestClock.set(T0);
    P p = pWithUsd("trfq");
    Account g = cashIn(p.account(), "现金G", "0", "USD");
    HttpResponse<String> created =
        post(
            p.account(),
            transferBody(p.cash().getId(), p.usd().getId(), "100.00", DEC_29, Map.of()));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    String transferId = (String) readMap(created).get("id");
    String fxRowId = fxRowIdOf(p.account().ledgerId(), transferId);

    readMap(
        putTransfer(
            p, p.cash().getId(), g.getId(), transferId, "100.00", Map.of("toAmount", "14.00")));

    Map<String, Object> afterAccountMove = fxRowOf(p.account().ledgerId(), transferId);
    assertThat((String) afterAccountMove.get("id")).as("同向编辑不删旧建新").isEqualTo(fxRowId);
    assertThat(afterAccountMove.get("type")).isEqualTo("INCOME");
    assertThat((BigDecimal) afterAccountMove.get("amount"))
        .as("两腿 100.00/100.80、收益 0.80")
        .isEqualByComparingTo("0.80");
    assertThat(afterAccountMove.get("accountId")).as("挂在新的转入账户名下").isEqualTo(g.getId().toString());

    upsertRate("USD", "CNY", LocalDate.of(2026, 12, 26), "7.20");
    Map<String, Object> afterDateMove =
        readMap(
            putTransfer(
                p,
                p.cash().getId(),
                g.getId(),
                transferId,
                "100.00",
                Map.of("transactionDate", "2026-12-26")));

    assertThat(afterDateMove.get("transactionDate")).isEqualTo("2026-12-26");
    assertThat(afterDateMove.get("conversionRate")).as("币种对没变、手动沿用").isEqualTo("0.14");
    assertThat(afterDateMove.get("toAmount")).isEqualTo("14.00");
    Map<String, Object> fxRowNow =
        jdbcTemplate.queryForMap(
            "SELECT transaction_date::text, account_id::text, deleted_at"
                + " FROM transactions WHERE id = ?::uuid",
            fxRowId);
    assertThat(fxRowNow.get("transaction_date")).as("损益行的日期跟着转账走").isEqualTo("2026-12-26");
    assertThat(fxRowNow.get("account_id")).as("还是挂在 G 名下").isEqualTo(g.getId().toString());
    assertThat(fxRowNow.get("deleted_at")).as("还是原来那一行、没删除").isNull();
  }

  @Test
  @DisplayName("编辑转账把转出账户换成另一种币种的账户、不带 currency：行的币种跟着新的转出账户，小数位按它核（TRF-I13）")
  void editingTransferWithNewFromAccountTakesItsCurrency() throws Exception {
    // TRF-I13（需求 11、38；设计 1.4.5、1.4.6 节；BR-06 行金额的币种等于资金账户的币种）：转账的请求永远不带 currency
    // （带了是 UNEXPECTED），编辑把 A→A2（人民币）换成 D→A2（日元→人民币）后，这一行的币种是 D 的日元，不是原来的人民币；
    // 小数位也按日元核（收尾的复审查出：编辑缺省沿用原币种的修复把转账分支也带成了原币种）
    TestClock.set(T0);
    P p = pWithJpyAndUsd("trfr");
    Account a2 = cashIn(p.account(), "现金A2", "0", "CNY");
    HttpResponse<String> created =
        post(p.account(), transferBody(p.cash().getId(), a2.getId(), "100.00", DEC_29, Map.of()));
    assertThat(created.statusCode()).as("响应正文：%s", created.body()).isEqualTo(201);
    String transferId = (String) readMap(created).get("id");

    Map<String, Object> edited =
        readMap(putTransfer(p, p.jpy().getId(), a2.getId(), transferId, "2083", Map.of()));

    assertThat(edited.get("currency")).as("转账的币种就是转出账户的币种").isEqualTo("JPY");
    assertThat(edited.get("amount")).as("日元 0 位").isEqualTo("2083");
    assertThat(edited.get("accountId")).isEqualTo(p.jpy().getId().toString());
    assertThat(edited.get("exchangeRate")).as("JPY→CNY").isEqualTo("0.048");
    assertThat(edited.get("exchangeRateSource")).isEqualTo("AUTO");
    assertThat(edited.get("toCurrency")).isEqualTo("CNY");
    assertThat(edited.get("toAmount")).as("2083 × 0.048 = 99.984 → 99.98").isEqualTo("99.98");
    assertThat(edited.get("baseAmount")).isEqualTo("99.98");
    assertThat(edited.get("toBaseAmount")).isEqualTo("99.98");
    assertThat(fxRowIdOptional(p.account().ledgerId(), transferId)).as("两腿相同、差额 0，没有损益行").isNull();
    Map<String, Object> row = transferCurrencyAndAmountInDb(p.account().ledgerId(), transferId);
    assertThat(row.get("currency_code")).isEqualTo("JPY");
    assertThat(row.get("amount")).as("列是 numeric(19,4)").isEqualTo("2083.0000");
    assertThat(balanceOf(p.account(), p.cash().getId()))
        .as("A 的 100 回来了")
        .isEqualByComparingTo("1000.00");
    assertThat(balanceOf(p.account(), a2.getId())).isEqualByComparingTo("99.98");
    assertThat(balanceOf(p.account(), p.jpy().getId())).isEqualByComparingTo("7917");

    // 小数位按新的转出账户的币种核：日元 0 位，带小数的金额被拒、行不变
    HttpResponse<String> rejected =
        putTransfer(p, p.jpy().getId(), a2.getId(), transferId, "2083.5", Map.of());
    http.assertError(rejected, 422, "TXN_AMOUNT_SCALE_EXCEEDED");
    assertThat(transferCurrencyAndAmountInDb(p.account().ledgerId(), transferId).get("amount"))
        .as("被拒的编辑没有落库")
        .isEqualTo("2083.0000");
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 一套“启用了美元的账本”：账本 P（人民币本位币，启用 {CNY, USD}）、现金账户 A（人民币、期初 1000）、C（美元、期初 500）、支出分类。 */
  private record P(
      TestAccounts.TestAccount account,
      Account cash,
      Account usd,
      Account jpy,
      UUID expenseCategory) {}

  private P pWithUsd(String usernamePrefix) {
    return pWith(usernamePrefix, Map.of("USD", "7.20"));
  }

  /** TRF-I09 的一套：再启用日元、建日元账户 D（期初 10000），汇率 0.048。 */
  private P pWithJpyAndUsd(String usernamePrefix) {
    return pWith(usernamePrefix, Map.of("USD", "7.20", "JPY", "0.048"));
  }

  private P pWith(String usernamePrefix, Map<String, String> rates) {
    TestAccounts.TestAccount account = testAccounts.create(usernamePrefix + suffix());
    testLedgers.enableCurrencies(
        account.ledgerId(),
        java.util.stream.Stream.concat(java.util.stream.Stream.of("CNY"), rates.keySet().stream())
            .toArray(String[]::new));
    Account cash = cash(account, "现金A", "1000");
    Account usd = rates.containsKey("USD") ? cashIn(account, "现金C", "500", "USD") : null;
    Account jpy = rates.containsKey("JPY") ? cashIn(account, "现金D", "10000", "JPY") : null;
    UUID expense = presetCategoryId(account.ledgerId(), "餐饮");
    rates.forEach((code, rate) -> upsertRate(code, "CNY", DEC_29, rate));
    return new P(account, cash, usd, jpy, expense);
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

  /** 写一行自动汇率（账本设置保存后的补拉是后面的任务，这个任务里汇率行直接 upsert）。 */
  private void upsertRate(String source, String target, LocalDate date, String rate) {
    exchangeRates.upsert(
        ExchangeRate.of(
            idGenerator.next(), source, target, date, new BigDecimal(rate), Instant.now(clock)));
  }

  /** exchange_rates 里一个币种对在指定日期的行数（TRF-I04 用；别的用例的行日期不同，不掺进来）。 */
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

  /** 账本里第一个指定名称的预置分类（餐饮、汇兑收益、汇兑损失都在预置里）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 这笔转账名下还没删除的损益行的标识；没有（差额 0 或已删）是 null。 */
  private String fxRowIdOptional(UUID ledgerId, String transferId) {
    return jdbcTemplate
        .query(
            "SELECT id FROM transactions WHERE ledger_id = ?::uuid"
                + " AND related_transaction_id = ?::uuid AND deleted_at IS NULL",
            (rs, rowNum) -> rs.getString("id"),
            ledgerId.toString(),
            transferId)
        .stream()
        .findFirst()
        .orElse(null);
  }

  /** 同 {@link #fxRowIdOptional}，取不到就失败（期望有损益行的用例用）。 */
  private String fxRowIdOf(UUID ledgerId, String transferId) {
    String id = fxRowIdOptional(ledgerId, transferId);
    assertThat(id).as("转账 %s 名下应当有一行还没删除的损益", transferId).isNotNull();
    return id;
  }

  /** 损益行的详情正文（GET /transactions/{损益行}，断言它的属性用）。 */
  private Map<String, Object> fxRowDetail(TestAccounts.TestAccount owner, String fxRowId)
      throws Exception {
    HttpResponse<String> response = http.get(txPath(owner.ledgerId(), fxRowId), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return readMap(response);
  }

  /** 库里转账行的三条（汇率削尾零、金额数值比较——修复轮的用例核“库里和响应一致”用）。 */
  private Map<String, Object> transferRowInDb(UUID ledgerId, String transferId) {
    return jdbcTemplate.queryForMap(
        "SELECT conversion_rate::text, to_amount::text, exchange_rate_source::text"
            + " FROM transactions WHERE id = ?::uuid AND ledger_id = ?::uuid",
        transferId,
        ledgerId.toString());
  }

  /** 转账行落库的币种代码和金额（TRF-I13 核“行金额的币种等于转出账户的币种”）。 */
  private Map<String, Object> transferCurrencyAndAmountInDb(UUID ledgerId, String transferId) {
    return jdbcTemplate.queryForMap(
        "SELECT currency_code::text, amount::text FROM transactions WHERE id = ?::uuid AND ledger_id = ?::uuid",
        transferId,
        ledgerId.toString());
  }

  /** 按转账找损益行并读它的字段：断言“生成的损益行长什么样”的用例用（直接对着库查，含空列）。 */
  private Map<String, Object> fxRowOf(UUID ledgerId, String transferId) throws Exception {
    String fxRowId = fxRowIdOf(ledgerId, transferId);
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT type::text, amount::text, currency_code, category_id::text, account_id::text,"
                + " related_transaction_id::text, exchange_rate::text, source::text,"
                + " created_by::text, principal_amount::text"
                + " FROM transactions WHERE id = ?::uuid",
            fxRowId);
    // Map.of 不收空值，用 LinkedHashMap 一项一项放
    LinkedHashMap<String, Object> result = new LinkedHashMap<>();
    result.put("id", fxRowId);
    result.put("type", row.get("type"));
    result.put("amount", new BigDecimal((String) row.get("amount")));
    result.put("currency", row.get("currency_code"));
    result.put("categoryId", row.get("category_id"));
    result.put("accountId", row.get("account_id"));
    result.put("relatedTransactionId", row.get("related_transaction_id"));
    result.put("exchangeRate", plainRate((String) row.get("exchange_rate")));
    result.put("source", row.get("source"));
    result.put("createdBy", row.get("created_by"));
    result.put("principalAmount", row.get("principal_amount"));
    return result;
  }

  /** 汇率列削掉补的尾零（numeric(24,10) 读出来一律 10 位小数；照响应的口径断言）。 */
  private static String plainRate(String rate) {
    BigDecimal stripped = new BigDecimal(rate).stripTrailingZeros();
    return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString();
  }

  /** 支出的请求体：额外字段由用例给。 */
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

  /** 收入的请求体：额外字段由用例给（TRF-I08 的合法正文要和损益行的类型一致）。 */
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

  /** 转账的请求体：额外字段由用例给（toAmount、conversionRate、settledAmount、recordFee）。 */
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

  /** 编辑一笔转账（PUT，同正文整体替换）：两个账户由用例给（编辑可以换账户）。 */
  private HttpResponse<String> putTransfer(
      P p,
      UUID fromAccountId,
      UUID toAccountId,
      String transactionId,
      String amount,
      Map<String, Object> extra)
      throws Exception {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "TRANSFER");
    body.put("amount", amount);
    body.put("fromAccountId", fromAccountId.toString());
    body.put("toAccountId", toAccountId.toString());
    body.put("transactionDate", DEC_29.toString());
    body.putAll(extra);
    return http.putRaw(
        txPath(p.account().ledgerId(), transactionId),
        p.account().token(),
        json(body),
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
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

  private String categoryPath(UUID ledgerId, UUID categoryId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories/" + categoryId;
  }
}
