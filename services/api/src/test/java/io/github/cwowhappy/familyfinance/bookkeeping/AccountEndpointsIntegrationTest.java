package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountCategory;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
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
import io.github.cwowhappy.familyfinance.support.TestLedgers;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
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
 * 资金账户的六个接口在整条主过滤链上的行为。用例是 ACT-I01 到 ACT-I51（含 I06a、I33a、I37a）， 见 test-cases/资金账户.md 第 2 节。
 *
 * <p>ACT-I16、ACT-I16a（参数校验和解析不了的正文）写在 {@code AccountControllerValidationTest}（独立环境的 MockMvc），这里不重复；
 * ACT-I50、ACT-I51 的列精度样本在切片测试和这里的表驱动行各有一份。
 *
 * <p>账户用 {@link TestAccounts#createAccount} 直接造（不经接口），交易用 {@link Transaction} 的工厂方法加 {@link
 * TransactionRepository} 直接造（交易的接口在 Task 6）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class AccountEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  /** 账户造数用的期初日期：默认时钟（2026-06-01）和拨动的时钟（2026-12-27）都在它之后。 */
  private static final LocalDate OPENING_JAN_1 = LocalDate.of(2026, 1, 1);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestLedgers testLedgers;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private Clock clock;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  // ---------------------------------------------------------------- 2.1 GET /accounts

  @Test
  @DisplayName("没有登录时账户列表是 401（ACT-I01）")
  void listRequiresLogin() throws Exception {
    HttpResponse<String> response = http.get(accountsPath(UUID.randomUUID()), null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，账户列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACT-I02）")
  void mustChangePasswordBlocksList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix(), true);

    HttpResponse<String> response = http.get(accountsPath(account.ledgerId()), account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：403，正文只有统一的四个字段，没有任何账户的数据（ACT-I03）")
  void othersLedgerListIs403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");
    createAccount(li, "现金", AccountType.CASH, "0");

    HttpResponse<String> response = http.get(accountsPath(li.ledgerId()), zhang.token());

    ErrorResponse body = http.assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    assertThat(http.bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(accountRows(li.ledgerId())).isEqualTo(2);
  }

  @Test
  @DisplayName("不存在的账本和别人的账本看起来一样：403、同一句说明（ACT-I04）")
  void unknownLedgerListLooksLikeOthersLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());

    HttpResponse<String> forOthers = http.get(accountsPath(li.ledgerId()), zhang.token());
    HttpResponse<String> forUnknown = http.get(accountsPath(UUID.randomUUID()), zhang.token());

    ErrorResponse othersBody = http.assertError(forOthers, 403, "FORBIDDEN");
    ErrorResponse unknownBody = http.assertError(forUnknown, 403, "FORBIDDEN");
    assertThat(unknownBody.code()).isEqualTo(othersBody.code());
    assertThat(unknownBody.message()).isEqualTo(othersBody.message());
    assertThat(unknownBody.details()).isEqualTo(othersBody.details());
  }

  @Test
  @DisplayName("还没有账户时列表是空的，两项合计都是 0（ACT-I05）")
  void emptyListHasZeroTotals() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acte" + suffix());

    AccountListResponse body = listAccounts(account, false);

    assertThat(body.items()).isEmpty();
    assertThat(body.totals().cashBalance()).isEqualByComparingTo("0");
    assertThat(body.totals().creditOutstanding()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("列表的余额、合计和顺序照 BR-06、BR-07 算，items 默认不含已归档的（ACT-I06）")
  void listComputesBalancesAndTotals() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actb" + suffix());
    UUID ledgerId = account.ledgerId();
    Account a = createAccount(account, "现金A", AccountType.CASH, "100");
    Account b = createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD, "200");
    Account c =
        createAccount(
            account,
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "200");
    createArchivedAccount(account, "旧卡D", AccountType.CASH, "500");
    // A：收入 50、支出 30；B：转出 20、转入 10（对方都是信用卡 C：欠款本 feature 不随交易变化，合计不被搅乱）
    record(account, "50", TransactionType.INCOME, LocalDate.of(2026, 12, 10), a.getId(), null);
    record(account, "30", TransactionType.EXPENSE, LocalDate.of(2026, 12, 11), a.getId(), null);
    transfer(account, "20", LocalDate.of(2026, 12, 15), b.getId(), c.getId());
    transfer(account, "10", LocalDate.of(2026, 12, 16), c.getId(), b.getId());

    AccountListResponse body = listAccounts(account, false);

    assertThat(body.items()).hasSize(3);
    assertThat(body.items())
        .extracting(AccountResponse::name)
        .containsExactly("现金A", "储蓄卡B", "信用卡C");
    AccountResponse first = body.items().get(0);
    assertThat(first.id()).isEqualTo(a.getId());
    assertThat(first.balance()).isEqualByComparingTo("120");
    assertThat(first.hasTransactions()).isTrue();
    AccountResponse second = body.items().get(1);
    assertThat(second.balance()).isEqualByComparingTo("190");
    AccountResponse third = body.items().get(2);
    assertThat(third.outstanding()).isEqualByComparingTo("200");
    assertThat(third.usedCredit()).isEqualByComparingTo("200");
    assertThat(third.availableCredit()).isEqualByComparingTo("9800");
    assertThat(third.balance()).isNull();
    // 每一项：type、category、currency、openingBalance、openingDate、status 同创建时的值
    assertThat(first.type()).isEqualTo(AccountType.CASH);
    assertThat(first.category()).isEqualTo(AccountCategory.CASH);
    assertThat(first.currency()).isEqualTo("CNY");
    assertThat(first.openingBalance()).isEqualByComparingTo("100");
    assertThat(first.openingDate()).isEqualTo(OPENING_JAN_1);
    assertThat(first.status()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(body.totals().cashBalance()).isEqualByComparingTo("810");
    assertThat(body.totals().creditOutstanding()).isEqualByComparingTo("200");

    AccountListResponse withArchived = listAccounts(account, true);
    assertThat(withArchived.items()).hasSize(4);
    assertThat(withArchived.items().get(3).name()).isEqualTo("旧卡D");
    assertThat(withArchived.items().get(3).status()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(withArchived.items().get(3).balance()).isEqualByComparingTo("500");
  }

  @Test
  @DisplayName("新记的支出让余额和合计同步变化（ACT-I07）")
  void newExpenseChangesBalanceAndTotals() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actn" + suffix());
    Account a = createAccount(account, "现金A", AccountType.CASH, "100");
    Account b = createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD, "200");
    Account c =
        createAccount(
            account,
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "200");
    createArchivedAccount(account, "旧卡D", AccountType.CASH, "500");
    record(account, "50", TransactionType.INCOME, LocalDate.of(2026, 12, 10), a.getId(), null);
    record(account, "30", TransactionType.EXPENSE, LocalDate.of(2026, 12, 11), a.getId(), null);
    transfer(account, "20", LocalDate.of(2026, 12, 15), b.getId(), c.getId());
    transfer(account, "10", LocalDate.of(2026, 12, 16), c.getId(), b.getId());

    record(account, "10", TransactionType.EXPENSE, LocalDate.of(2026, 12, 20), a.getId(), null);

    AccountListResponse body = listAccounts(account, false);
    assertThat(body.items().get(0).balance()).isEqualByComparingTo("110");
    assertThat(body.totals().cashBalance()).isEqualByComparingTo("800");
  }

  @Test
  @DisplayName("信用卡多缴：欠款为负照显示，已用额度最低是 0，合计照加负数（ACT-I06a）")
  void negativeCreditOutstandingShowsNegative() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actv" + suffix());
    createAccount(
        account,
        "招行E",
        AccountType.CREDIT_CARD,
        CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
        "-200");

    AccountListResponse body = listAccounts(account, false);

    assertThat(body.items()).hasSize(1);
    assertThat(body.items().get(0).outstanding()).isEqualByComparingTo("-200");
    assertThat(body.items().get(0).usedCredit()).isEqualByComparingTo("0");
    assertThat(body.items().get(0).availableCredit()).isEqualByComparingTo("10200");
    assertThat(body.totals().creditOutstanding()).isEqualByComparingTo("-200");
  }

  // ---------------------------------------------------------------- 2.2 POST /accounts

  @Test
  @DisplayName("没有登录时新建账户是 401（ACT-I08）")
  void createRequiresLogin() throws Exception {
    HttpResponse<String> response =
        http.postJson(accountsPath(UUID.randomUUID()), null, Map.of("name", "现金"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，新建账户是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACT-I09）")
  void mustChangePasswordBlocksCreate() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix(), true);

    HttpResponse<String> response =
        http.postJson(accountsPath(account.ledgerId()), account.token(), Map.of("name", "现金"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    assertThat(accountRows(account.ledgerId())).isZero();
  }

  @Test
  @DisplayName("在别人的账本里新建：403，正文只有四个字段，accounts 里没有多出来的行（ACT-I10）")
  void createInOthersLedgerIs403() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(li.ledgerId()), zhang.token(), Map.of("name", "现金", "type", "CASH"));

    ErrorResponse body = http.assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    assertThat(http.bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(accountRows(li.ledgerId())).isZero();
  }

  @Test
  @DisplayName("新建现金账户：缺省值都补上，余额就是期初（ACT-I11）")
  void createCashFillsDefaults() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("actc" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "现金", "type", "CASH"));

    assertThat(response.statusCode()).isEqualTo(201);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.id()).isNotNull();
    assertThat(body.ledgerId()).isEqualTo(account.ledgerId());
    assertThat(body.type()).isEqualTo(AccountType.CASH);
    assertThat(body.category()).isEqualTo(AccountCategory.CASH);
    assertThat(body.currency()).isEqualTo("CNY");
    assertThat(body.icon()).isEqualTo("cash");
    assertThat(body.openingBalance()).isEqualByComparingTo("0");
    assertThat(body.openingDate()).isEqualTo(LocalDate.of(2026, 12, 27));
    assertThat(body.status()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(body.creditLimit()).isNull();
    assertThat(body.statementDay()).isNull();
    assertThat(body.dueDay()).isNull();
    assertThat(body.minPaymentRatio()).isNull();
    assertThat(body.balance()).isEqualByComparingTo("0");
    assertThat(body.hasTransactions()).isFalse();
  }

  @Test
  @DisplayName("不带类型的缺省是储蓄卡（ACT-I12）")
  void createWithoutTypeDefaultsToDebitCard() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actd" + suffix());

    HttpResponse<String> response =
        http.postJson(accountsPath(account.ledgerId()), account.token(), Map.of("name", "工资卡"));

    assertThat(response.statusCode()).isEqualTo(201);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.type()).isEqualTo(AccountType.DEBIT_CARD);
    assertThat(body.category()).isEqualTo(AccountCategory.CASH);
  }

  @Test
  @DisplayName("新建信用卡：条款照传，最低还款额比例缺省 10%，欠款的三个字段是 0（ACT-I13）")
  void createCreditCardWithTerms() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actk" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of(
                "name", "招行",
                "type", "CREDIT_CARD",
                "creditLimit", "10000",
                "statementDay", 5,
                "dueDay", 25));

    assertThat(response.statusCode()).isEqualTo(201);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.category()).isEqualTo(AccountCategory.CREDIT);
    assertThat(body.creditLimit()).isEqualByComparingTo("10000");
    assertThat(body.statementDay()).isEqualTo(5);
    assertThat(body.dueDay()).isEqualTo(25);
    assertThat(body.minPaymentRatio()).isEqualByComparingTo("0.1");
    assertThat(body.outstanding()).isEqualByComparingTo("0");
    assertThat(body.usedCredit()).isEqualByComparingTo("0");
    assertThat(body.availableCredit()).isEqualByComparingTo("10000");
    assertThat(body.balance()).isNull();
  }

  @Test
  @DisplayName("重名：同一个账本里 422 ACT_NAME_DUPLICATE，别的账本可以同名（ACT-I14）")
  void duplicateNameOnlyWithinLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    http.postJson(accountsPath(zhang.ledgerId()), zhang.token(), Map.of("name", "工资卡"));

    HttpResponse<String> duplicate =
        http.postJson(accountsPath(zhang.ledgerId()), zhang.token(), Map.of("name", "工资卡"));
    HttpResponse<String> otherLedger =
        http.postJson(accountsPath(li.ledgerId()), li.token(), Map.of("name", "工资卡"));

    http.assertError(duplicate, 422, "ACT_NAME_DUPLICATE");
    assertThat(otherLedger.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("并发新建同名的账户：恰好一个 201、另一个 422 ACT_NAME_DUPLICATE，没有 500（ACT-I14 的并发口径）")
  void concurrentDuplicateCreatesYieldOne201AndOne422() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix());
    // 跑几轮提高两个线程真正重叠（都过了重名预查、在唯一约束上分先后）的概率：预查路径和约束路径的结论一样
    for (int round = 0; round < 5; round++) {
      String body = "{\"name\":\"并发工资卡" + round + "\",\"type\":\"DEBIT_CARD\"}";
      List<HttpResponse<String>> results = new CopyOnWriteArrayList<>();
      CountDownLatch start = new CountDownLatch(1);
      Runnable task =
          () -> {
            try {
              start.await();
              results.add(
                  http.postRaw(
                      accountsPath(account.ledgerId()),
                      account.token(),
                      body,
                      Map.of(HttpHeaders.CONTENT_TYPE, "application/json")));
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          };
      Thread first = new Thread(task);
      Thread second = new Thread(task);
      first.start();
      second.start();
      // 两个线程同时发：不管谁先谁后，先提交的 201，撞上唯一约束的 422
      start.countDown();
      first.join();
      second.join();

      assertThat(results).as("第 %d 轮", round).hasSize(2);
      assertThat(results)
          .as("第 %d 轮", round)
          .extracting(HttpResponse::statusCode)
          .containsExactlyInAnyOrder(201, 422);
      for (HttpResponse<String> response : results) {
        if (response.statusCode() == 422) {
          assertThat(http.read(response, ErrorResponse.class).code())
              .isEqualTo("ACT_NAME_DUPLICATE");
        }
      }
    }
    assertThat(accountRows(account.ledgerId())).isEqualTo(5);
  }

  @Test
  @DisplayName("币种没有启用：422 ACT_CURRENCY_NOT_ENABLED（ACT-I15）")
  void createWithDisabledCurrencyIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actu" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "美元卡", "currency", "USD"));

    http.assertError(response, 422, "ACT_CURRENCY_NOT_ENABLED");
  }

  @Test
  @DisplayName("信用卡缺条款：422 VALIDATION_FAILED，明细恰好三项、都是 REQUIRED（ACT-I17）")
  void createCreditCardWithoutTermsIsValidationFailed() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actm" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "招行", "type", "CREDIT_CARD"));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field)
        .containsExactly("creditLimit", "statementDay", "dueDay");
    assertThat(body.details()).extracting(ErrorDetail::code).containsOnly("REQUIRED");
  }

  @Test
  @DisplayName("新建时期初日期晚于今天：422 ACT_OPENING_DATE_IN_FUTURE（ACT-I18）")
  void createWithOpeningDateAfterTodayIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("actf" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "现金", "openingDate", "2026-12-28"));

    http.assertError(response, 422, "ACT_OPENING_DATE_IN_FUTURE");
  }

  @Test
  @DisplayName("跨站的新建和同源但不是 JSON 的新建都是 403，accounts 里没有多出来的行（ACT-I19）")
  void crossSiteOrNonJsonCreateIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acts" + suffix());
    String body = "{\"name\":\"现金\",\"type\":\"CASH\"}";

    HttpResponse<String> crossSite =
        http.postRaw(
            accountsPath(account.ledgerId()),
            account.token(),
            body,
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
    HttpResponse<String> nonJson =
        http.postRaw(
            accountsPath(account.ledgerId()),
            account.token(),
            body,
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    http.assertError(crossSite, 403, "FORBIDDEN");
    http.assertError(nonJson, 403, "FORBIDDEN");
    assertThat(accountRows(account.ledgerId())).isZero();
  }

  @Test
  @DisplayName("期初余额可以为负，余额同步为负（ACT-I20）")
  void createWithNegativeOpeningBalance() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("actg" + suffix());

    HttpResponse<String> response =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of(
                "name", "旧卡",
                "type", "DEBIT_CARD",
                "openingBalance", "-50.25",
                "openingDate", "2026-12-01"));

    assertThat(response.statusCode()).isEqualTo(201);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.openingBalance()).isEqualByComparingTo("-50.25");
    assertThat(body.openingDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(body.balance()).isEqualByComparingTo("-50.25");
  }

  @Test
  @DisplayName("金额类的字段超出列的精度：422 VALIDATION_FAILED、明细 DIGITS，没有落库（ACT-I50）")
  void createWithOverPrecisionAmountsIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix());
    List<Map<String, Object>> bodies = new ArrayList<>();
    List<String> fields = new ArrayList<>();
    // opening_balance、credit_limit 是 numeric(19,4)：整数部分最多 15 位、小数部分最多 4 位
    bodies.add(Map.of("name", "现金", "openingBalance", "1234567890123456"));
    fields.add("openingBalance");
    bodies.add(Map.of("name", "现金", "openingBalance", "0.00005"));
    fields.add("openingBalance");
    bodies.add(
        Map.of(
            "name", "招行",
            "type", "CREDIT_CARD",
            "creditLimit", "10000.00001",
            "statementDay", 5,
            "dueDay", 25));
    fields.add("creditLimit");
    // min_payment_ratio 是 numeric(9,6)：小数部分最多 6 位（整数位归值域的约束管）
    bodies.add(
        Map.of(
            "name", "招行",
            "type", "CREDIT_CARD",
            "creditLimit", "10000",
            "statementDay", 5,
            "dueDay", 25,
            "minPaymentRatio", "0.1234567"));
    fields.add("minPaymentRatio");

    for (int i = 0; i < bodies.size(); i++) {
      ErrorResponse body =
          http.assertError(
              http.postJson(accountsPath(account.ledgerId()), account.token(), bodies.get(i)),
              422,
              "VALIDATION_FAILED");
      assertThat(body.details()).as("第 %d 行", i + 1).hasSize(1);
      assertThat(body.details().get(0).field()).as("第 %d 行", i + 1).isEqualTo(fields.get(i));
      assertThat(body.details().get(0).code()).as("第 %d 行", i + 1).isEqualTo("DIGITS");
    }
    // 3 位小数过得了 DTO 的 DIGITS（列精度 4 位），被应用服务按币种的小数位拦下（人民币 2 位；F-005 用例 README 第 3 章
    // 给这条用例补的一行——按币种核的口径本身由 BAL-I05 钉）
    http.assertError(
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of(
                "name", "招行",
                "type", "CREDIT_CARD",
                "creditLimit", "10000.005",
                "statementDay", 5,
                "dueDay", 25)),
        422,
        "ACT_AMOUNT_SCALE_EXCEEDED");
    assertThat(accountRows(account.ledgerId())).isZero();
  }

  @Test
  @DisplayName("期初余额和信用额度按账户币种的小数位核：超位的三个分支 422、放行的两个分支按币种位输出（BAL-I05，分两步变绿在此变绿）")
  void createWithOverCurrencyScaleAmountsIsRejected() throws Exception {
    // BAL-I05（需求 38；设计 1.4.3 节）：DTO 的 @Digits(fraction = 4) 保留、列精度的兜底，币种的规则更严、在应用服务核；
    // 前置：账本启用 CNY、USD、JPY（经 TestLedgers 走聚合）。422 的三个分支在 Task 3 拦下；
    // 201 的两个放行分支（美元期初 "1000.50"、日元 "-1000"，都是字符串断言）随接口金额按币种输出在本任务落——这条用例分两步变绿
    TestAccounts.TestAccount account = testAccounts.create("balc" + suffix());
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD", "JPY");
    List<Map<String, Object>> bodies = new ArrayList<>();
    // 美元 2 位：期初 4 位超出
    bodies.add(Map.of("name", "美元现金", "currency", "USD", "openingBalance", "1000.5000"));
    // 日元 0 位：期初 1 位超出
    bodies.add(Map.of("name", "日元现金", "currency", "JPY", "openingBalance", "1000.5"));
    // 美元 2 位：信用额度 3 位超出
    bodies.add(
        Map.of(
            "name",
            "美元招行",
            "type",
            "CREDIT_CARD",
            "currency",
            "USD",
            "creditLimit",
            "100.500",
            "statementDay",
            5,
            "dueDay",
            25));

    for (int i = 0; i < bodies.size(); i++) {
      http.assertError(
          http.postJson(accountsPath(account.ledgerId()), account.token(), bodies.get(i)),
          422,
          "ACT_AMOUNT_SCALE_EXCEEDED");
    }
    // 201 的两个放行分支：金额恰好在币种的小数位上，按账户币种的小数位输出
    HttpResponse<String> usdOpening =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "美元现金", "currency", "USD", "openingBalance", "1000.50"));
    assertThat(usdOpening.statusCode()).isEqualTo(201);
    assertThat(readMap(usdOpening).get("openingBalance")).isEqualTo("1000.50");
    HttpResponse<String> jpyOpening =
        http.postJson(
            accountsPath(account.ledgerId()),
            account.token(),
            Map.of("name", "日元现金", "currency", "JPY", "openingBalance", "-1000"));
    assertThat(jpyOpening.statusCode()).isEqualTo(201);
    assertThat(readMap(jpyOpening).get("openingBalance")).isEqualTo("-1000");
    assertThat(accountRows(account.ledgerId())).isEqualTo(2);
  }

  // ---------------------------------------------------------------- 2.3 GET /accounts/{accountId}

  @Test
  @DisplayName("没有登录时账户详情是 401（ACT-I21）")
  void detailRequiresLogin() throws Exception {
    HttpResponse<String> response =
        http.get(accountPath(UUID.randomUUID(), UUID.randomUUID()), null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，账户详情是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACT-I22）")
  void mustChangePasswordBlocksDetail() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix(), true);
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.get(accountPath(account.ledgerId(), a.getId()), account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账户：403，正文里没有任何账户的字段（ACT-I23）")
  void othersAccountDetailIs403() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    Account a = createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response = http.get(accountPath(li.ledgerId(), a.getId()), zhang.token());

    ErrorResponse body = http.assertError(response, 403, "FORBIDDEN");
    assertThat(http.bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("详情和列表里的是同一个对象（ACT-I24）")
  void detailMatchesListItem() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acto" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    AccountListResponse list = listAccounts(account, false);
    HttpResponse<String> response =
        http.get(accountPath(account.ledgerId(), a.getId()), account.token());

    AccountResponse detail = http.read(response, AccountResponse.class);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(detail).isEqualTo(list.items().get(0));
  }

  @Test
  @DisplayName("账户不在路径里的账本（别的账本的、不存在的）：404，正文里没有账户的字段（ACT-I25）")
  void detailOutsideLedgerOrMissingIs404() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    Account a = createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> inWrongLedger =
        http.get(accountPath(zhang.ledgerId(), a.getId()), zhang.token());
    HttpResponse<String> missing =
        http.get(accountPath(zhang.ledgerId(), UUID.randomUUID()), zhang.token());

    http.assertError(inWrongLedger, 404, "NOT_FOUND");
    http.assertError(missing, 404, "NOT_FOUND");
    assertThat(http.bodyKeys(inWrongLedger))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  // ---------------------------------------------------------------- 2.4 PUT /accounts/{accountId}

  @Test
  @DisplayName("没有登录时编辑账户是 401（ACT-I26）")
  void updateRequiresLogin() throws Exception {
    HttpResponse<String> response =
        http.putJson(accountPath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of("name", "x"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，编辑账户是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACT-I27）")
  void mustChangePasswordBlocksUpdate() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix(), true);
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "新版",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("编辑别人的账户：403，正文只有四个字段，账户没有变（ACT-I28）")
  void updateInOthersLedgerIs403() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    Account a = createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(li.ledgerId(), a.getId()),
            zhang.token(),
            Map.of(
                "name",
                "改掉",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    ErrorResponse body = http.assertError(response, 403, "FORBIDDEN");
    assertThat(http.bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    HttpResponse<String> asOwner = http.get(accountPath(li.ledgerId(), a.getId()), li.token());
    assertThat(http.read(asOwner, AccountResponse.class).name()).isEqualTo("工资卡");
  }

  @Test
  @DisplayName("编辑名称、图标、排序、期初：都变了，类型和币种不变，updatedAt 晚于 createdAt（ACT-I29）")
  void updateChangesDetailsAndOpening() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("actu" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "0");
    TestClock.advance(Duration.ofHours(1));

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name", "新版工资卡",
                "type", "DEBIT_CARD",
                "currency", "CNY",
                "icon", "wallet",
                "sortOrder", 2,
                "openingBalance", "300",
                "openingDate", "2026-12-01"));

    assertThat(response.statusCode()).isEqualTo(200);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.name()).isEqualTo("新版工资卡");
    assertThat(body.icon()).isEqualTo("wallet");
    assertThat(body.sortOrder()).isEqualTo(2);
    assertThat(body.openingBalance()).isEqualByComparingTo("300");
    assertThat(body.openingDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(body.type()).isEqualTo(AccountType.DEBIT_CARD);
    assertThat(body.currency()).isEqualTo("CNY");
    assertThat(body.balance()).isEqualByComparingTo("300");
    assertThat(body.updatedAt()).isAfter(body.createdAt());
  }

  @Test
  @DisplayName("没有交易时可以改类型：储蓄卡变第三方支付，再变成信用卡（ACT-I30）")
  void updateChangesTypeWithoutTransactions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actt" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "0");

    HttpResponse<String> toThirdParty =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "THIRD_PARTY",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "0",
                "openingDate",
                "2026-01-01"));
    HttpResponse<String> toCreditCard =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "招行",
                "type",
                "CREDIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "0",
                "openingDate",
                "2026-01-01",
                "creditLimit",
                "10000",
                "statementDay",
                5,
                "dueDay",
                25));

    assertThat(toThirdParty.statusCode()).isEqualTo(200);
    assertThat(http.read(toThirdParty, AccountResponse.class).type())
        .isEqualTo(AccountType.THIRD_PARTY);
    assertThat(toCreditCard.statusCode()).isEqualTo(200);
    AccountResponse body = http.read(toCreditCard, AccountResponse.class);
    assertThat(body.category()).isEqualTo(AccountCategory.CREDIT);
    assertThat(body.creditLimit()).isEqualByComparingTo("10000");
    assertThat(body.statementDay()).isEqualTo(5);
    assertThat(body.dueDay()).isEqualTo(25);
  }

  @Test
  @DisplayName("编辑时把币种改成账本没启用的：422 ACT_CURRENCY_NOT_ENABLED，账户没有变（ACT-I15 的编辑口径）")
  void updateWithDisabledCurrencyIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actuc" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "USD",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    http.assertError(response, 422, "ACT_CURRENCY_NOT_ENABLED");
    assertThat(getAccount(account, a.getId()).currency()).isEqualTo("CNY");
  }

  @Test
  @DisplayName("有交易之后币种和信用类别锁住，删除但没清除的交易也算数（ACT-I31）")
  void typeAndCurrencyLockedWithTransactions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actk" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    record(account, "30", TransactionType.EXPENSE, LocalDate.of(2026, 12, 10), a.getId(), null);
    Account credit =
        createAccount(
            account,
            "招行",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "0");
    record(
        account, "100", TransactionType.INCOME, LocalDate.of(2026, 12, 11), credit.getId(), null);

    HttpResponse<String> currencyChanged =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "USD",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));
    HttpResponse<String> toCreditCard =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "CREDIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01",
                "creditLimit",
                "10000",
                "statementDay",
                5,
                "dueDay",
                25));
    HttpResponse<String> creditToDebit =
        http.putJson(
            accountPath(account.ledgerId(), credit.getId()),
            account.token(),
            Map.of(
                "name",
                "招行",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                1,
                "openingBalance",
                "0",
                "openingDate",
                "2026-01-01"));
    HttpResponse<String> cashToCash =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "THIRD_PARTY",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    http.assertError(currencyChanged, 422, "ACT_TYPE_OR_CURRENCY_LOCKED");
    http.assertError(toCreditCard, 422, "ACT_TYPE_OR_CURRENCY_LOCKED");
    http.assertError(creditToDebit, 422, "ACT_TYPE_OR_CURRENCY_LOCKED");
    assertThat(cashToCash.statusCode()).isEqualTo(200);
    // 唯一的一笔交易删掉（逻辑删除，还没有清除）之后：币种还是不能改（M5 恢复之后币种要对得上）
    deleteOnlyExpense(account, a.getId());
    HttpResponse<String> afterDelete =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "THIRD_PARTY",
                "currency",
                "USD",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));
    http.assertError(afterDelete, 422, "ACT_TYPE_OR_CURRENCY_LOCKED");
    // 账户没有变：类型和币种还是原值
    AccountResponse body = getAccount(account, a.getId());
    assertThat(body.type()).isEqualTo(AccountType.THIRD_PARTY);
    assertThat(body.currency()).isEqualTo("CNY");
  }

  @Test
  @DisplayName("改期初余额后余额同步重算（ACT-I32）")
  void updateOpeningBalanceRecomputesBalance() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actw" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    record(account, "30", TransactionType.EXPENSE, LocalDate.of(2026, 12, 10), a.getId(), null);

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "500",
                "openingDate",
                "2026-01-01"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, AccountResponse.class).balance()).isEqualByComparingTo("470");
  }

  @Test
  @DisplayName("期初日期改到某笔已有交易之后：422，明细列出受影响的 2 笔（早于新期初日期的），期初没有变（ACT-I33）")
  void openingDateAfterTransactionsListsAffected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acti" + suffix());
    Account a =
        createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100", LocalDate.of(2026, 12, 1));
    Category dining = expenseCategory(account.ledgerId());
    for (LocalDate date :
        List.of(
            LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 12, 10),
            LocalDate.of(2026, 12, 15),
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 26))) {
      record(account, "12.50", TransactionType.EXPENSE, date, a.getId(), dining.getId());
    }

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-12-12"));

    // 受影响的 = 交易日期早于新期初日期的（它们会违反“交易日期不能早于期初日期”）
    ErrorResponse body = http.assertError(response, 422, "ACT_OPENING_DATE_AFTER_TRANSACTIONS");
    assertThat(body.message()).isEqualTo("期初日期不能晚于已有的交易，一共 2 笔");
    assertThat(body.details()).hasSize(2);
    for (int i = 0; i < 2; i++) {
      ErrorDetail detail = body.details().get(i);
      assertThat(detail.field()).isEqualTo("openingDate");
      assertThat(detail.code()).isEqualTo("TRANSACTION_AFTER_OPENING");
      // “日期 类型 金额 分类名”：金额按数值比较
      String[] parts = detail.message().split(" ");
      assertThat(parts).hasSize(4);
      assertThat(parts[0]).isEqualTo(List.of("2026-12-05", "2026-12-10").get(i));
      assertThat(parts[1]).isEqualTo("支出");
      assertThat(new BigDecimal(parts[2])).isEqualByComparingTo("12.50");
      assertThat(parts[3]).isEqualTo(dining.getName());
    }
    // openingDate 没有变，仍是 12-01
    assertThat(getAccount(account, a.getId()).openingDate()).isEqualTo(LocalDate.of(2026, 12, 1));
  }

  @Test
  @DisplayName("受影响的交易超过 5 笔时只列最早的 5 笔，message 写明一共 6 笔（ACT-I33a）")
  void openingDateAfterTransactionsCapsDetailsAtFive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actj" + suffix());
    Account a =
        createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100", LocalDate.of(2026, 12, 1));
    Category dining = expenseCategory(account.ledgerId());
    for (int day = 2; day <= 7; day++) {
      record(
          account,
          "12.50",
          TransactionType.EXPENSE,
          LocalDate.of(2026, 12, day),
          a.getId(),
          dining.getId());
    }

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-12-12"));

    // 受影响的一共 6 笔（12-02 到 12-07 全部早于 12-12），明细只列最早的 5 笔
    ErrorResponse body = http.assertError(response, 422, "ACT_OPENING_DATE_AFTER_TRANSACTIONS");
    assertThat(body.message()).isEqualTo("期初日期不能晚于已有的交易，一共 6 笔，列出最早的 5 笔");
    assertThat(body.details()).hasSize(5);
    assertThat(body.details())
        .extracting(ErrorDetail::message)
        .map(message -> message.split(" ")[0])
        .containsExactly("2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06");
  }

  @Test
  @DisplayName("期初日期等于最早一笔交易的日期：允许（ACT-I34）")
  void openingDateEqualToEarliestTransactionIsAllowed() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actq" + suffix());
    Account a =
        createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100", LocalDate.of(2026, 12, 1));
    Category dining = expenseCategory(account.ledgerId());
    for (LocalDate date :
        List.of(
            LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 12, 10),
            LocalDate.of(2026, 12, 15),
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 26))) {
      record(account, "12.50", TransactionType.EXPENSE, date, a.getId(), dining.getId());
    }
    // 会话是拨动时钟之后才建的，过期时间从“现在”算
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount renewed = testAccounts.newSession(account);

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            renewed.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-12-05"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, AccountResponse.class).openingDate())
        .isEqualTo(LocalDate.of(2026, 12, 5));
  }

  @Test
  @DisplayName("编辑时期初日期晚于今天：422 ACT_OPENING_DATE_IN_FUTURE（ACT-I35）")
  void updateWithOpeningDateAfterTodayIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("acth" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                "工资卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-12-28"));

    http.assertError(response, 422, "ACT_OPENING_DATE_IN_FUTURE");
  }

  @Test
  @DisplayName("编辑时改成别的账户的名称：422 ACT_NAME_DUPLICATE，账户没有变（ACT-I36）")
  void updateToDuplicateNameIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actr" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    Account b = createAccount(account, "奖金卡", AccountType.CASH, "0");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(
                "name",
                b.getName(),
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    http.assertError(response, 422, "ACT_NAME_DUPLICATE");
    assertThat(getAccount(account, a.getId()).name()).isEqualTo("工资卡");
  }

  @Test
  @DisplayName("已归档的账户改名称和图标：200，状态仍是 ARCHIVED（ACT-I37）")
  void archivedAccountUpdatesNameAndIcon() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actn" + suffix());
    Account d = createArchivedAccount(account, "旧卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), d.getId()),
            account.token(),
            Map.of(
                "name",
                "新卡",
                "type",
                "DEBIT_CARD",
                "currency",
                "CNY",
                "icon",
                "wallet",
                "sortOrder",
                0,
                "openingBalance",
                "100",
                "openingDate",
                "2026-01-01"));

    assertThat(response.statusCode()).isEqualTo(200);
    AccountResponse body = http.read(response, AccountResponse.class);
    assertThat(body.name()).isEqualTo("新卡");
    assertThat(body.icon()).isEqualTo("wallet");
    assertThat(body.status()).isEqualTo(AccountStatus.ARCHIVED);
  }

  @Test
  @DisplayName("已归档的账户改期初：422 ACT_ARCHIVED，期初余额没有变（ACT-I37a）")
  void archivedAccountOpeningChangeIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acto" + suffix());
    Account d = createArchivedAccount(account, "旧卡", AccountType.CASH, "100");

    HttpResponse<String> response =
        http.putJson(
            accountPath(account.ledgerId(), d.getId()),
            account.token(),
            Map.of(
                "name",
                "旧卡",
                "type",
                "CASH",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "300",
                "openingDate",
                "2026-01-01"));

    http.assertError(response, 422, "ACT_ARCHIVED");
    AccountListResponse list = listAccounts(account, true);
    assertThat(list.items())
        .extracting(AccountResponse::openingBalance)
        .singleElement()
        .satisfies(amount -> assertThat(amount).isEqualByComparingTo("100"));
  }

  @Test
  @DisplayName("编辑时金额类的字段超出列的精度：422 VALIDATION_FAILED、明细 DIGITS，账户没有变（ACT-I51）")
  void updateWithOverPrecisionAmountsIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    List<Map<String, Object>> bodies = new ArrayList<>();
    List<String> fields = new ArrayList<>();
    // opening_balance、credit_limit 是 numeric(19,4)：整数部分最多 15 位、小数部分最多 4 位
    bodies.add(
        Map.of(
            "name", "工资卡",
            "type", "DEBIT_CARD",
            "currency", "CNY",
            "sortOrder", 0,
            "openingBalance", "1234567890123456",
            "openingDate", "2026-01-01"));
    fields.add("openingBalance");
    bodies.add(
        Map.of(
            "name", "招行",
            "type", "CREDIT_CARD",
            "currency", "CNY",
            "sortOrder", 0,
            "openingBalance", "0",
            "openingDate", "2026-01-01",
            "creditLimit", "10000.00001",
            "statementDay", 5,
            "dueDay", 25));
    fields.add("creditLimit");
    // min_payment_ratio 是 numeric(9,6)：小数部分最多 6 位（整数位归值域的约束管）
    bodies.add(
        Map.of(
            "name", "招行",
            "type", "CREDIT_CARD",
            "currency", "CNY",
            "sortOrder", 0,
            "openingBalance", "0",
            "openingDate", "2026-01-01",
            "creditLimit", "10000",
            "statementDay", 5,
            "dueDay", 25,
            "minPaymentRatio", "0.1234567"));
    fields.add("minPaymentRatio");

    for (int i = 0; i < bodies.size(); i++) {
      HttpResponse<String> response =
          http.putJson(accountPath(account.ledgerId(), a.getId()), account.token(), bodies.get(i));
      ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
      assertThat(body.details()).as("第 %d 行", i + 1).hasSize(1);
      assertThat(body.details().get(0).field()).as("第 %d 行", i + 1).isEqualTo(fields.get(i));
      assertThat(body.details().get(0).code()).as("第 %d 行", i + 1).isEqualTo("DIGITS");
    }
    // 被拒的三次都没有改到账户：期初余额、条款都是原值
    AccountResponse unchanged = getAccount(account, a.getId());
    assertThat(unchanged.name()).isEqualTo("工资卡");
    assertThat(unchanged.openingBalance()).isEqualByComparingTo("100");
    assertThat(unchanged.creditLimit()).isNull();
  }

  @Test
  @DisplayName("跨站的编辑和同源但不是 JSON 的编辑都是 403，账户没有变（ACT-I38）")
  void crossSiteOrNonJsonUpdateIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acts" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    String body =
        "{\"name\":\"改掉\",\"type\":\"DEBIT_CARD\",\"currency\":\"CNY\",\"sortOrder\":0,"
            + "\"openingBalance\":\"100\",\"openingDate\":\"2026-01-01\"}";

    HttpResponse<String> crossSite =
        http.putRaw(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            body,
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
    HttpResponse<String> nonJson =
        http.putRaw(
            accountPath(account.ledgerId(), a.getId()),
            account.token(),
            body,
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    http.assertError(crossSite, 403, "FORBIDDEN");
    http.assertError(nonJson, 403, "FORBIDDEN");
    assertThat(getAccount(account, a.getId()).name()).isEqualTo("工资卡");
  }

  // ---------------------------------------------------------------- 2.5 archive 和 unarchive

  @Test
  @DisplayName("没有登录时归档和取消归档都是 401（ACT-I39）")
  void archiveActionsRequireLogin() throws Exception {
    HttpResponse<String> archived =
        http.postNoBody(archivePath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of());
    HttpResponse<String> unarchived =
        http.postNoBody(unarchivePath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of());

    http.assertError(archived, 401, "UNAUTHORIZED");
    http.assertError(unarchived, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，归档和取消归档都是 403、ACC_PASSWORD_CHANGE_REQUIRED（ACT-I40）")
  void mustChangePasswordBlocksArchiveActions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actp" + suffix(), true);
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> archived =
        http.postNoBody(archivePath(account.ledgerId(), a.getId()), account.token(), Map.of());
    HttpResponse<String> unarchived =
        http.postNoBody(unarchivePath(account.ledgerId(), a.getId()), account.token(), Map.of());

    http.assertError(archived, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    http.assertError(unarchived, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("归档别人的账户：403，正文只有四个字段，状态没有变（ACT-I41）")
  void archiveInOthersLedgerIs403() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    Account a = createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> archived =
        http.postNoBody(archivePath(li.ledgerId(), a.getId()), zhang.token(), Map.of());
    HttpResponse<String> unarchived =
        http.postNoBody(unarchivePath(li.ledgerId(), a.getId()), zhang.token(), Map.of());

    http.assertError(archived, 403, "FORBIDDEN");
    http.assertError(unarchived, 403, "FORBIDDEN");
    assertThat(http.bodyKeys(archived))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(getAccount(li, a.getId()).status()).isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  @DisplayName("归档后账户从默认列表消失、余额仍计入合计、详情还能看（ACT-I42；流水的那一句到 Task 6 再补）")
  void archiveHidesFromDefaultListButKeepsBalanceInTotals() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actm" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "500");
    record(account, "30", TransactionType.EXPENSE, LocalDate.of(2026, 12, 10), a.getId(), null);

    HttpResponse<String> archived =
        http.postNoBody(archivePath(account.ledgerId(), a.getId()), account.token(), Map.of());

    assertThat(archived.statusCode()).isEqualTo(204);
    assertThat(archived.body()).isEmpty();
    assertThat(listAccounts(account, false).items()).isEmpty();
    AccountListResponse withArchived = listAccounts(account, true);
    assertThat(withArchived.items()).hasSize(1);
    assertThat(withArchived.items().get(0).status()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(withArchived.items().get(0).balance()).isEqualByComparingTo("470");
    assertThat(withArchived.totals().cashBalance()).isEqualByComparingTo("470");
    assertThat(getAccount(account, a.getId()).status()).isEqualTo(AccountStatus.ARCHIVED);
    // GET /transactions?accountId={A} 仍返回那一笔支出：这一句到 Task 6 再补
  }

  @Test
  @DisplayName("欠款不为 0 的信用卡不能归档：422 ACT_CREDIT_OUTSTANDING（ACT-I43）")
  void creditCardWithOutstandingCannotArchive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actc" + suffix());
    Account c =
        createAccount(
            account,
            "招行",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "200");

    HttpResponse<String> response =
        http.postNoBody(archivePath(account.ledgerId(), c.getId()), account.token(), Map.of());

    http.assertError(response, 422, "ACT_CREDIT_OUTSTANDING");
    assertThat(getAccount(account, c.getId()).status()).isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  @DisplayName("把信用卡的期初欠款改成 0 之后可以归档（ACT-I44）")
  void creditCardWithZeroOutstandingArchives() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("actz" + suffix());
    Account c =
        createAccount(
            account,
            "招行",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "200");
    HttpResponse<String> cleared =
        http.putJson(
            accountPath(account.ledgerId(), c.getId()),
            account.token(),
            Map.of(
                "name",
                "招行",
                "type",
                "CREDIT_CARD",
                "currency",
                "CNY",
                "sortOrder",
                0,
                "openingBalance",
                "0",
                "openingDate",
                "2026-01-01",
                "creditLimit",
                "10000",
                "statementDay",
                5,
                "dueDay",
                25));
    assertThat(cleared.statusCode()).isEqualTo(200);

    HttpResponse<String> response =
        http.postNoBody(archivePath(account.ledgerId(), c.getId()), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(getAccount(account, c.getId()).status()).isEqualTo(AccountStatus.ARCHIVED);
  }

  @Test
  @DisplayName("已经归档的账户再归档一次：204，状态不变（ACT-I45）")
  void archivingArchivedAccountIsIdempotent() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("acti" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");
    assertThat(
            http.postNoBody(archivePath(account.ledgerId(), a.getId()), account.token(), Map.of())
                .statusCode())
        .isEqualTo(204);

    HttpResponse<String> again =
        http.postNoBody(archivePath(account.ledgerId(), a.getId()), account.token(), Map.of());

    assertThat(again.statusCode()).isEqualTo(204);
    assertThat(getAccount(account, a.getId()).status()).isEqualTo(AccountStatus.ARCHIVED);
  }

  @Test
  @DisplayName("取消归档后账户回到默认列表，状态是 ACTIVE（ACT-I46）")
  void unarchiveRestoresAccount() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actu" + suffix());
    Account a = createArchivedAccount(account, "旧卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.postNoBody(unarchivePath(account.ledgerId(), a.getId()), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    AccountListResponse list = listAccounts(account, false);
    assertThat(list.items()).extracting(AccountResponse::id).containsExactly(a.getId());
    assertThat(list.items().get(0).status()).isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  @DisplayName("取消归档正常的账户：204，状态仍是 ACTIVE（ACT-I47）")
  void unarchiveActiveAccountKeepsActive() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actn" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> response =
        http.postNoBody(unarchivePath(account.ledgerId(), a.getId()), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(getAccount(account, a.getId()).status()).isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  @DisplayName("归档/取消归档不在路径里的账本（别的账本的、不存在的）：404（ACT-I48）")
  void archiveOutsideLedgerOrMissingIs404() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("actz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("actl" + suffix());
    Account a = createAccount(li, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> inWrongLedger =
        http.postNoBody(archivePath(zhang.ledgerId(), a.getId()), zhang.token(), Map.of());
    HttpResponse<String> missing =
        http.postNoBody(
            unarchivePath(zhang.ledgerId(), UUID.randomUUID()), zhang.token(), Map.of());

    http.assertError(inWrongLedger, 404, "NOT_FOUND");
    http.assertError(missing, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("跨站的归档和取消归档都是 403，状态没有变（ACT-I49）")
  void crossSiteArchiveAndUnarchiveAreRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("actx" + suffix());
    Account a = createAccount(account, "工资卡", AccountType.DEBIT_CARD, "100");

    HttpResponse<String> archived =
        http.postNoBody(
            archivePath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
    HttpResponse<String> unarchived =
        http.postNoBody(
            unarchivePath(account.ledgerId(), a.getId()),
            account.token(),
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));

    http.assertError(archived, 403, "FORBIDDEN");
    http.assertError(unarchived, 403, "FORBIDDEN");
    assertThat(getAccount(account, a.getId()).status()).isEqualTo(AccountStatus.ACTIVE);
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 在自己的账本里造一个账户（不经接口），期初日期用安全的一月一号。 */
  private Account createAccount(
      TestAccounts.TestAccount owner, String name, AccountType type, String openingBalance) {
    return testAccounts.createAccount(
        owner.ledgerId(), owner.userId(), name, type, null, openingBalance, OPENING_JAN_1);
  }

  /** 同上，但期初日期照参数传（日期相关的用例用）。 */
  private Account createAccount(
      TestAccounts.TestAccount owner,
      String name,
      AccountType type,
      String openingBalance,
      LocalDate openingDate) {
    return testAccounts.createAccount(
        owner.ledgerId(), owner.userId(), name, type, null, openingBalance, openingDate);
  }

  /** 造一个信用卡账户。 */
  private Account createAccount(
      TestAccounts.TestAccount owner,
      String name,
      AccountType type,
      CreditTerms terms,
      String openingBalance) {
    return testAccounts.createAccount(
        owner.ledgerId(), owner.userId(), name, type, terms, openingBalance, OPENING_JAN_1);
  }

  /** 造一个已归档的账户。 */
  private Account createArchivedAccount(
      TestAccounts.TestAccount owner, String name, AccountType type, String openingBalance) {
    return testAccounts.createArchivedAccount(
        owner.ledgerId(), owner.userId(), name, type, null, openingBalance, OPENING_JAN_1);
  }

  /** 记一笔收入或支出（不经接口）：金额人民币、汇率 1、分类取账本里第一个匹配类型的预置分类。 */
  private void record(
      TestAccounts.TestAccount owner,
      String amount,
      TransactionType type,
      LocalDate date,
      UUID accountId,
      UUID categoryId) {
    UUID resolvedCategory =
        categoryId != null
            ? categoryId
            : firstCategory(
                owner.ledgerId(),
                type == TransactionType.INCOME ? CategoryType.INCOME : CategoryType.EXPENSE);
    transactionRepository.save(
        Transaction.record(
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
            resolvedCategory,
            false,
            null,
            null,
            owner.userId(),
            Instant.now(clock)));
  }

  /** 记一笔转账（不经接口）。 */
  private void transfer(
      TestAccounts.TestAccount owner, String amount, LocalDate date, UUID from, UUID to) {
    transactionRepository.save(
        Transaction.transfer(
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
            from,
            to,
            null,
            null,
            owner.userId(),
            Instant.now(clock)));
  }

  /** 把账户上记的支出都逻辑删除（ACT-I31 用：删除但没清除的交易仍算“有交易”）。 */
  private void deleteOnlyExpense(TestAccounts.TestAccount owner, UUID accountId) {
    for (Transaction transaction :
        transactionRepository
            .search(
                owner.ledgerId(),
                TransactionFilter.of(
                    List.of(accountId),
                    List.of(),
                    List.of(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null),
                0,
                50)
            .items()) {
      if (transaction.getType() == TransactionType.EXPENSE && !transaction.isDeleted()) {
        transaction.delete(Instant.now(clock), owner.userId());
        transactionRepository.save(transaction);
      }
    }
  }

  /** 账本里第一个给定类型的预置分类（按类型、排序，餐饮是第一个支出分类）。 */
  private Category expenseCategory(UUID ledgerId) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getType() == CategoryType.EXPENSE)
        .findFirst()
        .orElseThrow();
  }

  private UUID firstCategory(UUID ledgerId, CategoryType type) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getType() == type)
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 响应的正文解析成 Map（BAL-I05 的 201 分支按字符串断言金额的写法）。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }

  /** 账本在 accounts 表里的行数（ACT-I10、I19 的“没有多出来的行”）。 */
  private int accountRows(UUID ledgerId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM accounts WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    return count == null ? 0 : count;
  }

  /** 读账户的详情并断言是 200。 */
  private AccountResponse getAccount(TestAccounts.TestAccount owner, UUID accountId)
      throws Exception {
    HttpResponse<String> response =
        http.get(accountPath(owner.ledgerId(), accountId), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, AccountResponse.class);
  }

  /** 读账户的列表并断言是 200。 */
  private AccountListResponse listAccounts(TestAccounts.TestAccount owner, boolean includeArchived)
      throws Exception {
    HttpResponse<String> response =
        http.get(
            accountsPath(owner.ledgerId()) + (includeArchived ? "?includeArchived=true" : ""),
            owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, AccountListResponse.class);
  }

  private String accountsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/accounts";
  }

  private String accountPath(UUID ledgerId, UUID accountId) {
    return accountsPath(ledgerId) + "/" + accountId;
  }

  private String archivePath(UUID ledgerId, UUID accountId) {
    return accountPath(ledgerId, accountId) + "/archive";
  }

  private String unarchivePath(UUID ledgerId, UUID accountId) {
    return accountPath(ledgerId, accountId) + "/unarchive";
  }
}
