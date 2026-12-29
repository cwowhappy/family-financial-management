package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 流水的查找接口（FS-TXN-05，test-cases/流水查找.md 第 2 节，SRCH-I04 到 I28）： {@code GET /transactions}
 * 的筛选条件、两个合计和接口边缘的校验。 401、必须先改密码的 403、别人的账本 403 沿用 F-002 的 TXN-I01 到 TXN-I03； {@code page}、{@code
 * pageSize} 的约束沿用 TXN-I08。
 *
 * <p>接口的用例共用一组数据（每条用例自己造）：账户 现金、储蓄卡 是正常的现金账户，信用卡 是信用账户（上面没有交易）； 分类都是预置的，除了 早餐（自定义，挂在 餐饮 下，后来被隐藏）。t1
 * 到 t6 按顺序记，每笔把时钟往前拨一分钟， 同一天按记账时间倒序的次序才是用例表里的；已删除未清除的 t6 不在结果里、也不进合计。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionSearchIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

  private static final LocalDate YESTERDAY = LocalDate.of(2026, 12, 26);

  private static final LocalDate LAST_MONTH_15 = LocalDate.of(2026, 11, 15);

  /** 账户造数用的期初日期。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionRepository transactionRepository;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClockAndCleanUp() {
    TestClock.reset();
  }

  @Test
  @DisplayName("不带筛选：t5、t1、t3、t2、t4 五笔，total 5，收入合计 512.50、支出合计 312.50（SRCH-I04）")
  void listWithoutFilterReturnsSharedDataInOrder() throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> response =
        http.get(transactionsPath(data.owner().ledgerId()), data.owner().token());

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionListResponse body = http.read(response, TransactionListResponse.class);
    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3(), data.t2(), data.t4());
    assertThat(body.total()).isEqualTo(5);
    assertThat(totalsOf(response))
        .containsOnly(entry("incomeTotal", "512.50"), entry("expenseTotal", "312.50"));
  }

  @Test
  @DisplayName("按账户筛：单账户、两个账户、转出或转入都算（SRCH-I05）")
  void listFiltersByAccountsCountingBothSidesOfTransfers() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse byCash = list(data.owner(), "?accountId=" + data.cash().getId());
    TransactionListResponse byDebitCard =
        list(data.owner(), "?accountId=" + data.debitCard().getId());
    TransactionListResponse byBoth =
        list(
            data.owner(),
            "?accountId=" + data.cash().getId() + "&accountId=" + data.debitCard().getId());

    assertThat(byCash.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3());
    assertThat(byDebitCard.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t2(), data.t4());
    assertThat(byBoth.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3(), data.t2(), data.t4());
  }

  @Test
  @DisplayName("已归档的账户照样能筛（SRCH-I06）")
  void listFiltersByArchivedAccount() throws Exception {
    SharedData data = createSharedData();
    HttpResponse<String> archived =
        http.postNoBody(
            "/api/v1/ledgers/"
                + data.owner().ledgerId()
                + "/accounts/"
                + data.debitCard().getId()
                + "/archive",
            data.owner().token(),
            Map.of());
    assertThat(archived.statusCode()).isEqualTo(204);

    TransactionListResponse body = list(data.owner(), "?accountId=" + data.debitCard().getId());

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t2(), data.t4());
  }

  @Test
  @DisplayName("按分类筛含下级（含已隐藏的下级），转账不在结果里（SRCH-I07）")
  void listFiltersByCategoryIncludingHiddenDescendants() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse body = list(data.owner(), "?categoryId=" + data.dining());

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t4());
    assertThat(body.total()).isEqualTo(2);
  }

  @Test
  @DisplayName("分类的标识筛到隐藏的下级自己、多选分类之内是或者（SRCH-I08）")
  void listFiltersByHiddenCategoryAndByMultipleCategories() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse byBreakfast = list(data.owner(), "?categoryId=" + data.breakfast());
    TransactionListResponse byTwo =
        list(data.owner(), "?categoryId=" + data.dining() + "&categoryId=" + data.transport());

    assertThat(byBreakfast.items()).extracting(TransactionResponse::id).containsExactly(data.t4());
    assertThat(byTwo.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t4());
  }

  @Test
  @DisplayName("分类多选含收入分类：转账（没有分类）自然不在结果里（SRCH-I09）")
  void listWithCategoryFiltersExcludesTransfers() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse body =
        list(data.owner(), "?categoryId=" + data.dining() + "&categoryId=" + data.salary());

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t1(), data.t3(), data.t4());
  }

  @Test
  @DisplayName("分类的标识是别的账本的：200、空结果、两个合计 0.00，不报错（SRCH-I10）")
  void categoryOfAnotherLedgerYieldsEmptyResult() throws Exception {
    SharedData data = createSharedData();
    TestAccounts.TestAccount li = testAccounts.create("srchl" + suffix());
    UUID partTime = createCategory(li, "INCOME", "兼职", null);

    HttpResponse<String> response =
        http.get(
            transactionsPath(data.owner().ledgerId()) + "?categoryId=" + partTime,
            data.owner().token());

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionListResponse body = http.read(response, TransactionListResponse.class);
    assertThat(body.items()).isEmpty();
    assertThat(body.total()).isZero();
    assertThat(totalsOf(response))
        .containsOnly(entry("incomeTotal", "0.00"), entry("expenseTotal", "0.00"));
  }

  @Test
  @DisplayName("按类型筛：收入加转账的收入合计 512.50、支出合计 0.00；只看支出反过来（SRCH-I11）")
  void totalsFollowTypeFilter() throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> incomeAndTransfer =
        http.get(
            transactionsPath(data.owner().ledgerId()) + "?type=INCOME&type=TRANSFER",
            data.owner().token());
    HttpResponse<String> expenses =
        http.get(transactionsPath(data.owner().ledgerId()) + "?type=EXPENSE", data.owner().token());

    TransactionListResponse first = http.read(incomeAndTransfer, TransactionListResponse.class);
    assertThat(first.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t2());
    assertThat(totalsOf(incomeAndTransfer))
        .containsOnly(entry("incomeTotal", "512.50"), entry("expenseTotal", "0.00"));
    TransactionListResponse second = http.read(expenses, TransactionListResponse.class);
    assertThat(second.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t4());
    assertThat(totalsOf(expenses))
        .containsOnly(entry("incomeTotal", "0.00"), entry("expenseTotal", "312.50"));
  }

  @Test
  @DisplayName("关键词比备注的包含、不区分大小写（SRCH-I12）")
  void keywordMatchesNoteCaseInsensitively() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse byChinese = list(data.owner(), "?keyword=" + encoded("午饭"));
    TransactionListResponse byLowercase = list(data.owner(), "?keyword=kfc");

    assertThat(byChinese.items()).extracting(TransactionResponse::id).containsExactly(data.t3());
    assertThat(byLowercase.items()).extracting(TransactionResponse::id).containsExactly(data.t3());
  }

  @Test
  @DisplayName("关键词比分类的名称：隐藏的分类的名称也算（SRCH-I13）")
  void keywordMatchesCategoryNames() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse byBreakfast = list(data.owner(), "?keyword=" + encoded("早餐"));
    TransactionListResponse bySingleChar = list(data.owner(), "?keyword=" + encoded("餐"));

    assertThat(byBreakfast.items()).extracting(TransactionResponse::id).containsExactly(data.t4());
    assertThat(bySingleChar.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t4());
  }

  @Test
  @DisplayName("关键词比转出、转入账户的名称；没有交易用的名称筛出来是空（SRCH-I14）")
  void keywordMatchesAccountNames() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse byDebitCard = list(data.owner(), "?keyword=" + encoded("储蓄"));
    TransactionListResponse byCreditCard = list(data.owner(), "?keyword=" + encoded("信用卡"));

    assertThat(byDebitCard.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t2(), data.t4());
    assertThat(byCreditCard.items()).isEmpty();
    assertThat(byCreditCard.total()).isZero();
  }

  @Test
  @DisplayName("关键词里的 % _ 当普通字符（SRCH-I15）")
  void keywordTreatsWildcardsAsPlainCharacters() throws Exception {
    SharedData data = createSharedData();
    UUID special =
        recordExpense(
                data.owner(), "77.00", data.cash().getId(), data.transport(), TODAY, "50% off_a")
            .getId();

    TransactionListResponse byPercent = list(data.owner(), "?keyword=%25");
    TransactionListResponse byUnderscore = list(data.owner(), "?keyword=%5F");
    TransactionListResponse byPlain = list(data.owner(), "?keyword=off");
    TransactionListResponse byPercentWithNumber = list(data.owner(), "?keyword=50%25");

    assertThat(byPercent.items()).extracting(TransactionResponse::id).containsExactly(special);
    assertThat(byUnderscore.items()).extracting(TransactionResponse::id).containsExactly(special);
    assertThat(byPlain.items()).extracting(TransactionResponse::id).containsExactly(special);
    assertThat(byPercentWithNumber.items())
        .extracting(TransactionResponse::id)
        .containsExactly(special);
  }

  @Test
  @DisplayName("关键词为空或只含空白等于没传（SRCH-I16）")
  void blankKeywordMeansNoFilter() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse emptyKeyword = list(data.owner(), "?keyword=");
    TransactionListResponse blankKeyword = list(data.owner(), "?keyword=" + encoded("  "));

    assertThat(emptyKeyword.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3(), data.t2(), data.t4());
    assertThat(blankKeyword.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3(), data.t2(), data.t4());
  }

  @Test
  @DisplayName("日期区间两头都是闭区间，只传一头也行（SRCH-I17）")
  void dateRangeIsInclusiveOnBothEnds() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse fromToday = list(data.owner(), "?dateFrom=" + TODAY);
    TransactionListResponse toYesterday = list(data.owner(), "?dateTo=" + YESTERDAY);
    TransactionListResponse onlyYesterday =
        list(data.owner(), "?dateFrom=" + YESTERDAY + "&dateTo=" + YESTERDAY);

    assertThat(fromToday.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1());
    assertThat(toYesterday.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t2(), data.t4());
    assertThat(onlyYesterday.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t2());
  }

  @Test
  @DisplayName("日期区间前后颠倒：422 VALIDATION_FAILED，details 恰好一项 dateTo/RANGE（SRCH-I18）")
  void reversedDateRangeIsValidationFailed() throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> response =
        http.get(
            transactionsPath(data.owner().ledgerId())
                + "?dateFrom="
                + TODAY
                + "&dateTo="
                + YESTERDAY,
            data.owner().token());

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tupleOf("dateTo", "RANGE"));
  }

  @Test
  @DisplayName("金额区间按原币金额、两头都是闭区间，只传一头也行（SRCH-I19）")
  void amountRangeIsInclusiveOnBothEnds() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse fromSixty = list(data.owner(), "?amountMin=60");
    TransactionListResponse toTwelvePointFive = list(data.owner(), "?amountMax=12.50");
    TransactionListResponse both = list(data.owner(), "?amountMin=12.50&amountMax=300");

    assertThat(fromSixty.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t4());
    assertThat(toTwelvePointFive.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t2());
    assertThat(both.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t3(), data.t2(), data.t4());
  }

  @Test
  @DisplayName("金额区间前后颠倒：422 VALIDATION_FAILED，code 是 RANGE（SRCH-I20）")
  void reversedAmountRangeIsValidationFailed() throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> response =
        http.get(
            transactionsPath(data.owner().ledgerId()) + "?amountMin=300&amountMax=60",
            data.owner().token());

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tupleOf("amountMax", "RANGE"));
  }

  @Test
  @DisplayName("本金往来：true 只有 t2，false 是其余四笔（转账不是本金往来）（SRCH-I21）")
  void principalFlagFiltersByPrincipalAmount() throws Exception {
    SharedData data = createSharedData();

    // 样本里的本金往来只有 t2（收入 12.50）：true 的收入合计是它自己、支出合计没有
    HttpResponse<String> principalOnly = listRaw(data.owner(), "?principal=true");
    // false 是其余四笔，转账 t5 不计合计：收入只剩 t1 的 500.00，支出是 t3 加 t4 的 312.50
    HttpResponse<String> principalAbsent = listRaw(data.owner(), "?principal=false");

    TransactionListResponse onlyBody = http.read(principalOnly, TransactionListResponse.class);
    assertThat(onlyBody.items()).extracting(TransactionResponse::id).containsExactly(data.t2());
    assertThat(totalsOf(principalOnly))
        .containsOnly(entry("incomeTotal", "12.50"), entry("expenseTotal", "0.00"));
    TransactionListResponse absentBody = http.read(principalAbsent, TransactionListResponse.class);
    assertThat(absentBody.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3(), data.t4());
    assertThat(totalsOf(principalAbsent))
        .containsOnly(entry("incomeTotal", "500.00"), entry("expenseTotal", "312.50"));
  }

  @Test
  @DisplayName("多个条件之间是并且（SRCH-I22）")
  void conditionsCombineWithAnd() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse body =
        list(
            data.owner(),
            "?type=EXPENSE&keyword=" + encoded("饭") + "&accountId=" + data.debitCard().getId());

    assertThat(body.items()).extracting(TransactionResponse::id).containsExactly(data.t4());
  }

  @Test
  @DisplayName("合计按全部结果算，不是当前页：55 笔收入各 1.00，pageSize 50、total 57、收入合计 567.50（SRCH-I23）")
  void totalsCoverAllMatchesNotOnlyThePage() throws Exception {
    SharedData data = createSharedData();
    for (int i = 0; i < 55; i++) {
      testAccounts.recordIncome(
          data.owner().ledgerId(),
          data.owner().userId(),
          data.cash().getId(),
          data.salary(),
          "1.00",
          TODAY);
    }

    HttpResponse<String> response = listRaw(data.owner(), "?type=INCOME&pageSize=50");
    TransactionListResponse body = http.read(response, TransactionListResponse.class);

    assertThat(body.items()).hasSize(50);
    assertThat(body.total()).isEqualTo(57);
    assertThat(totalsOf(response))
        .containsOnly(entry("incomeTotal", "567.50"), entry("expenseTotal", "0.00"));
  }

  @Test
  @DisplayName("筛不到任何东西：200、items 空、total 0、两个合计 0.00（SRCH-I24）")
  void noMatchesYieldsZeroTotals() throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> response =
        http.get(
            transactionsPath(data.owner().ledgerId()) + "?keyword=" + encoded("根本没有这个词"),
            data.owner().token());

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionListResponse body = http.read(response, TransactionListResponse.class);
    assertThat(body.items()).isEmpty();
    assertThat(body.total()).isZero();
    assertThat(totalsOf(response))
        .containsOnly(entry("incomeTotal", "0.00"), entry("expenseTotal", "0.00"));
  }

  @Test
  @DisplayName("已删除未清除的交易不在结果里、也不进合计（SRCH-I25）")
  void deletedTransactionsAreExcludedFromResultsAndTotals() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse body = list(data.owner(), "?type=EXPENSE");

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t3(), data.t4());
    HttpResponse<String> response =
        http.get(transactionsPath(data.owner().ledgerId()) + "?type=EXPENSE", data.owner().token());
    assertThat(totalsOf(response))
        .containsOnly(entry("incomeTotal", "0.00"), entry("expenseTotal", "312.50"));
  }

  /** SRCH-I26 的表驱动：四种参数的值转换不了，都是 422、明细恰好一项 field/INVALID_FORMAT。 */
  static Stream<Arguments> unconvertibleValues() {
    return Stream.of(
        Arguments.of("type=ABC", "type"),
        Arguments.of("dateFrom=2026-13-01", "dateFrom"),
        Arguments.of("amountMin=abc", "amountMin"),
        Arguments.of("accountId=" + encodedStatic("不是标识"), "accountId"));
  }

  @ParameterizedTest(name = "查询串 {0}，field 是 {1}")
  @MethodSource("unconvertibleValues")
  @DisplayName("参数的值转换不了：422 VALIDATION_FAILED、明细恰好一项 field/INVALID_FORMAT（SRCH-I26）")
  void unconvertibleParameterIsInvalidFormat(String query, String field) throws Exception {
    SharedData data = createSharedData();

    HttpResponse<String> response =
        http.get(transactionsPath(data.owner().ledgerId()) + "?" + query, data.owner().token());

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tupleOf(field, "INVALID_FORMAT"));
  }

  @Test
  @DisplayName("同一个账户的标识重复出现不重复算，只传一个的调用方照旧（SRCH-I27）")
  void duplicatedAccountIdIsCountedOnce() throws Exception {
    SharedData data = createSharedData();

    TransactionListResponse body =
        list(
            data.owner(),
            "?accountId=" + data.cash().getId() + "&accountId=" + data.cash().getId());

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(data.t5(), data.t1(), data.t3());
    assertThat(body.total()).isEqualTo(3);
  }

  @Test
  @DisplayName("账户的标识是别的账本的：200、空结果、不报错（SRCH-I28）")
  void accountOfAnotherLedgerYieldsEmptyResult() throws Exception {
    SharedData data = createSharedData();
    TestAccounts.TestAccount li = testAccounts.create("srchm" + suffix());
    Account debitCardOfLi =
        testAccounts.createAccount(
            li.ledgerId(), li.userId(), "储蓄卡", AccountType.CASH, null, "0", OPENING_DEC_1);

    HttpResponse<String> response =
        http.get(
            transactionsPath(data.owner().ledgerId()) + "?accountId=" + debitCardOfLi.getId(),
            data.owner().token());

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionListResponse body = http.read(response, TransactionListResponse.class);
    assertThat(body.items()).isEmpty();
    assertThat(body.total()).isZero();
  }

  // ---------------------------------------------------------------- 共用的数据和请求的辅助

  /** 共用数据的产物：账户、分类和六笔交易的标识。 */
  private record SharedData(
      TestAccounts.TestAccount owner,
      Account cash,
      Account debitCard,
      Account creditCard,
      UUID dining,
      UUID breakfast,
      UUID transport,
      UUID salary,
      UUID loan,
      UUID t1,
      UUID t2,
      UUID t3,
      UUID t4,
      UUID t5,
      UUID t6) {}

  /**
   * 造共用的数据（test-cases/流水查找.md 第 2 节开头的那组）：三个账户、四个预置分类和挂在其下的 早餐， t1 到 t6
   * 按顺序记（每笔把时钟往前拨一分钟，同一天的按记账时间倒序）， 早餐 记完 t4 之后隐藏，t6 记完之后删除。
   */
  private SharedData createSharedData() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount owner = testAccounts.create("srch" + suffix());
    Account cash = createCash(owner, "现金", "0");
    Account debitCard = createCash(owner, "储蓄卡", "0");
    Account creditCard = createCreditCard(owner, "信用卡");
    UUID salary = categoryId(owner.ledgerId(), "工资收入");
    UUID loan = categoryId(owner.ledgerId(), "收回借款");
    UUID dining = categoryId(owner.ledgerId(), "餐饮");
    UUID transport = categoryId(owner.ledgerId(), "交通");
    UUID breakfast = createCategory(owner, "EXPENSE", "早餐", dining);
    // t1 到 t6 按这个顺序记（用例表的说明），同一天里的先后由记账时间决定
    UUID t1 =
        record(
                owner,
                TransactionType.INCOME,
                "500.00",
                cash.getId(),
                null,
                salary,
                TODAY,
                "工资",
                false,
                0)
            .getId();
    UUID t2 =
        record(
                owner,
                TransactionType.INCOME,
                "12.50",
                debitCard.getId(),
                null,
                loan,
                YESTERDAY,
                "利息",
                true,
                1)
            .getId();
    UUID t3 =
        record(
                owner,
                TransactionType.EXPENSE,
                "12.50",
                cash.getId(),
                null,
                dining,
                YESTERDAY,
                "午饭 KFC",
                false,
                2)
            .getId();
    UUID t4 =
        record(
                owner,
                TransactionType.EXPENSE,
                "300.00",
                debitCard.getId(),
                null,
                breakfast,
                LAST_MONTH_15,
                "早饭",
                false,
                3)
            .getId();
    hideCategory(owner, breakfast);
    UUID t5 =
        record(
                owner,
                TransactionType.TRANSFER,
                "60.00",
                cash.getId(),
                debitCard.getId(),
                null,
                TODAY,
                null,
                false,
                4)
            .getId();
    UUID t6 =
        record(
                owner,
                TransactionType.EXPENSE,
                "99.00",
                cash.getId(),
                null,
                transport,
                TODAY,
                "打车",
                false,
                5)
            .getId();
    deleteTransaction(owner, t6);
    return new SharedData(
        owner,
        cash,
        debitCard,
        creditCard,
        dining,
        breakfast,
        transport,
        salary,
        loan,
        t1,
        t2,
        t3,
        t4,
        t5,
        t6);
  }

  /** 造一个现金账户。 */
  private Account createCash(TestAccounts.TestAccount owner, String name, String openingBalance) {
    return testAccounts.createAccount(
        owner.ledgerId(),
        owner.userId(),
        name,
        AccountType.CASH,
        null,
        openingBalance,
        OPENING_DEC_1);
  }

  /** 造一个信用账户（信用卡：没有交易，关键词用它筛出来是空）。 */
  private Account createCreditCard(TestAccounts.TestAccount owner, String name) {
    return testAccounts.createAccount(
        owner.ledgerId(),
        owner.userId(),
        name,
        AccountType.CREDIT_CARD,
        CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
        "0",
        OPENING_DEC_1);
  }

  /**
   * 记一笔（不经接口，过聚合）：金额人民币、汇率 1，备注可空，本金往来的标记照参数（带标记时本金金额等于金额）。 第 {@code minute} 分钟记账：把时钟拨到 18
   * 点过第几分的时刻，同一天的次序由它决定，记账时间就是那一刻。
   */
  private Transaction record(
      TestAccounts.TestAccount owner,
      TransactionType type,
      String amount,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId,
      LocalDate date,
      String note,
      boolean principalFlow,
      int minute) {
    Instant recordedAt = DECEMBER_26_EVENING.plusSeconds(60L * minute);
    TestClock.set(recordedAt);
    Transaction transaction =
        type == TransactionType.TRANSFER
            ? Transaction.transfer(
                UUID.randomUUID(),
                owner.ledgerId(),
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                "CNY",
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                2,
                date,
                accountId,
                toAccountId,
                null,
                note,
                owner.userId(),
                recordedAt)
            : Transaction.record(
                UUID.randomUUID(),
                owner.ledgerId(),
                type,
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                null,
                null,
                2,
                date,
                accountId,
                categoryId,
                principalFlow,
                null,
                note,
                owner.userId(),
                recordedAt);
    return transactionRepository.save(transaction);
  }

  /** 走接口删除一笔流水并断言是 204。 */
  private void deleteTransaction(TestAccounts.TestAccount owner, UUID transactionId)
      throws Exception {
    HttpResponse<String> response =
        http.delete(
            transactionsPath(owner.ledgerId()) + "/" + transactionId,
            owner.token(),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(204);
  }

  /** 账本里第一个指定名称的预置分类（工资收入、收回借款、餐饮、交通都在预置里）。 */
  private UUID categoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 走接口新建一个分类并断言是 201（自定义的 早餐 挂在 餐饮 下；SRCH-I10 里 li 的 兼职）。 */
  private UUID createCategory(
      TestAccounts.TestAccount owner, String type, String name, UUID parentId) throws Exception {
    Map<String, Object> body =
        parentId == null
            ? Map.of("type", type, "name", name)
            : Map.of("type", type, "name", name, "parentId", parentId.toString());
    HttpResponse<String> response =
        http.postJson("/api/v1/ledgers/" + owner.ledgerId() + "/categories", owner.token(), body);
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    return http.read(response, CategoryResponse.class).id();
  }

  /** 走接口隐藏一个分类并断言是 200。 */
  private void hideCategory(TestAccounts.TestAccount owner, UUID categoryId) throws Exception {
    HttpResponse<String> response =
        http.postNoBody(
            "/api/v1/ledgers/" + owner.ledgerId() + "/categories/" + categoryId + "/hide",
            owner.token(),
            Map.of());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
  }

  /** 记一笔支出（SRCH-I15 另记的那笔，走聚合）：时钟拨到第 6 分钟，记账时间就是那一刻。 */
  private Transaction recordExpense(
      TestAccounts.TestAccount owner,
      String amount,
      UUID accountId,
      UUID categoryId,
      LocalDate date,
      String note) {
    Instant recordedAt = DECEMBER_26_EVENING.plusSeconds(60L * 6);
    TestClock.set(recordedAt);
    Transaction transaction =
        Transaction.record(
            UUID.randomUUID(),
            owner.ledgerId(),
            TransactionType.EXPENSE,
            Money.of(amount, "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            date,
            accountId,
            categoryId,
            false,
            null,
            note,
            owner.userId(),
            recordedAt);
    return transactionRepository.save(transaction);
  }

  /** 读流水列表的原始响应并断言是 200（要断言合计的字符串时用）。 */
  private HttpResponse<String> listRaw(TestAccounts.TestAccount owner, String query)
      throws Exception {
    HttpResponse<String> response =
        http.get(transactionsPath(owner.ledgerId()) + query, owner.token());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return response;
  }

  /** 读流水列表并断言是 200（查询串由用例给）。 */
  private TransactionListResponse list(TestAccounts.TestAccount owner, String query)
      throws Exception {
    return http.read(listRaw(owner, query), TransactionListResponse.class);
  }

  /** 响应正文里两个合计的字符串值（金额按接口的约定输出成字符串，用例断言的是字符串）。 */
  private Map<String, String> totalsOf(HttpResponse<String> response) throws Exception {
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    return Map.of(
        "incomeTotal", body.get("incomeTotal").toString(),
        "expenseTotal", body.get("expenseTotal").toString());
  }

  /** 查询串里的值要编码：URLEncoder 把空格编成 +，Tomcat 在查询串里把 + 解成空格，正好。 */
  private static String encoded(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /** 静态表驱动里用的编码（实例方法用不了）。 */
  private static String encodedStatic(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /** 断言明细的 (field, code) 二元组。 */
  private static org.assertj.core.groups.Tuple tupleOf(String field, String code) {
    return org.assertj.core.groups.Tuple.tuple(field, code);
  }

  private String transactionsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transactions";
  }
}
