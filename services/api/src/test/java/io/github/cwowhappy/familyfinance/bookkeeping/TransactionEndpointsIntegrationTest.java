package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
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
 * 交易的五个接口在整条主过滤链上的行为。用例是 TXN-I01 到 TXN-I50（没有 I10；含 I09a、I14a、I46a）、TXN-I59 到 I64， 另补 ACT-I42 里
 * {@code GET /transactions?accountId=} 的断言，见 test-cases/记账.md 第 2 节。
 *
 * <p>TXN-I14、I14a、I17、I23 里和参数有关的行在 {@code TransactionControllerValidationTest}（独立环境的
 * MockMvc），这里不重复。 账户用 {@link TestAccounts#createAccount} 造，预置数据里的交易用 {@link
 * TestAccounts#recordExpense} 等辅助方法造 （过一遍领域服务，不经接口）， 记账本身走接口。和日期有关的用例把“今天”拨到 2026-12-27（{@code
 * TestClock} 先拨再造账号， 会话的过期时间从造会话那一刻的时钟算）。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  /** 账户造数用的期初日期：用例里 A、B 的期初日期（test-cases/记账.md 的说明）。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void resetClockAndCleanUp() {
    // 记一笔的幂等键行落在共享的测试库里，created_at 是拨动时钟的时刻（会早于别的用例按真实时间算的阈值）， 用完清掉自己的行
    jdbcTemplate.update(
        "DELETE FROM idempotency_keys WHERE user_id IN (SELECT id FROM users WHERE username LIKE 'txn%')");
    TestClock.reset();
  }

  // ---------------------------------------------------------------- 2.1 GET /transactions

  @Test
  @DisplayName("没有登录时流水列表是 401（TXN-I01）")
  void listRequiresLogin() throws Exception {
    HttpResponse<String> response = get(txPath(UUID.randomUUID()), null);

    assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，流水列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I02）")
  void mustChangePasswordBlocksList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnp" + suffix(), true);

    HttpResponse<String> response = get(txPath(account.ledgerId()), account.token());

    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：403，正文只有统一的四个字段，没有任何交易的数据（TXN-I03）")
  void othersLedgerListIs403WithoutData() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account a = createCash(li, "现金A", "100");
    recordExpense(li, "12.50", a.getId(), "餐饮", LocalDate.of(2026, 12, 26));

    HttpResponse<String> response = get(txPath(li.ledgerId()), zhang.token());

    ErrorResponse body = assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    assertThat(bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(listTransactions(li, null).total()).isEqualTo(1);
  }

  @Test
  @DisplayName("不存在的账本和别人的账本看起来一样：403、状态码和错误码相同（TXN-I04）")
  void unknownLedgerListLooksLikeOthersLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());

    HttpResponse<String> forOthers = get(txPath(li.ledgerId()), zhang.token());
    HttpResponse<String> forUnknown = get(txPath(UUID.randomUUID()), zhang.token());

    ErrorResponse othersBody = assertError(forOthers, 403, "FORBIDDEN");
    ErrorResponse unknownBody = assertError(forUnknown, 403, "FORBIDDEN");
    assertThat(unknownBody.code()).isEqualTo(othersBody.code());
    assertThat(unknownBody.message()).isEqualTo(othersBody.message());
    assertThat(unknownBody.details()).isEqualTo(othersBody.details());
  }

  @Test
  @DisplayName("没有交易时列表是空的：page 1、pageSize 20、total 0（TXN-I05）")
  void emptyListHasZeroTotal() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txne" + suffix());

    TransactionListResponse body = listTransactions(account, null);

    assertThat(body.items()).isEmpty();
    assertThat(body.page()).isEqualTo(1);
    assertThat(body.pageSize()).isEqualTo(20);
    assertThat(body.total()).isZero();
  }

  @Test
  @DisplayName("列表按交易日期倒序、记账时间倒序排，带账户名和分类名，已删除的不在内（TXN-I06）")
  void listOrdersByDateThenCreatedAtAndCarriesNames() throws Exception {
    // 先拨时钟再造账号（会话的过期时间从造会话那一刻算），各笔交易的记账时间错开
    TestClock.set(Instant.parse("2026-12-20T12:00:00Z"));
    TestAccounts.TestAccount account = testAccounts.create("txno" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    UUID salary = categoryId(account.ledgerId(), "工资收入");
    UUID transport = categoryId(account.ledgerId(), "交通");
    TransactionResponse lunch =
        read(
            postTransaction(
                account, expenseBody(a.getId(), dining, "12.50", "2026-12-20"), idempotencyKey()),
            TransactionResponse.class);
    TestClock.set(Instant.parse("2026-12-20T18:00:00Z"));
    TransactionResponse move =
        read(
            postTransaction(
                account,
                transferBody(a.getId(), b.getId(), "100", "2026-12-20", "搬家"),
                idempotencyKey()),
            TransactionResponse.class);
    TestClock.set(Instant.parse("2026-12-25T08:00:00Z"));
    TransactionResponse salaryIncome =
        read(
            postTransaction(
                account, incomeBody(a.getId(), salary, "500", "2026-12-25"), idempotencyKey()),
            TransactionResponse.class);
    deleteTransaction(account, account.ledgerId(), salaryIncome.id());
    TestClock.set(Instant.parse("2026-12-26T10:00:00Z"));
    TransactionResponse bus =
        read(
            postTransaction(
                account, expenseBody(b.getId(), transport, "8", "2026-12-26"), idempotencyKey()),
            TransactionResponse.class);

    TransactionListResponse body = listTransactions(account, null);

    assertThat(body.total()).isEqualTo(3);
    // 交易日期倒序（12-26 在前），同一天按记账时间倒序（转账 18 点在支出 12 点之前）
    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .containsExactly(bus.id(), move.id(), lunch.id());
    TransactionResponse first = body.items().get(0);
    assertThat(first.accountName()).isEqualTo("储蓄卡B");
    assertThat(first.categoryName()).isEqualTo("交通");
    TransactionResponse transferItem = body.items().get(1);
    assertThat(transferItem.accountName()).isEqualTo("现金A");
    assertThat(transferItem.toAccountName()).isEqualTo("储蓄卡B");
    assertThat(transferItem.categoryName()).isNull();
    assertThat(body.items().stream().noneMatch(item -> item.id().equals(salaryIncome.id())))
        .as("已删除的交易不在列表里")
        .isTrue();
  }

  @Test
  @DisplayName("分页：45 笔交易时第二页 20 项、每页 100 全给、第三页剩 5 项（TXN-I07）")
  void paginationReturnsRequestedPageSizes() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txng" + suffix());
    // 期初日期在最早的交易之前：45 笔日期各不相同（11-12 到 12-26）
    Account a =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金A",
            AccountType.CASH,
            null,
            "10000",
            LocalDate.of(2026, 11, 1));
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    for (int i = 0; i < 45; i++) {
      LocalDate date = LocalDate.of(2026, 12, 26).minusDays(i);
      testAccounts.recordExpense(
          account.ledgerId(), account.userId(), a.getId(), dining, "1", date);
    }

    TransactionListResponse pageTwo = listTransactions(account, null, "?page=2&pageSize=20");
    TransactionListResponse pageSizeHundred =
        listTransactions(account, null, "?page=1&pageSize=100");
    TransactionListResponse pageThree = listTransactions(account, null, "?page=3&pageSize=20");

    assertThat(pageTwo.items()).hasSize(20);
    assertThat(pageTwo.page()).isEqualTo(2);
    assertThat(pageTwo.total()).isEqualTo(45);
    assertThat(pageSizeHundred.items()).hasSize(45);
    assertThat(pageThree.items()).hasSize(5);
    assertThat(pageThree.total()).isEqualTo(45);
  }

  @Test
  @DisplayName("page 和 pageSize 的约束不满足时 422 VALIDATION_FAILED，field 是参数名（TXN-I08）")
  void invalidPaginationIsValidationFailed() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txni" + suffix());

    HttpResponse<String> pageZero = get(txPath(account.ledgerId()) + "?page=0", account.token());
    HttpResponse<String> pageSizeTooBig =
        get(txPath(account.ledgerId()) + "?pageSize=101", account.token());
    HttpResponse<String> pageNotANumber =
        get(txPath(account.ledgerId()) + "?page=abc", account.token());

    ErrorResponse zero = assertError(pageZero, 422, "VALIDATION_FAILED");
    assertThat(zero.details()).extracting(ErrorDetail::field).containsExactly("page");
    ErrorResponse tooBig = assertError(pageSizeTooBig, 422, "VALIDATION_FAILED");
    assertThat(tooBig.details()).extracting(ErrorDetail::field).containsExactly("pageSize");
    ErrorResponse notANumber = assertError(pageNotANumber, 422, "VALIDATION_FAILED");
    assertThat(notANumber.details()).extracting(ErrorDetail::field).containsExactly("page");
  }

  @Test
  @DisplayName("带 accountId 的列表：转出和转入都算（TXN-I09）")
  void listByAccountIncludesBothSidesOfTransfers() throws Exception {
    // 先拨时钟再造账号，三笔的记账时间错开：支出 12 点、转账 18 点、最后一笔 12-26
    TestClock.set(Instant.parse("2026-12-20T12:00:00Z"));
    TestAccounts.TestAccount account = testAccounts.create("txnj" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    UUID transport = categoryId(account.ledgerId(), "交通");
    TransactionResponse lunch =
        read(
            postTransaction(
                account, expenseBody(a.getId(), dining, "12.50", "2026-12-20"), idempotencyKey()),
            TransactionResponse.class);
    TestClock.set(Instant.parse("2026-12-20T18:00:00Z"));
    TransactionResponse move =
        read(
            postTransaction(
                account,
                transferBody(a.getId(), b.getId(), "100", "2026-12-20", null),
                idempotencyKey()),
            TransactionResponse.class);
    TestClock.set(Instant.parse("2026-12-26T10:00:00Z"));
    TransactionResponse bus =
        read(
            postTransaction(
                account, expenseBody(b.getId(), transport, "8", "2026-12-26"), idempotencyKey()),
            TransactionResponse.class);

    TransactionListResponse forA = listTransactions(account, a.getId());
    TransactionListResponse forB = listTransactions(account, b.getId());

    assertThat(forA.items())
        .extracting(TransactionResponse::id)
        .containsExactly(move.id(), lunch.id());
    assertThat(forB.items())
        .extracting(TransactionResponse::id)
        .containsExactly(bus.id(), move.id());
  }

  @Test
  @DisplayName("本金往来的收入带 isPrincipalFlow 和 principalAmount，其余是假和 null（TXN-I09a）")
  void principalFlowIncomeCarriesPrincipalAmount() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnp" + suffix());
    Account a = createCash(account, "现金A", "0");
    Account b = createCash(account, "储蓄卡B", "0");
    UUID loan = categoryId(account.ledgerId(), "收回借款");
    UUID salary = categoryId(account.ledgerId(), "工资收入");
    TransactionResponse principal =
        read(
            postTransaction(
                account, incomeBody(a.getId(), loan, "200", "2026-12-26"), idempotencyKey()),
            TransactionResponse.class);
    TransactionResponse salaryIncome =
        read(
            postTransaction(
                account, incomeBody(a.getId(), salary, "500", "2026-12-26"), idempotencyKey()),
            TransactionResponse.class);
    TransactionResponse move =
        read(
            postTransaction(
                account,
                transferBody(a.getId(), b.getId(), "60", "2026-12-26", null),
                idempotencyKey()),
            TransactionResponse.class);

    TransactionListResponse body = listTransactions(account, null);

    assertThat(body.items())
        .extracting(TransactionResponse::id)
        .contains(principal.id(), salaryIncome.id(), move.id());
    assertThat(item(body, principal.id()).isPrincipalFlow()).isTrue();
    assertThat(item(body, principal.id()).principalAmount()).isEqualByComparingTo("200");
    assertThat(item(body, salaryIncome.id()).isPrincipalFlow()).isFalse();
    assertThat(item(body, salaryIncome.id()).principalAmount()).isNull();
    assertThat(item(body, move.id()).isPrincipalFlow()).isFalse();
    assertThat(item(body, move.id()).principalAmount()).isNull();
  }

  // ---------------------------------------------------------------- 2.2 POST /transactions：记一笔

  @Test
  @DisplayName("没有登录时记一笔是 401（TXN-I11）")
  void recordRequiresLogin() throws Exception {
    HttpResponse<String> response =
        post(
            txPath(UUID.randomUUID()),
            null,
            expenseBody(UUID.randomUUID(), UUID.randomUUID(), "1", "2026-12-26"),
            Map.of(
                HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", idempotencyKey()));

    assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，记一笔是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I12）")
  void mustChangePasswordBlocksRecord() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnp" + suffix(), true);
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
            idempotencyKey());

    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    assertThat(transactionRows(account.ledgerId())).isZero();
  }

  @Test
  @DisplayName("在别人的账本里记账：403，正文只有四个字段，Q 里没有多出来的交易（TXN-I13）")
  void recordInOthersLedgerIs403() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account aInQ = createCash(li, "现金A", "100");
    String body = expenseBody(aInQ.getId(), categoryId(li.ledgerId(), "餐饮"), "12.50", "2026-12-26");

    HttpResponse<String> response =
        post(
            txPath(li.ledgerId()),
            zhang.token(),
            body,
            Map.of(
                HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", idempotencyKey()));

    ErrorResponse error = assertError(response, 403, "FORBIDDEN");
    assertThat(error.message()).isEqualTo("没有权限做这个操作");
    assertThat(bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(transactionRows(li.ledgerId())).isZero();
  }

  @Test
  @DisplayName(
      "没有 Idempotency-Key：422 VALIDATION_FAILED，明细恰好一项 Idempotency-Key/REQUIRED，没有落库（TXN-I14）")
  void recordWithoutIdempotencyKeyIsValidationFailed() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnk" + suffix());
    Account a = createCash(account, "现金A", "100");
    HttpResponse<String> response =
        post(
            txPath(account.ledgerId()),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    ErrorResponse body = assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details()).hasSize(1);
    assertThat(body.details().get(0).field()).isEqualTo("Idempotency-Key");
    assertThat(body.details().get(0).code()).isEqualTo("REQUIRED");
    assertThat(totalTransactions(account)).isZero();
  }

  @Test
  @DisplayName("幂等键不是 UUID：422 VALIDATION_FAILED，明细恰好一项 Idempotency-Key/INVALID_FORMAT（TXN-I14a）")
  void recordWithNonUuidKeyIsInvalidFormat() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnl" + suffix());
    Account a = createCash(account, "现金A", "100");
    // "1-1-1-1-1" 和 35 个字符的写法 UUID.fromString 接受，严格的判断按固定位置和段长拦
    List<String> invalidKeys =
        List.of(
            "not-a-uuid",
            "1-1-1-1-1",
            "0000000-0000-0000-0000-00000000000",
            "123e4567-e89b-42d3-a456-42661417400");

    for (String key : invalidKeys) {
      HttpResponse<String> response =
          postTransaction(
              account,
              expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
              key);

      ErrorResponse body = assertError(response, 422, "VALIDATION_FAILED");
      assertThat(body.details()).hasSize(1);
      assertThat(body.details().get(0).field()).isEqualTo("Idempotency-Key");
      assertThat(body.details().get(0).code()).isEqualTo("INVALID_FORMAT");
    }
    assertThat(transactionRows(account.ledgerId())).isZero();
  }

  @Test
  @DisplayName("记一笔支出：201 和完整的交易对象，余额同步减少（TXN-I15）")
  void recordExpenseReturnsTransactionAndUpdatesBalance() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txna" + suffix());
    Account a = createCash(account, "现金A", "100");
    UUID dining = categoryId(account.ledgerId(), "餐饮");

    HttpResponse<String> response =
        postTransaction(
            account, expenseBody(a.getId(), dining, "12.50", "2026-12-26"), idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.id()).isNotNull();
    assertThat(body.ledgerId()).isEqualTo(account.ledgerId());
    assertThat(body.type()).isEqualTo(TransactionType.EXPENSE);
    assertThat(body.amount()).isEqualByComparingTo("12.50");
    assertThat(body.currency()).isEqualTo("CNY");
    assertThat(body.exchangeRate()).isEqualByComparingTo("1");
    assertThat(body.baseAmount()).isEqualByComparingTo("12.50");
    assertThat(body.principalAmount()).isNull();
    assertThat(body.transactionDate()).isEqualTo(LocalDate.of(2026, 12, 26));
    assertThat(body.accountId()).isEqualTo(a.getId());
    assertThat(body.accountName()).isEqualTo("现金A");
    assertThat(body.toAccountId()).isNull();
    assertThat(body.toAccountName()).isNull();
    assertThat(body.categoryId()).isEqualTo(dining);
    assertThat(body.categoryName()).isEqualTo("餐饮");
    assertThat(body.isPrincipalFlow()).isFalse();
    assertThat(body.source()).isEqualTo(TransactionSource.MANUAL);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("87.50");
  }

  @Test
  @DisplayName("记一笔本金往来的收入：principalAmount 是金额，余额增加（TXN-I16）")
  void recordPrincipalIncomeCarriesPrincipalAmount() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnb" + suffix());
    Account a = createCash(account, "现金A", "100");
    UUID loan = categoryId(account.ledgerId(), "收回借款");

    HttpResponse<String> response =
        postTransaction(
            account, incomeBody(a.getId(), loan, "500", "2026-12-26"), idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.type()).isEqualTo(TransactionType.INCOME);
    assertThat(body.principalAmount()).isEqualByComparingTo("500");
    assertThat(body.isPrincipalFlow()).isTrue();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("600");
  }

  @Test
  @DisplayName("金额不是正数、备注超长、缺交易日期：422 VALIDATION_FAILED，明细写明字段和约束名（TXN-I17）")
  void invalidAmountsAndNotesAreValidationFailed() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnc" + suffix());
    Account a = createCash(account, "现金A", "100");
    UUID dining = categoryId(account.ledgerId(), "餐饮");

    LinkedHashMap<String, Object> zero = new LinkedHashMap<>();
    zero.put("type", "EXPENSE");
    zero.put("amount", "0");
    zero.put("accountId", a.getId());
    zero.put("categoryId", dining);
    zero.put("transactionDate", "2026-12-26");
    LinkedHashMap<String, Object> negative = new LinkedHashMap<>(zero);
    negative.put("amount", "-5");
    LinkedHashMap<String, Object> longNote = new LinkedHashMap<>(zero);
    longNote.put("amount", "12.50");
    longNote.put("note", "字".repeat(201));
    LinkedHashMap<String, Object> noDate = new LinkedHashMap<>();
    noDate.put("type", "EXPENSE");
    noDate.put("amount", "12.50");
    noDate.put("accountId", a.getId());
    noDate.put("categoryId", dining);

    ErrorResponse zeroResponse =
        assertError(
            postTransaction(account, json(zero), idempotencyKey()), 422, "VALIDATION_FAILED");
    ErrorResponse negativeResponse =
        assertError(
            postTransaction(account, json(negative), idempotencyKey()), 422, "VALIDATION_FAILED");
    ErrorResponse longNoteResponse =
        assertError(
            postTransaction(account, json(longNote), idempotencyKey()), 422, "VALIDATION_FAILED");
    ErrorResponse noDateResponse =
        assertError(
            postTransaction(account, json(noDate), idempotencyKey()), 422, "VALIDATION_FAILED");

    assertThat(zeroResponse.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("amount", "POSITIVE"));
    assertThat(negativeResponse.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("amount", "POSITIVE"));
    assertThat(longNoteResponse.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("note", "SIZE"));
    assertThat(noDateResponse.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("transactionDate", "NOT_NULL"));
    assertThat(totalTransactions(account)).isZero();
  }

  @Test
  @DisplayName("账户是信用卡、已归档、在别人的账本、不存在：都是 422 TXN_ACCOUNT_NOT_USABLE、同一句说明（TXN-I18）")
  void unusableAccountsAllShareTheSameMessage() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    Account credit =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "0",
            OPENING_DEC_1);
    Account archived =
        testAccounts.createArchivedAccount(
            account.ledgerId(), account.userId(), "旧卡", AccountType.CASH, null, "0", OPENING_DEC_1);
    Account inQ = createCash(li, "现金Q", "0");
    List<String> accountIds =
        List.of(
            credit.getId().toString(),
            archived.getId().toString(),
            inQ.getId().toString(),
            UUID.randomUUID().toString());

    List<String> messages = new ArrayList<>();
    for (String accountId : accountIds) {
      LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
      bodyMap.put("type", "EXPENSE");
      bodyMap.put("amount", "12.50");
      bodyMap.put("accountId", accountId);
      bodyMap.put("categoryId", dining.toString());
      bodyMap.put("transactionDate", "2026-12-26");
      HttpResponse<String> response = postTransaction(account, json(bodyMap), idempotencyKey());
      ErrorResponse error = assertError(response, 422, "TXN_ACCOUNT_NOT_USABLE");
      messages.add(error.message());
    }
    assertThat(Set.copyOf(messages)).hasSize(1);
    assertThat(totalTransactions(account)).isZero();
  }

  @Test
  @DisplayName(
      "分类类型不对、在别人的账本、不存在：422 TXN_CATEGORY_NOT_USABLE；缺分类是 VALIDATION_FAILED/REQUIRED（TXN-I19）")
  void unusableCategoriesAndMissingCategory() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnf" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account a = createCash(account, "现金A", "100");
    UUID salary = categoryId(account.ledgerId(), "工资收入");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    UUID diningInQ = categoryId(li.ledgerId(), "餐饮");
    List<String> categoryIds =
        List.of(salary.toString(), diningInQ.toString(), UUID.randomUUID().toString());

    for (String categoryId : categoryIds) {
      LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
      bodyMap.put("type", "EXPENSE");
      bodyMap.put("amount", "12.50");
      bodyMap.put("accountId", a.getId().toString());
      bodyMap.put("categoryId", categoryId);
      bodyMap.put("transactionDate", "2026-12-26");
      assertError(
          postTransaction(account, json(bodyMap), idempotencyKey()),
          422,
          "TXN_CATEGORY_NOT_USABLE");
    }
    // 收入选支出分类同样被拦
    LinkedHashMap<String, Object> incomeWithExpenseCategory = new LinkedHashMap<>();
    incomeWithExpenseCategory.put("type", "INCOME");
    incomeWithExpenseCategory.put("amount", "12.50");
    incomeWithExpenseCategory.put("accountId", a.getId().toString());
    incomeWithExpenseCategory.put("categoryId", dining.toString());
    incomeWithExpenseCategory.put("transactionDate", "2026-12-26");
    assertError(
        postTransaction(account, json(incomeWithExpenseCategory), idempotencyKey()),
        422,
        "TXN_CATEGORY_NOT_USABLE");
    // 支出不带分类：VALIDATION_FAILED，field 是 categoryId、code 是 REQUIRED
    LinkedHashMap<String, Object> noCategory = new LinkedHashMap<>();
    noCategory.put("type", "EXPENSE");
    noCategory.put("amount", "12.50");
    noCategory.put("accountId", a.getId().toString());
    noCategory.put("transactionDate", "2026-12-26");
    ErrorResponse missing =
        assertError(
            postTransaction(account, json(noCategory), idempotencyKey()), 422, "VALIDATION_FAILED");
    assertThat(missing.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("categoryId", "REQUIRED"));
    assertThat(totalTransactions(account)).isZero();
  }

  @Test
  @DisplayName("交易日期晚于今天：422 TXN_DATE_AFTER_TODAY（TXN-I20）")
  void dateAfterTodayIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnh" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-28"),
            idempotencyKey());

    assertError(response, 422, "TXN_DATE_AFTER_TODAY");
  }

  @Test
  @DisplayName("交易日期早于账户的期初日期：422 TXN_DATE_BEFORE_OPENING（TXN-I21）")
  void dateBeforeOpeningIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txni" + suffix());
    Account a =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金A",
            AccountType.CASH,
            null,
            "100",
            LocalDate.of(2026, 12, 10));

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-09"),
            idempotencyKey());

    assertError(response, 422, "TXN_DATE_BEFORE_OPENING");
  }

  @Test
  @DisplayName("金额的小数位超过币种的规定：422 TXN_AMOUNT_SCALE_EXCEEDED（TXN-I22）")
  void amountScaleExceededIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnk" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "1.005", "2026-12-26"),
            idempotencyKey());

    assertError(response, 422, "TXN_AMOUNT_SCALE_EXCEEDED");
  }

  @Test
  @DisplayName("金额整数部分 16 位（超出 amount 列的精度）：422 VALIDATION_FAILED、明细 DIGITS，没有记下交易（TXN-I63）")
  void amountWithSixteenIntegerDigitsIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnl" + suffix());
    Account a = createCash(account, "现金A", "100");
    LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
    bodyMap.put("type", "EXPENSE");
    bodyMap.put("amount", "1234567890123456");
    bodyMap.put("accountId", a.getId().toString());
    bodyMap.put("categoryId", categoryId(account.ledgerId(), "餐饮").toString());
    bodyMap.put("transactionDate", "2026-12-26");

    ErrorResponse body =
        assertError(
            postTransaction(account, json(bodyMap), idempotencyKey()), 422, "VALIDATION_FAILED");

    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("amount", "DIGITS"));
    assertThat(totalTransactions(account)).isZero();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("100");
  }

  @Test
  @DisplayName("小数 5 位但整数部分没超列：仍是领域服务的 TXN_AMOUNT_SCALE_EXCEEDED，不是 DIGITS（TXN-I64）")
  void amountOverCurrencyScaleStaysDomainCode() throws Exception {
    // @Digits 只限整数部分（fraction 不限）；小数位归领域服务按币种核（决策 12），TXN-I22 的码不能变成 DIGITS
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnm" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "10.00001", "2026-12-26"),
            idempotencyKey());

    assertError(response, 422, "TXN_AMOUNT_SCALE_EXCEEDED");
    assertThat(totalTransactions(account)).isZero();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("100");
  }

  @Test
  @DisplayName("转账缺转入账户：422 VALIDATION_FAILED，field 是 toAccountId、code 是 REQUIRED（TXN-I23）")
  void transferWithoutToAccountIsValidationFailed() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnm" + suffix());
    Account a = createCash(account, "现金A", "100");
    LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
    bodyMap.put("type", "TRANSFER");
    bodyMap.put("amount", "60");
    bodyMap.put("fromAccountId", a.getId().toString());
    bodyMap.put("transactionDate", "2026-12-26");

    ErrorResponse body =
        assertError(
            postTransaction(account, json(bodyMap), idempotencyKey()), 422, "VALIDATION_FAILED");

    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("toAccountId", "REQUIRED"));
    assertThat(totalTransactions(account)).isZero();
  }

  @Test
  @DisplayName("同一个键、同样的内容再提交：201、id 相同、total 不变、余额不再变（TXN-I24）")
  void sameKeySameBodyReturnsFirstResult() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnn" + suffix());
    Account a = createCash(account, "现金A", "100");
    String body =
        expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26");
    String key = idempotencyKey();
    HttpResponse<String> first = postTransaction(account, body, key);
    assertThat(first.statusCode()).isEqualTo(201);
    TransactionResponse firstBody = read(first, TransactionResponse.class);

    HttpResponse<String> second = postTransaction(account, body, key);

    assertThat(second.statusCode()).isEqualTo(201);
    // 存下的正文是 jsonb 读回来的文本，Controller 把 Content-Type 设成 application/json（返回 String 时 Spring 默认是
    // text/plain）
    assertThat(second.headers().firstValue(HttpHeaders.CONTENT_TYPE))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith("application/json"));
    TransactionResponse secondBody = read(second, TransactionResponse.class);
    assertThat(secondBody.id()).isEqualTo(firstBody.id());
    assertThat(listTransactions(account, null).total()).isEqualTo(1);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("87.50");
  }

  @Test
  @DisplayName("同一个键、内容不一样：409 IDEMPOTENCY_KEY_REUSED，没有多出来的交易（TXN-I25）")
  void sameKeyDifferentBodyIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txno" + suffix());
    Account a = createCash(account, "现金A", "100");
    String key = idempotencyKey();
    assertThat(
            postTransaction(
                    account,
                    expenseBody(
                        a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                    key)
                .statusCode())
        .isEqualTo(201);

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "20", "2026-12-26"),
            key);

    assertError(response, 409, "IDEMPOTENCY_KEY_REUSED");
    assertThat(listTransactions(account, null).total()).isEqualTo(1);
  }

  @Test
  @DisplayName("换一个键、同样的内容：201 新的 id，total 是 2（TXN-I26）")
  void newKeyRecordsAgain() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txna" + suffix());
    Account a = createCash(account, "现金A", "100");
    String body =
        expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26");
    assertThat(postTransaction(account, body, idempotencyKey()).statusCode()).isEqualTo(201);

    HttpResponse<String> response = postTransaction(account, body, idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(listTransactions(account, null).total()).isEqualTo(2);
  }

  @Test
  @DisplayName("幂等键按用户区分：li 在自己的账本里用同一个键照样 201（TXN-I27）")
  void idempotencyKeysArePerUser() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account aZhang = createCash(zhang, "现金A", "100");
    Account aLi = createCash(li, "现金A", "100");
    String sameKey = idempotencyKey();
    assertThat(
            postTransaction(
                    zhang,
                    expenseBody(
                        aZhang.getId(), categoryId(zhang.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                    sameKey)
                .statusCode())
        .isEqualTo(201);

    HttpResponse<String> response =
        postTransaction(
            li,
            expenseBody(aLi.getId(), categoryId(li.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
            sameKey);

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(totalTransactions(li)).isEqualTo(1);
  }

  @Test
  @DisplayName("业务失败时键没有被占住：改正之后用同一个键能重试（TXN-I28）")
  void failedBusinessReleasesTheKeyForRetry() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnb" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account credit =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "0",
            OPENING_DEC_1);
    String key = idempotencyKey();
    assertThat(
            postTransaction(
                    account,
                    expenseBody(
                        credit.getId(),
                        categoryId(account.ledgerId(), "餐饮"),
                        "12.50",
                        "2026-12-26"),
                    key)
                .statusCode())
        .isEqualTo(422);

    HttpResponse<String> retry =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
            key);

    assertThat(retry.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("两个线程同时用同一个键提交：都 201、id 相同、恰好记一笔（TXN-I29）")
  void concurrentSameKeyRecordsExactlyOnce() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnc" + suffix());
    Account a = createCash(account, "现金A", "100");
    String body =
        expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26");
    String key = idempotencyKey();
    // 结果只在主线程按 future.get 的顺序加入，没有并发写：普通 ArrayList 就够（并发写的另一处在 AccountEndpointsIntegrationTest）
    List<HttpResponse<String>> results = new ArrayList<>();
    CountDownLatch start = new CountDownLatch(1);
    // 两个请求都交给线程池跑：任务真的在池里执行，“线程应收干净”的断言才有内容
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      Callable<HttpResponse<String>> task =
          () -> {
            start.await();
            return postTransaction(account, body, key);
          };
      List<Future<HttpResponse<String>>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        futures.add(pool.submit(task));
      }
      // 两个任务同时开跑：不管谁先谁后，先提交的 201，后到的返回存下的第一次的结果
      start.countDown();
      for (Future<HttpResponse<String>> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }

      assertThat(results).hasSize(2);
      assertThat(results).extracting(HttpResponse::statusCode).containsExactly(201, 201);
      TransactionResponse firstBody = read(results.get(0), TransactionResponse.class);
      TransactionResponse secondBody = read(results.get(1), TransactionResponse.class);
      assertThat(secondBody.id()).isEqualTo(firstBody.id());
      assertThat(listTransactions(account, null).total()).isEqualTo(1);
    } finally {
      pool.shutdownNow();
      try {
        poolTerminated = pool.awaitTermination(30, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    }
    assertThat(poolTerminated).as("线程应收干净").isTrue();
  }

  @Test
  @DisplayName("余额可以为负：支出大于余额照样 201，余额是负数（TXN-I30）")
  void negativeBalanceIsAllowed() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    Account a = createCash(account, "现金A", "10");

    HttpResponse<String> response =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "30", "2026-12-26"),
            idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("-20");
  }

  @Test
  @DisplayName("解析不了的正文都是 400 BAD_REQUEST：不是 JSON、日期超范围、金额不是数（TXN-I31）")
  void unreadableBodiesAreBadRequest() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txne" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> notJson = postTransaction(account, "{not json", idempotencyKey());
    HttpResponse<String> badDate =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-13-01"),
            idempotencyKey());
    HttpResponse<String> badAmount =
        postTransaction(
            account,
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "abc", "2026-12-26"),
            idempotencyKey());

    assertError(notJson, 400, "BAD_REQUEST");
    assertError(badDate, 400, "BAD_REQUEST");
    assertError(badAmount, 400, "BAD_REQUEST");
  }

  // ---------------------------------------------------------------- 2.3 POST /transactions：转账

  @Test
  @DisplayName("转账：201、字段齐全、分类的字段是 null、两个余额同步（TXN-I32）")
  void transferMovesMoneyBetweenAccounts() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnf" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");

    HttpResponse<String> response =
        postTransaction(
            account,
            transferBody(a.getId(), b.getId(), "60", "2026-12-26", "搬家"),
            idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.type()).isEqualTo(TransactionType.TRANSFER);
    assertThat(body.amount()).isEqualByComparingTo("60");
    assertThat(body.baseAmount()).isEqualByComparingTo("60.00");
    assertThat(body.accountId()).isEqualTo(a.getId());
    assertThat(body.accountName()).isEqualTo("现金A");
    assertThat(body.toAccountId()).isEqualTo(b.getId());
    assertThat(body.toAccountName()).isEqualTo("储蓄卡B");
    assertThat(body.categoryId()).isNull();
    assertThat(body.categoryName()).isNull();
    assertThat(body.principalAmount()).isNull();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("40");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("260");
  }

  @Test
  @DisplayName("转出和转入相同：422 TXN_SAME_ACCOUNT（TXN-I33）")
  void transferToSameAccountIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txng" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        postTransaction(
            account,
            transferBody(a.getId(), a.getId(), "60", "2026-12-26", null),
            idempotencyKey());

    assertError(response, 422, "TXN_SAME_ACCOUNT");
  }

  @Test
  @DisplayName("转账的任一方是信用卡或已归档：422 TXN_ACCOUNT_NOT_USABLE（TXN-I34）")
  void transferWithUnusableAccountIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnh" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account credit =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "0",
            OPENING_DEC_1);
    Account archived =
        testAccounts.createArchivedAccount(
            account.ledgerId(), account.userId(), "旧卡", AccountType.CASH, null, "0", OPENING_DEC_1);

    assertError(
        postTransaction(
            account,
            transferBody(credit.getId(), a.getId(), "10", "2026-12-26", null),
            idempotencyKey()),
        422,
        "TXN_ACCOUNT_NOT_USABLE");
    assertError(
        postTransaction(
            account,
            transferBody(a.getId(), credit.getId(), "10", "2026-12-26", null),
            idempotencyKey()),
        422,
        "TXN_ACCOUNT_NOT_USABLE");
    assertError(
        postTransaction(
            account,
            transferBody(a.getId(), archived.getId(), "10", "2026-12-26", null),
            idempotencyKey()),
        422,
        "TXN_ACCOUNT_NOT_USABLE");
  }

  @Test
  @DisplayName("转账日期早于转入账户的期初：TXN_DATE_BEFORE_OPENING；晚于今天：TXN_DATE_AFTER_TODAY（TXN-I35）")
  void transferDateChecksConsiderBothAccounts() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txni" + suffix());
    Account a =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金A",
            AccountType.CASH,
            null,
            "100",
            OPENING_DEC_1);
    Account b =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "储蓄卡B",
            AccountType.CASH,
            null,
            "200",
            LocalDate.of(2026, 12, 10));

    assertError(
        postTransaction(
            account,
            transferBody(a.getId(), b.getId(), "10", "2026-12-05", null),
            idempotencyKey()),
        422,
        "TXN_DATE_BEFORE_OPENING");
    assertError(
        postTransaction(
            account,
            transferBody(a.getId(), b.getId(), "10", "2026-12-28", null),
            idempotencyKey()),
        422,
        "TXN_DATE_AFTER_TODAY");
  }

  @Test
  @DisplayName("转账的幂等：同一个键同样的正文只记一笔；金额不同是 409（TXN-I36）")
  void transferIdempotency() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnj" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    String body = transferBody(a.getId(), b.getId(), "60", "2026-12-26", "搬家");
    String key = idempotencyKey();
    assertThat(postTransaction(account, body, key).statusCode()).isEqualTo(201);

    HttpResponse<String> sameAgain = postTransaction(account, body, key);
    HttpResponse<String> different =
        postTransaction(account, transferBody(a.getId(), b.getId(), "70", "2026-12-26", "搬家"), key);

    assertThat(sameAgain.statusCode()).isEqualTo(201);
    assertThat(listTransactions(account, null).total()).isEqualTo(1);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("40");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("260");
    assertError(different, 409, "IDEMPOTENCY_KEY_REUSED");
  }

  @Test
  @DisplayName("转账把余额转成负数：201，转出方是负数（TXN-I37）")
  void transferCanMakeBalanceNegative() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnk" + suffix());
    Account a = createCash(account, "现金A", "10");
    Account b = createCash(account, "储蓄卡B", "0");

    HttpResponse<String> response =
        postTransaction(
            account,
            transferBody(a.getId(), b.getId(), "30", "2026-12-26", null),
            idempotencyKey());

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("-20");
  }

  // ---------------------------------------------------------------- 2.4 GET、PUT、DELETE
  // /transactions/{transactionId}

  @Test
  @DisplayName("没有登录时详情、编辑、删除都是 401（TXN-I38）")
  void transactionActionsRequireLogin() throws Exception {
    UUID ledgerId = UUID.randomUUID();
    UUID transactionId = UUID.randomUUID();

    assertError(get(txPath(ledgerId, transactionId), null), 401, "UNAUTHORIZED");
    assertError(
        put(
            txPath(ledgerId, transactionId),
            null,
            expenseBody(UUID.randomUUID(), UUID.randomUUID(), "1", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        401,
        "UNAUTHORIZED");
    assertError(deleteTransaction(null, ledgerId, transactionId), 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，详情、编辑、删除都是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I39）")
  void mustChangePasswordBlocksTransactionActions() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    // 交易直接造（接口被过滤器拦着记不了），请求用临时密码的会话发
    TestAccounts.TestAccount account = testAccounts.create("txnl" + suffix(), true);
    Account a = createCash(account, "现金A", "100");
    var expense =
        testAccounts.recordExpense(
            account.ledgerId(),
            account.userId(),
            a.getId(),
            categoryId(account.ledgerId(), "餐饮"),
            "12.50",
            LocalDate.of(2026, 12, 26));
    UUID transactionId = expense.getId();

    assertError(
        get(txPath(account.ledgerId(), transactionId), account.token()),
        403,
        "ACC_PASSWORD_CHANGE_REQUIRED");
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "15", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        403,
        "ACC_PASSWORD_CHANGE_REQUIRED");
    assertError(
        deleteTransaction(account, account.ledgerId(), transactionId),
        403,
        "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("在别人的账本里读、改、删：都是 403，交易没有变，正文里没有交易的字段（TXN-I40）")
  void transactionActionsInOthersLedgerAre403() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account a = createCash(li, "现金A", "100");
    TransactionResponse transaction =
        read(
            postTransaction(
                li,
                expenseBody(a.getId(), categoryId(li.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);
    UUID transactionId = transaction.id();

    HttpResponse<String> detail = get(txPath(li.ledgerId(), transactionId), zhang.token());
    assertError(detail, 403, "FORBIDDEN");
    HttpResponse<String> update =
        put(
            txPath(li.ledgerId(), transactionId),
            zhang.token(),
            expenseBody(a.getId(), categoryId(li.ledgerId(), "餐饮"), "99", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
    assertError(update, 403, "FORBIDDEN");
    HttpResponse<String> removal = deleteTransaction(zhang, li.ledgerId(), transactionId);
    assertError(removal, 403, "FORBIDDEN");
    // 三种请求的 403 正文都只有统一的四个字段，没有任何交易的字段
    assertThat(bodyKeys(detail))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(bodyKeys(update))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(bodyKeys(removal))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(balanceOf(li, a.getId())).isEqualByComparingTo("87.50");
  }

  @Test
  @DisplayName("详情返回一笔支出的全部字段（TXN-I41）")
  void detailReturnsAllFields() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnm" + suffix());
    Account a = createCash(account, "现金A", "100");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), dining, "12.50", "2026-12-20", "午饭"),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> response = get(txPath(account.ledgerId(), created.id()), account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.id()).isEqualTo(created.id());
    assertThat(body.type()).isEqualTo(TransactionType.EXPENSE);
    assertThat(body.amount()).isEqualByComparingTo("12.50");
    assertThat(body.currency()).isEqualTo("CNY");
    assertThat(body.exchangeRate()).isEqualByComparingTo("1");
    assertThat(body.baseAmount()).isEqualByComparingTo("12.50");
    assertThat(body.principalAmount()).isNull();
    assertThat(body.transactionDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    assertThat(body.accountId()).isEqualTo(a.getId());
    assertThat(body.accountName()).isEqualTo("现金A");
    assertThat(body.categoryId()).isEqualTo(dining);
    assertThat(body.categoryName()).isEqualTo("餐饮");
    assertThat(body.toAccountId()).isNull();
    assertThat(body.note()).isEqualTo("午饭");
    assertThat(body.source()).isEqualTo(TransactionSource.MANUAL);
  }

  @Test
  @DisplayName("交易不在路径里的账本（别的账本的、不存在的）：404，正文里没有交易的字段（TXN-I42）")
  void detailOutsideLedgerOrMissingIs404() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txnz" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnl" + suffix());
    Account a = createCash(li, "现金A", "100");
    TransactionResponse transaction =
        read(
            postTransaction(
                li,
                expenseBody(a.getId(), categoryId(li.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> inWrongLedger =
        get(txPath(zhang.ledgerId(), transaction.id()), zhang.token());
    HttpResponse<String> missing = get(txPath(zhang.ledgerId(), UUID.randomUUID()), zhang.token());

    assertError(inWrongLedger, 404, "NOT_FOUND");
    assertError(missing, 404, "NOT_FOUND");
    assertThat(bodyKeys(inWrongLedger))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("编辑：金额、账户、分类、日期、备注都改了，余额跟着重算（TXN-I43）")
  void updateChangesEverythingExceptType() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnn" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "0");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-20"),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> response =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            expenseBody(b.getId(), categoryId(account.ledgerId(), "交通"), "15", "2026-12-21", "晚饭"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.amount()).isEqualByComparingTo("15");
    assertThat(body.transactionDate()).isEqualTo(LocalDate.of(2026, 12, 21));
    assertThat(body.accountId()).isEqualTo(b.getId());
    assertThat(body.categoryName()).isEqualTo("交通");
    assertThat(body.note()).isEqualTo("晚饭");
    assertThat(body.type()).isEqualTo(TransactionType.EXPENSE);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("100");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("-15");
  }

  @Test
  @DisplayName("编辑时改类型：422 TXN_TYPE_IMMUTABLE，交易没有变（TXN-I44）")
  void updateWithTypeChangeIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txno" + suffix());
    Account a = createCash(account, "现金A", "100");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);

    LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
    bodyMap.put("type", "INCOME");
    bodyMap.put("amount", "12.50");
    bodyMap.put("accountId", a.getId().toString());
    bodyMap.put("categoryId", categoryId(account.ledgerId(), "工资收入").toString());
    bodyMap.put("transactionDate", "2026-12-26");
    HttpResponse<String> response =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            json(bodyMap),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertError(response, 422, "TXN_TYPE_IMMUTABLE");
    assertThat(
            read(
                    get(txPath(account.ledgerId(), created.id()), account.token()),
                    TransactionResponse.class)
                .amount())
        .isEqualByComparingTo("12.50");
  }

  @Test
  @DisplayName("编辑时换成带本金往来标记的分类：principalAmount 变成金额（TXN-I45）")
  void updateToPrincipalCategoryRecomputesPrincipalAmount() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnp" + suffix());
    Account a = createCash(account, "现金A", "0");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                incomeBody(a.getId(), categoryId(account.ledgerId(), "工资收入"), "500", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);
    assertThat(created.principalAmount()).isNull();

    HttpResponse<String> response =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            incomeBody(a.getId(), categoryId(account.ledgerId(), "收回借款"), "500", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(read(response, TransactionResponse.class).principalAmount())
        .isEqualByComparingTo("500");
  }

  @Test
  @DisplayName("编辑的各项规则：日期、账户、分类、金额、类型依次被拦，交易都没有变（TXN-I46）")
  void updateRulesRejectEachViolation() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnq" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account credit =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "信用卡C",
            AccountType.CREDIT_CARD,
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            "0",
            OPENING_DEC_1);
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-20"),
                idempotencyKey()),
            TransactionResponse.class);
    UUID transactionId = created.id();

    // 日期 12-28
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-28"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        422,
        "TXN_DATE_AFTER_TODAY");
    // 账户是信用卡
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            expenseBody(
                credit.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-20"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        422,
        "TXN_ACCOUNT_NOT_USABLE");
    // 分类类型不对（支出选了收入分类）
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "工资收入"), "12.50", "2026-12-20"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        422,
        "TXN_CATEGORY_NOT_USABLE");
    // 金额 0
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "0", "2026-12-20"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        422,
        "VALIDATION_FAILED");
    // 类型带 TRANSFER
    LinkedHashMap<String, Object> transfer = new LinkedHashMap<>();
    transfer.put("type", "TRANSFER");
    transfer.put("amount", "12.50");
    transfer.put("fromAccountId", a.getId().toString());
    transfer.put("transactionDate", "2026-12-20");
    assertError(
        put(
            txPath(account.ledgerId(), transactionId),
            account.token(),
            json(transfer),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        422,
        "TXN_TYPE_IMMUTABLE");

    TransactionResponse unchanged =
        read(
            get(txPath(account.ledgerId(), transactionId), account.token()),
            TransactionResponse.class);
    assertThat(unchanged.amount()).isEqualByComparingTo("12.50");
    assertThat(unchanged.transactionDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    assertThat(unchanged.accountId()).isEqualTo(a.getId());
    assertThat(unchanged.categoryName()).isEqualTo("餐饮");
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("87.50");
  }

  @Test
  @DisplayName("账户归档后只改金额和备注：200，余额按新金额算（TXN-I46a）")
  void archivedAccountStillAcceptsAmountAndNoteChanges() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnr" + suffix());
    Account a =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金A",
            AccountType.CASH,
            null,
            "100",
            OPENING_DEC_1);
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "30", "2026-12-20"),
                idempotencyKey()),
            TransactionResponse.class);
    assertThat(
            postNoBody(
                    "/api/v1/ledgers/" + account.ledgerId() + "/accounts/" + a.getId() + "/archive",
                    account.token(),
                    Map.of())
                .statusCode())
        .isEqualTo(204);

    LinkedHashMap<String, Object> bodyMap = new LinkedHashMap<>();
    bodyMap.put("type", "EXPENSE");
    bodyMap.put("amount", "40");
    bodyMap.put("accountId", a.getId().toString());
    bodyMap.put("categoryId", categoryId(account.ledgerId(), "餐饮").toString());
    bodyMap.put("transactionDate", "2026-12-20");
    bodyMap.put("note", "改过的备注");
    HttpResponse<String> response =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            json(bodyMap),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.amount()).isEqualByComparingTo("40");
    assertThat(body.note()).isEqualTo("改过的备注");
    assertThat(body.accountId()).isEqualTo(a.getId());
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("60");
  }

  @Test
  @DisplayName("编辑转账：金额和转入账户都改了，三个账户的余额都对（TXN-I47）")
  void updateTransferChangesAmountAndToAccount() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txns" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    Account d = createCash(account, "零钱D", "0");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                transferBody(a.getId(), b.getId(), "60", "2026-12-20", null),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> response =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            transferBody(a.getId(), d.getId(), "70", "2026-12-20", null),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionResponse body = read(response, TransactionResponse.class);
    assertThat(body.amount()).isEqualByComparingTo("70");
    assertThat(body.toAccountId()).isEqualTo(d.getId());
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("30");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("200");
    assertThat(balanceOf(account, d.getId())).isEqualByComparingTo("70");
  }

  @Test
  @DisplayName("删除：204 没有正文，库里记了删除人和删除时间，列表少一笔，余额还原（TXN-I48）")
  void deleteMarksDeletedAndRestoresBalance() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnt" + suffix());
    Account a = createCash(account, "现金A", "100");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-20"),
                idempotencyKey()),
            TransactionResponse.class);
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("87.50");

    HttpResponse<String> response = deleteTransaction(account, account.ledgerId(), created.id());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    Boolean deletedBy =
        jdbcTemplate.queryForObject(
            "SELECT deleted_by IS NOT NULL FROM transactions WHERE id = ?::uuid",
            Boolean.class,
            created.id().toString());
    Boolean deletedAt =
        jdbcTemplate.queryForObject(
            "SELECT deleted_at IS NOT NULL FROM transactions WHERE id = ?::uuid",
            Boolean.class,
            created.id().toString());
    assertThat(deletedBy).isTrue();
    assertThat(deletedAt).isTrue();
    TransactionListResponse list = listTransactions(account, null);
    assertThat(list.total()).isZero();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("100");
  }

  @Test
  @DisplayName("已删除的交易：GET、PUT、DELETE 都是 404（TXN-I49）")
  void deletedTransactionIs404ForEverything() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnu" + suffix());
    Account a = createCash(account, "现金A", "100");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);
    assertThat(deleteTransaction(account, account.ledgerId(), created.id()).statusCode())
        .isEqualTo(204);

    assertError(get(txPath(account.ledgerId(), created.id()), account.token()), 404, "NOT_FOUND");
    assertError(
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "99", "2026-12-26"),
            Map.of(HttpHeaders.CONTENT_TYPE, "application/json")),
        404,
        "NOT_FOUND");
    assertError(deleteTransaction(account, account.ledgerId(), created.id()), 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("删除两次：第一次 204，第二次 404（TXN-I50）")
  void secondDeleteIs404() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnv" + suffix());
    Account a = createCash(account, "现金A", "100");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> first = deleteTransaction(account, account.ledgerId(), created.id());
    HttpResponse<String> second = deleteTransaction(account, account.ledgerId(), created.id());

    assertThat(first.statusCode()).isEqualTo(204);
    assertError(second, 404, "NOT_FOUND");
  }

  // ---------------------------------------------------------------- ACT-I42 的补充：已归档账户的流水

  @Test
  @DisplayName("账户归档后：它的流水照常能查，合计仍含它的余额（ACT-I42 的流水断言）")
  void archivedAccountTransactionsRemainQueryable() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnw" + suffix());
    Account a = createCash(account, "现金A", "500");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "30", "2026-12-20"),
                idempotencyKey()),
            TransactionResponse.class);
    assertThat(
            postNoBody(
                    "/api/v1/ledgers/" + account.ledgerId() + "/accounts/" + a.getId() + "/archive",
                    account.token(),
                    Map.of())
                .statusCode())
        .isEqualTo(204);

    TransactionListResponse list = listTransactions(account, a.getId());

    assertThat(list.items()).extracting(TransactionResponse::id).containsExactly(created.id());
    assertThat(list.items().get(0).accountName()).isEqualTo("现金A");
    io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse accounts =
        listAccounts(account);
    assertThat(accounts.totals().cashBalance()).isEqualByComparingTo("470");
  }

  // ---------------------------------------------------------------- 2.6 跨站的写请求

  @Test
  @DisplayName("跨站的记一笔、编辑、删除都是 403，交易没有变（TXN-I59）")
  void crossSiteWriteRequestsAreRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnx" + suffix());
    Account a = createCash(account, "现金A", "100");
    TransactionResponse created =
        read(
            postTransaction(
                account,
                expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
                idempotencyKey()),
            TransactionResponse.class);

    HttpResponse<String> crossSitePost =
        post(
            txPath(account.ledgerId()),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "1", "2026-12-26"),
            Map.of(
                HttpHeaders.CONTENT_TYPE,
                "application/json",
                HttpHeaders.ORIGIN,
                "https://evil.example"));
    HttpResponse<String> crossSitePut =
        put(
            txPath(account.ledgerId(), created.id()),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "99", "2026-12-26"),
            Map.of(
                HttpHeaders.CONTENT_TYPE,
                "application/json",
                HttpHeaders.ORIGIN,
                "https://evil.example"));
    HttpResponse<String> crossSiteDelete =
        deleteTransaction(
            account,
            account.ledgerId(),
            created.id(),
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));

    assertError(crossSitePost, 403, "FORBIDDEN");
    assertError(crossSitePut, 403, "FORBIDDEN");
    assertError(crossSiteDelete, 403, "FORBIDDEN");
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("87.50");
    assertThat(listTransactions(account, null).total()).isEqualTo(1);
  }

  @Test
  @DisplayName("同源但 Content-Type 不是 JSON 的记一笔是 403，交易没有变（TXN-I60）")
  void sameOriginNonJsonPostIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txny" + suffix());
    Account a = createCash(account, "现金A", "100");

    HttpResponse<String> response =
        post(
            txPath(account.ledgerId()),
            account.token(),
            expenseBody(a.getId(), categoryId(account.ledgerId(), "餐饮"), "12.50", "2026-12-26"),
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    assertError(response, 403, "FORBIDDEN");
    assertThat(listTransactions(account, null).total()).isZero();
  }

  // ---------------------------------------------------------------- 2.7 类型用不到的引用字段

  @Test
  @DisplayName("新建带了类型用不到的引用字段：422 VALIDATION_FAILED、明细 UNEXPECTED，四种都没有记下交易（TXN-I61）")
  void createWithTypeUnexpectedReferenceFieldsIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txna" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    // 集外字段的值参与不了：拒绝发生在锁账户之前，用一个不在账本里的标识也能过这一路
    UUID outsider = UUID.randomUUID();
    List<LinkedHashMap<String, Object>> bodies = new ArrayList<>();
    List<String> fields = new ArrayList<>();

    // 转账带了 accountId（转出账户写 fromAccountId，不带 accountId）
    LinkedHashMap<String, Object> transferWithAccountId = new LinkedHashMap<>();
    transferWithAccountId.put("type", "TRANSFER");
    transferWithAccountId.put("amount", "60");
    transferWithAccountId.put("accountId", outsider.toString());
    transferWithAccountId.put("fromAccountId", a.getId().toString());
    transferWithAccountId.put("toAccountId", b.getId().toString());
    transferWithAccountId.put("transactionDate", "2026-12-26");
    bodies.add(transferWithAccountId);
    fields.add("accountId");
    // 转账带了 categoryId
    LinkedHashMap<String, Object> transferWithCategory = new LinkedHashMap<>(transferWithAccountId);
    transferWithCategory.remove("accountId");
    transferWithCategory.put("categoryId", dining.toString());
    bodies.add(transferWithCategory);
    fields.add("categoryId");
    // 支出带了 fromAccountId
    LinkedHashMap<String, Object> expenseWithFromAccount = new LinkedHashMap<>();
    expenseWithFromAccount.put("type", "EXPENSE");
    expenseWithFromAccount.put("amount", "12.50");
    expenseWithFromAccount.put("accountId", a.getId().toString());
    expenseWithFromAccount.put("fromAccountId", b.getId().toString());
    expenseWithFromAccount.put("categoryId", dining.toString());
    expenseWithFromAccount.put("transactionDate", "2026-12-26");
    bodies.add(expenseWithFromAccount);
    fields.add("fromAccountId");
    // 支出带了 toAccountId
    LinkedHashMap<String, Object> expenseWithToAccount =
        new LinkedHashMap<>(expenseWithFromAccount);
    expenseWithToAccount.remove("fromAccountId");
    expenseWithToAccount.put("toAccountId", b.getId().toString());
    bodies.add(expenseWithToAccount);
    fields.add("toAccountId");

    for (int i = 0; i < bodies.size(); i++) {
      ErrorResponse body =
          assertError(
              postTransaction(account, json(bodies.get(i)), idempotencyKey()),
              422,
              "VALIDATION_FAILED");
      assertThat(body.details())
          .as("第 %d 行", i + 1)
          .extracting(ErrorDetail::field, ErrorDetail::code)
          .containsExactly(tuple(fields.get(i), "UNEXPECTED"));
    }
    // 被拒的四次都没有记下交易：笔数不变，两个账户的余额不变
    assertThat(totalTransactions(account)).isZero();
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("100");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("200");
  }

  @Test
  @DisplayName("编辑带了类型用不到的引用字段：422 VALIDATION_FAILED、明细 UNEXPECTED，四种都没有改到交易（TXN-I62）")
  void updateWithTypeUnexpectedReferenceFieldsIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnb" + suffix());
    Account a = createCash(account, "现金A", "100");
    Account b = createCash(account, "储蓄卡B", "200");
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    TransactionResponse expense =
        read(
            postTransaction(
                account, expenseBody(a.getId(), dining, "12.50", "2026-12-26"), idempotencyKey()),
            TransactionResponse.class);
    TransactionResponse transfer =
        read(
            postTransaction(
                account,
                transferBody(a.getId(), b.getId(), "60", "2026-12-26", null),
                idempotencyKey()),
            TransactionResponse.class);
    UUID outsider = UUID.randomUUID();
    // 支出、转账各两行：集外字段带在编辑的正文里，类型保持和原来一样（TXN-R03）
    List<UUID> transactionIds = List.of(transfer.id(), transfer.id(), expense.id(), expense.id());
    List<LinkedHashMap<String, Object>> bodies = new ArrayList<>();
    List<String> fields = new ArrayList<>();

    LinkedHashMap<String, Object> transferWithAccountId = new LinkedHashMap<>();
    transferWithAccountId.put("type", "TRANSFER");
    transferWithAccountId.put("amount", "60");
    transferWithAccountId.put("accountId", outsider.toString());
    transferWithAccountId.put("fromAccountId", a.getId().toString());
    transferWithAccountId.put("toAccountId", b.getId().toString());
    transferWithAccountId.put("transactionDate", "2026-12-26");
    bodies.add(transferWithAccountId);
    fields.add("accountId");
    LinkedHashMap<String, Object> transferWithCategory = new LinkedHashMap<>(transferWithAccountId);
    transferWithCategory.remove("accountId");
    transferWithCategory.put("categoryId", dining.toString());
    bodies.add(transferWithCategory);
    fields.add("categoryId");
    LinkedHashMap<String, Object> expenseWithFromAccount = new LinkedHashMap<>();
    expenseWithFromAccount.put("type", "EXPENSE");
    expenseWithFromAccount.put("amount", "12.50");
    expenseWithFromAccount.put("accountId", a.getId().toString());
    expenseWithFromAccount.put("fromAccountId", b.getId().toString());
    expenseWithFromAccount.put("categoryId", dining.toString());
    expenseWithFromAccount.put("transactionDate", "2026-12-26");
    bodies.add(expenseWithFromAccount);
    fields.add("fromAccountId");
    LinkedHashMap<String, Object> expenseWithToAccount =
        new LinkedHashMap<>(expenseWithFromAccount);
    expenseWithToAccount.remove("fromAccountId");
    expenseWithToAccount.put("toAccountId", b.getId().toString());
    bodies.add(expenseWithToAccount);
    fields.add("toAccountId");

    for (int i = 0; i < bodies.size(); i++) {
      HttpResponse<String> response =
          put(
              txPath(account.ledgerId(), transactionIds.get(i)),
              account.token(),
              json(bodies.get(i)),
              Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
      ErrorResponse body = assertError(response, 422, "VALIDATION_FAILED");
      assertThat(body.details())
          .as("第 %d 行", i + 1)
          .extracting(ErrorDetail::field, ErrorDetail::code)
          .containsExactly(tuple(fields.get(i), "UNEXPECTED"));
    }
    // 被拒的四次都没有改到交易：两笔原样，余额不变
    assertThat(
            read(
                    get(txPath(account.ledgerId(), expense.id()), account.token()),
                    TransactionResponse.class)
                .amount())
        .isEqualByComparingTo("12.50");
    assertThat(
            read(
                    get(txPath(account.ledgerId(), transfer.id()), account.token()),
                    TransactionResponse.class)
                .amount())
        .isEqualByComparingTo("60");
    assertThat(balanceOf(account, a.getId())).isEqualByComparingTo("27.50");
    assertThat(balanceOf(account, b.getId())).isEqualByComparingTo("260");
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 在自己的账本里造一个现金账户，期初日期用用例的 12-01。 */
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

  /** 造一笔支出（不经接口），分类按预置分类的名称取。 */
  private void recordExpense(
      TestAccounts.TestAccount owner,
      String amount,
      UUID accountId,
      String categoryName,
      LocalDate date) {
    testAccounts.recordExpense(
        owner.ledgerId(),
        owner.userId(),
        accountId,
        categoryId(owner.ledgerId(), categoryName),
        amount,
        date);
  }

  /** 支出的请求体（Map 里放 UUID 会序列化成字符串）。 */
  private String expenseBody(UUID accountId, UUID categoryId, String amount, String date) {
    return expenseBody(accountId, categoryId, amount, date, null);
  }

  private String expenseBody(
      UUID accountId, UUID categoryId, String amount, String date, String note) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "EXPENSE");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date);
    if (note != null) {
      body.put("note", note);
    }
    return json(body);
  }

  /** 收入的请求体。 */
  private String incomeBody(UUID accountId, UUID categoryId, String amount, String date) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "INCOME");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date);
    return json(body);
  }

  /** 转账的请求体。 */
  private String transferBody(
      UUID fromAccountId, UUID toAccountId, String amount, String date, String note) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "TRANSFER");
    body.put("amount", amount);
    body.put("fromAccountId", fromAccountId.toString());
    body.put("toAccountId", toAccountId.toString());
    body.put("transactionDate", date);
    if (note != null) {
      body.put("note", note);
    }
    return json(body);
  }

  /** 账本里第一个指定名称的预置分类（餐饮、工资、交通、收回借款都在预置里）。 */
  private UUID categoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 现金账户的余额（GET /accounts，含已归档的）。 */
  private BigDecimal balanceOf(TestAccounts.TestAccount owner, UUID accountId) throws Exception {
    HttpResponse<String> response =
        get(
            "/api/v1/ledgers/" + owner.ledgerId() + "/accounts?includeArchived=true",
            owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    var body = objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    for (Map<String, Object> item : items) {
      if (UUID.fromString(item.get("id").toString()).equals(accountId)) {
        return new BigDecimal(item.get("balance").toString());
      }
    }
    throw new AssertionError("账户不在列表里：" + accountId);
  }

  /** 账户列表（含已归档）的响应对象。 */
  private io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse
      listAccounts(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response =
        get(
            "/api/v1/ledgers/" + owner.ledgerId() + "/accounts?includeArchived=true",
            owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(
        response.body(),
        io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse.class);
  }

  /** 账本里交易的笔数（不含已删除的口径用列表接口的 total）。 */
  private long totalTransactions(TestAccounts.TestAccount owner) throws Exception {
    return listTransactions(owner, null).total();
  }

  /** transactions 表里这个账本的行数（登录不了的账号、403 的用例用它核对“没有多出来的行”）。 */
  private int transactionRows(UUID ledgerId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM transactions WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    return count == null ? 0 : count;
  }

  /** 读流水列表（默认第一页）。 */
  private TransactionListResponse listTransactions(TestAccounts.TestAccount owner, UUID accountId)
      throws Exception {
    String query = accountId == null ? "" : "?accountId=" + accountId;
    return listTransactions(owner, accountId, query);
  }

  /** 读流水列表，查询串由用例给（分页用例用）。 */
  private TransactionListResponse listTransactions(
      TestAccounts.TestAccount owner, UUID accountId, String query) throws Exception {
    HttpResponse<String> response = get(txPath(owner.ledgerId()) + query, owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(response.body(), TransactionListResponse.class);
  }

  private TransactionResponse item(TransactionListResponse list, UUID id) {
    return list.items().stream()
        .filter(transaction -> transaction.id().equals(id))
        .findFirst()
        .orElseThrow();
  }

  /** 记一笔（带幂等键的 JSON POST）；owner 为空时不带 Cookie。 */
  private HttpResponse<String> postTransaction(
      TestAccounts.TestAccount owner, String body, String idempotencyKey) throws Exception {
    return post(
        owner == null ? null : txPath(owner.ledgerId()),
        owner == null ? null : owner.token(),
        body,
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", idempotencyKey));
  }

  /** 删除一笔交易（默认的请求头）。 */
  private HttpResponse<String> deleteTransaction(
      TestAccounts.TestAccount owner, UUID ledgerId, UUID transactionId) throws Exception {
    return deleteTransaction(owner, ledgerId, transactionId, Map.of());
  }

  /** 删除一笔交易，请求头由用例指定（跨站用例要给 Origin）；owner 为空时不带 Cookie。 */
  private HttpResponse<String> deleteTransaction(
      TestAccounts.TestAccount owner,
      UUID ledgerId,
      UUID transactionId,
      Map<String, String> headers)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(txPath(ledgerId, transactionId))).DELETE();
    headers.forEach(builder::header);
    if (owner != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + owner.token());
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private String txPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transactions";
  }

  private String txPath(UUID ledgerId, UUID transactionId) {
    return txPath(ledgerId) + "/" + transactionId;
  }

  /** 发一个请求；path 或 token 为 null 时不带对应的头。 */
  private HttpResponse<String> post(
      String path, String token, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> put(
      String path, String token, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(path)).PUT(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个没有正文的 POST，请求头由用例指定。 */
  private HttpResponse<String> postNoBody(String path, String token, Map<String, String> headers)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.noBody());
    headers.forEach(builder::header);
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private <T> T read(HttpResponse<String> response, Class<T> type) throws Exception {
    return objectMapper.readValue(response.body(), type);
  }

  private String json(Map<String, Object> pairs) {
    return objectMapper.writeValueAsString(pairs);
  }

  /** 断言这是一个统一的错误响应，返回解析后的内容。 */
  private ErrorResponse assertError(HttpResponse<String> response, int status, String code)
      throws Exception {
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(status);
    assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith("application/json"));
    ErrorResponse body = objectMapper.readValue(response.body(), ErrorResponse.class);
    assertThat(body.code()).isEqualTo(code);
    assertThat(body.message()).isNotBlank();
    assertThat(body.details()).isNotNull();
    assertThat(body.requestId())
        .isEqualTo(response.headers().firstValue(RequestIdFilter.HEADER).orElse(null));
    return body;
  }

  /** 把错误响应的正文解析成键的集合（“没有任何数据”的断言用）。 */
  private Set<String> bodyKeys(HttpResponse<String> response) throws Exception {
    return objectMapper
        .readValue(response.body(), new TypeReference<Map<String, Object>>() {})
        .keySet();
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return TestNames.randomSuffix();
  }

  /** 每个用例自己的幂等键（UUID）。 */
  private static String idempotencyKey() {
    return UUID.randomUUID().toString();
  }
}
