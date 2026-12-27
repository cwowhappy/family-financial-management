package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 记账默认值接口（GET /transaction-defaults）的行为，决策 07：从最近一笔推导； 上次使用的账户不能用或没有记录时退到排序最前的正常现金账户、分类是
 * null；没有可用的账户时账户也是 null（退路的账户排除信用卡，TXN-I55a）。 用例是 TXN-I52、TXN-I53、TXN-I55 到
 * TXN-I58、TXN-I55a、TXN-I58a， 见 test-cases/记账.md 第 2.5 节。
 *
 * <p>TXN-I51（两个接口的 401）和 TXN-I54（分类列表）在 {@code CategoryEndpointsIntegrationTest} 里。 造数用 {@link
 * TestAccounts} 的辅助方法（过一遍领域服务，不经记一笔的接口——走接口会在共享的测试库里留下幂等键的行）； 删一笔用 {@link Transaction#delete} 加仓储（同
 * FS-TXN-06 的逻辑删除）。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionDefaultsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  /** 账户造数用的期初日期：拨动的时钟（2026-12-27）在它之后，用例的交易日期也在它之后。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 用例里三笔交易的日期：都在期初日期之后、“今天”（2026-12-27）之前。 */
  private static final LocalDate DEC_26 = LocalDate.of(2026, 12, 26);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private AccountRepository accountRepository;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private CategoryRepository categoryRepository;

  /** 注入的时钟（测试配置里是可拨动的 TestClock）：删交易、归档账户用。 */
  @Autowired private Clock clock;

  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("必须先改密码时，默认值是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I52）")
  void mustChangePasswordBlocksDefaults() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix(), true);

    HttpResponse<String> response = get(defaultsPath(account.ledgerId()), account.token());

    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：403，正文只有统一的四个字段，没有任何分类或账户的数据（TXN-I53）")
  void othersLedgerIs403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("txnd" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnd" + suffix());

    HttpResponse<String> response = get(defaultsPath(li.ledgerId()), zhang.token());

    ErrorResponse body = assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    assertThat(bodyKeys(response))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("还没有交易时，三个类型都退到排序最前的现金账户，分类是 null（TXN-I55）")
  void noTransactionsFallBackToFirstCashAccount() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    // 先建的 A 排序在前（createAccount 的排序接在现有账户最后），后建的 B 排序在后
    Account a = createAccount(account, "现金A", AccountType.CASH);
    createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD);

    TransactionDefaultsResponse body = fetchDefaults(account);

    assertThat(body.expense().accountId()).isEqualTo(a.getId());
    assertThat(body.expense().categoryId()).isNull();
    assertThat(body.income().accountId()).isEqualTo(a.getId());
    assertThat(body.income().categoryId()).isNull();
    assertThat(body.transfer().accountId()).isEqualTo(a.getId());
  }

  @Test
  @DisplayName("退路的账户排除信用卡：排序最前的是信用卡时退到后面的现金账户，只有信用卡时三个类型都是 null（TXN-I55a）")
  void fallbackExcludesCreditCards() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    // 第一次：排序 1 的是信用卡 C（先建的排在前），排序 2 的是现金账户 A
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    createCreditCard(account, "招行C");
    Account a = createAccount(account, "现金A", AccountType.CASH);

    TransactionDefaultsResponse body = fetchDefaults(account);

    // 信用卡不能作为默认的账户（FS-TXN-01 输入字段“账户”）：退到排序最前的现金账户
    assertThat(body.expense().accountId()).isEqualTo(a.getId());
    assertThat(body.expense().categoryId()).isNull();
    assertThat(body.income().accountId()).isEqualTo(a.getId());
    assertThat(body.income().categoryId()).isNull();
    assertThat(body.transfer().accountId()).isEqualTo(a.getId());

    // 第二次：账本里只有信用卡，没有可用的现金账户，账户也是 null
    TestAccounts.TestAccount creditOnly = testAccounts.create("txnd" + suffix());
    createCreditCard(creditOnly, "招行C");

    TransactionDefaultsResponse creditOnlyBody = fetchDefaults(creditOnly);

    assertThat(creditOnlyBody.expense().accountId()).isNull();
    assertThat(creditOnlyBody.expense().categoryId()).isNull();
    assertThat(creditOnlyBody.income().accountId()).isNull();
    assertThat(creditOnlyBody.income().categoryId()).isNull();
    assertThat(creditOnlyBody.transfer().accountId()).isNull();
  }

  @Test
  @DisplayName("三个类型各取各自最近一笔：支出（B，交通）、收入（A，工资收入）、转账取转出账户 B（TXN-I56）")
  void defaultsComeFromLastRecordedOfEachType() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    Account a = createAccount(account, "现金A", AccountType.CASH);
    Account b = createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD);
    UUID traffic = categoryId(account.ledgerId(), "交通");
    UUID salary = categoryId(account.ledgerId(), "工资收入");
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), b.getId(), traffic, "12.50", DEC_26);
    // 记账时间错开：findLastRecorded 按记账时间倒序，同一时刻记的两笔要靠标识兜底，这里直接拨钟
    TestClock.advance(Duration.ofMinutes(1));
    testAccounts.recordIncome(
        account.ledgerId(), account.userId(), a.getId(), salary, "500", DEC_26);
    TestClock.advance(Duration.ofMinutes(1));
    testAccounts.transfer(
        account.ledgerId(), account.userId(), b.getId(), a.getId(), "100", DEC_26);

    TransactionDefaultsResponse body = fetchDefaults(account);

    assertThat(body.expense().accountId()).isEqualTo(b.getId());
    assertThat(body.expense().categoryId()).isEqualTo(traffic);
    assertThat(body.income().accountId()).isEqualTo(a.getId());
    assertThat(body.income().categoryId()).isEqualTo(salary);
    assertThat(body.transfer().accountId()).isEqualTo(b.getId());
  }

  @Test
  @DisplayName("最近一笔支出被删掉后，支出默认退到再往前的一笔（A，餐饮）；别的类型不受影响（TXN-I57）")
  void deletedExpenseFallsBackToEarlierOne() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    Account a = createAccount(account, "现金A", AccountType.CASH);
    Account b = createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD);
    UUID dining = categoryId(account.ledgerId(), "餐饮");
    UUID traffic = categoryId(account.ledgerId(), "交通");
    UUID salary = categoryId(account.ledgerId(), "工资收入");
    // 更早的一笔支出（A，餐饮），之后才是要删的那笔（B，交通）
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), a.getId(), dining, "20", DEC_26);
    TestClock.advance(Duration.ofMinutes(1));
    Transaction expenseOnB =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), b.getId(), traffic, "12.50", DEC_26);
    TestClock.advance(Duration.ofMinutes(1));
    testAccounts.recordIncome(
        account.ledgerId(), account.userId(), a.getId(), salary, "500", DEC_26);
    TestClock.advance(Duration.ofMinutes(1));
    testAccounts.transfer(
        account.ledgerId(), account.userId(), b.getId(), a.getId(), "100", DEC_26);
    // 删掉那笔支出（逻辑删除，FS-TXN-06 第 4 步；不经接口，造数走仓储）
    expenseOnB.delete(Instant.now(clock), account.userId());
    transactionRepository.save(expenseOnB);

    TransactionDefaultsResponse body = fetchDefaults(account);

    assertThat(body.expense().accountId()).isEqualTo(a.getId());
    assertThat(body.expense().categoryId()).isEqualTo(dining);
    // 三个类型各算各的：收入和转账不跟着支出变
    assertThat(body.income().accountId()).isEqualTo(a.getId());
    assertThat(body.income().categoryId()).isEqualTo(salary);
    assertThat(body.transfer().accountId()).isEqualTo(b.getId());
  }

  @Test
  @DisplayName("唯一的账户已归档：没有可用的账户，账户也是 null（TXN-I58）")
  void archivedOnlyAccountMeansNoDefaults() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    testAccounts.createArchivedAccount(
        account.ledgerId(), account.userId(), "旧卡", AccountType.CASH, null, "100", OPENING_DEC_1);

    TransactionDefaultsResponse body = fetchDefaults(account);

    assertThat(body.expense().accountId()).isNull();
    assertThat(body.expense().categoryId()).isNull();
    assertThat(body.income().accountId()).isNull();
    assertThat(body.income().categoryId()).isNull();
    assertThat(body.transfer().accountId()).isNull();
  }

  @Test
  @DisplayName("最近一笔支出记在 B、B 归档后：账户退到排序最前的正常现金账户 A，分类是 null（TXN-I58a）")
  void archivedLastUsedAccountFallsBackToFirstActive() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("txnd" + suffix());
    Account a = createAccount(account, "现金A", AccountType.CASH);
    Account b = createAccount(account, "储蓄卡B", AccountType.DEBIT_CARD);
    testAccounts.recordExpense(
        account.ledgerId(),
        account.userId(),
        b.getId(),
        categoryId(account.ledgerId(), "交通"),
        "12.50",
        DEC_26);
    // 最近使用的账户归档（造好交易之后归档；归档不影响已有的流水）
    b.archive(Instant.now(clock));
    accountRepository.save(b);

    TransactionDefaultsResponse body = fetchDefaults(account);

    assertThat(body.expense().accountId()).isEqualTo(a.getId());
    assertThat(body.expense().categoryId()).isNull();
    assertThat(body.income().accountId()).isEqualTo(a.getId());
    assertThat(body.income().categoryId()).isNull();
    assertThat(body.transfer().accountId()).isEqualTo(a.getId());
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 在自己的账本里造一个账户（排序接在现有账户最后，先建的在前）。 */
  private Account createAccount(TestAccounts.TestAccount owner, String name, AccountType type) {
    return testAccounts.createAccount(
        owner.ledgerId(), owner.userId(), name, type, null, "100", OPENING_DEC_1);
  }

  /** 在自己的账本里造一张信用卡（条款齐全，期初欠款 0；排序接在现有账户最后，先建的在前）。 */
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

  /** 账本里第一个指定名称的预置分类（餐饮、交通、工资收入都在预置里）。 */
  private UUID categoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 读记账的默认值并断言是 200。 */
  private TransactionDefaultsResponse fetchDefaults(TestAccounts.TestAccount owner)
      throws Exception {
    HttpResponse<String> response = get(defaultsPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(response.body(), TransactionDefaultsResponse.class);
  }

  private String defaultsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transaction-defaults";
  }

  /** 发一个带会话 Cookie 的 GET 请求。 */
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

  /** 断言这是一个统一的错误响应，返回解析后的内容。 */
  private ErrorResponse assertError(HttpResponse<String> response, int status, String code)
      throws Exception {
    assertThat(response.statusCode()).isEqualTo(status);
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
        .readValue(response.body(), new TypeReference<java.util.Map<String, Object>>() {})
        .keySet();
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return TestNames.randomSuffix();
  }
}
