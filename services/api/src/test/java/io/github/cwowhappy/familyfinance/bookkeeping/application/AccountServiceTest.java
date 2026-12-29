package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountTotals;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateAccountRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateAccountRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountCategory;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountException;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.AccountBalanceDomainService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateQueryService;
import io.github.cwowhappy.familyfinance.currency.application.RateBasis;
import io.github.cwowhappy.familyfinance.currency.application.ResolvedRate;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 账户应用服务的用例编排（计划 Task 5）：权限判定的调用、有没有交易的来源、 期初检查的明细组装、update 里哪些聚合方法被调哪些没被调。
 *
 * <p>领域服务是真的（纯函数），仓储和 ledger 模块的应用服务用 Mockito 替身；聚合用真的实例， 要核对“调没调”的用例再包一层 spy。“今天”由固定的时钟给出： T0 是
 * UTC 的 18 点，账本时区（Asia/Shanghai）的今天是 2026-12-27。
 */
class AccountServiceTest {

  /** 用例里的 T0：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant T0 = Instant.parse("2026-12-26T18:00:00Z");

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

  private static final UUID USER = UUID.randomUUID();

  private static final UUID LEDGER = UUID.randomUUID();

  private final AccountRepository accounts = mock(AccountRepository.class);

  private final TransactionRepository transactions = mock(TransactionRepository.class);

  private final CategoryRepository categories = mock(CategoryRepository.class);

  private final LedgerAccessService ledgerAccess = mock(LedgerAccessService.class);

  private final LedgerService ledgerService = mock(LedgerService.class);

  private final CurrencyQueryService currencies = mock(CurrencyQueryService.class);

  private final ExchangeRateQueryService exchangeRates = mock(ExchangeRateQueryService.class);

  private AccountService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    service =
        new AccountService(
            accounts,
            transactions,
            categories,
            ledgerAccess,
            ledgerService,
            currencies,
            exchangeRates,
            new AccountBalanceDomainService(),
            new UuidV7Generator(clock),
            clock);
    when(ledgerService.getLedger(LEDGER))
        .thenReturn(
            new LedgerResponse(
                LEDGER,
                "我的账本",
                LedgerType.PERSONAL,
                "default",
                "CNY",
                List.of("CNY"),
                LedgerStatus.ACTIVE,
                T0,
                null));
    when(accounts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    // 币种字典与小数位（更正 7）：listAll 一次读出；同币种到本位币的分支返回 1、生效日期是“今天”
    when(currencies.listAll())
        .thenReturn(
            List.of(
                new CurrencyResponse("CNY", "人民币", "156", 2, "¥"),
                new CurrencyResponse("USD", "美元", "840", 2, "$"),
                new CurrencyResponse("JPY", "日元", "392", 0, "¥"),
                new CurrencyResponse("SGD", "新加坡元", "702", 2, "S$")));
    when(exchangeRates.rateToBase("CNY", "CNY", TODAY))
        .thenReturn(Optional.of(new ResolvedRate(BigDecimal.ONE, TODAY, RateBasis.ON_DATE)));
  }

  @Test
  @DisplayName("create 判写权限，get 和 list 判读权限（设计 2.5 节）")
  void permissionChecksPerUseCase() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    service.create(
        USER,
        LEDGER,
        new CreateAccountRequest("现金", null, null, null, null, null, null, null, null, null));
    verify(ledgerAccess).requireManageAccount(USER, LEDGER);

    UUID accountId =
        service
            .create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "工资卡", null, null, null, null, null, null, null, null, null))
            .id();
    when(accounts.findById(LEDGER, accountId)).thenReturn(Optional.of(cashAccount("工资卡", "0", 0)));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(false);
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(zeroSums(accountId));

    service.get(USER, LEDGER, accountId);
    verify(ledgerAccess).requireRead(USER, LEDGER);
    service.list(USER, LEDGER, false);
    verify(ledgerAccess, times(2)).requireRead(USER, LEDGER);
  }

  @Test
  @DisplayName("create 补上缺省值：储蓄卡、本位币、期初 0、期初日期今天、默认图标，排序接在最后（ACT-I11、I12）")
  void createFillsDefaults() {
    // 账本里已有一个排序 2 的账户：新建的取全部账户（含已归档）的最大值加 1
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(cashAccount("旧的", "0", 2)));

    service.create(
        USER,
        LEDGER,
        new CreateAccountRequest("工资卡", null, null, null, null, null, null, null, null, null));

    ArgumentCaptor<Account> captor = ArgumentCaptor.forClass(Account.class);
    verify(accounts).save(captor.capture());
    Account account = captor.getValue();
    assertThat(account.getType()).isEqualTo(AccountType.DEBIT_CARD);
    assertThat(account.getLedgerId()).isEqualTo(LEDGER);
    assertThat(account.getName()).isEqualTo("工资卡");
    assertThat(account.getCurrencyCode()).isEqualTo("CNY");
    assertThat(account.getIcon()).isEqualTo("debit-card");
    assertThat(account.getOpeningBalance().amount()).isEqualByComparingTo("0");
    assertThat(account.getOpeningDate()).isEqualTo(TODAY);
    assertThat(account.getSortOrder()).isEqualTo(3);
    assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(account.getCreatedBy()).contains(USER);
    assertThat(account.getCreditTerms()).isEmpty();
    assertThat(account.isActive()).isTrue();
    assertThat(account.category()).isEqualTo(AccountCategory.CASH);
  }

  @Test
  @DisplayName("账本里还没有账户时新建的排序是 0")
  void firstAccountSortsAtZero() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    service.create(
        USER,
        LEDGER,
        new CreateAccountRequest(
            "现金", AccountType.CASH, null, null, null, null, null, null, null, null));

    ArgumentCaptor<Account> captor = ArgumentCaptor.forClass(Account.class);
    verify(accounts).save(captor.capture());
    assertThat(captor.getValue().getSortOrder()).isZero();
  }

  @Test
  @DisplayName("币种不在账本启用的列表里：ACT_CURRENCY_NOT_ENABLED，不落库（FS-ACT-01）")
  void createRejectsCurrencyNotEnabled() {
    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "现金", AccountType.CASH, "USD", null, null, null, null, null, null, null)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_CURRENCY_NOT_ENABLED);
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("重名的预查在落库之前拦下（含已归档的账户，FS-ACT-01 异常第 1 条）")
  void createRejectsDuplicateNameBeforeSaving() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(cashAccount("工资卡", "0", 0)));

    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "工资卡", null, null, null, null, null, null, null, null, null)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_NAME_DUPLICATE);
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("并发的重名由唯一约束兜底，翻成 ACT_NAME_DUPLICATE（照 AuthService 的写法）")
  void createTranslatesConstraintViolationToDuplicateName() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());
    when(accounts.save(any()))
        .thenThrow(new DataIntegrityViolationException("ux_accounts_ledger_id_name"));

    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "工资卡", null, null, null, null, null, null, null, null, null)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_NAME_DUPLICATE);
  }

  @Test
  @DisplayName("信用卡缺条款：VALIDATION_FAILED，明细每个缺的字段一项 REQUIRED（ACT-I17）")
  void createRejectsCreditCardWithoutTerms() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "招行", AccountType.CREDIT_CARD, null, null, null, null, null, null, null, null)))
        .isInstanceOf(DomainException.class)
        .hasMessage("信用卡必须提供条款")
        .extracting(e -> ((DomainException) e).getDetails())
        .isEqualTo(
            List.of(
                new ErrorDetail("creditLimit", "REQUIRED", "额度必须提供"),
                new ErrorDetail("statementDay", "REQUIRED", "账单日必须提供"),
                new ErrorDetail("dueDay", "REQUIRED", "还款日必须提供")));
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("不是信用卡却带了条款：VALIDATION_FAILED、terms/UNEXPECTED（聚合唱同一出戏）")
  void createRejectsTermsOnNonCreditCard() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "现金",
                    AccountType.CASH,
                    null,
                    null,
                    null,
                    null,
                    new BigDecimal("10000"),
                    5,
                    25,
                    new BigDecimal("0.1"))))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode().code(),
            e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED.code(),
            List.of(new ErrorDetail("terms", "UNEXPECTED", "只有信用卡能带信用卡条款")));
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("新建时期初日期晚于今天也拦下：造好之后用同一遍 changeOpening 规则过（ACT-I18）")
  void createRejectsOpeningDateAfterToday() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.create(
                USER,
                LEDGER,
                new CreateAccountRequest(
                    "现金",
                    null,
                    null,
                    null,
                    null,
                    LocalDate.of(2026, 12, 28),
                    null,
                    null,
                    null,
                    null)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_OPENING_DATE_IN_FUTURE);
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("update 改类型或币种时把仓储查到的有没有交易传给聚合（ACT-R01、ACT-R02）")
  void updatePassesRepositoryAnswerToChangeTypeAndCurrency() {
    Account account = Mockito.spy(cashAccount("工资卡", "100", 0));
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(true);
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                account.getId(),
                new UpdateAccountRequest(
                    "新版工资卡",
                    AccountType.CREDIT_CARD,
                    "CNY",
                    null,
                    new BigDecimal("100"),
                    LocalDate.of(2026, 12, 1),
                    new BigDecimal("10000"),
                    5,
                    25,
                    null,
                    0)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_TYPE_OR_CURRENCY_LOCKED);
    verify(transactions).existsByAccount(LEDGER, account.getId());
    verify(account)
        .changeTypeAndCurrency(
            eq(AccountType.CREDIT_CARD), eq("CNY"), eq(true), any(CreditTerms.class), any());
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("类型和币种没变不调 changeTypeAndCurrency，期初没变不调 changeOpening：已归档的只改名称和图标也通过（ACT-I37）")
  void updateArchivedAccountKeepsNameAndIconOnly() {
    Account account = Mockito.spy(cashAccount("旧卡", "100", 0));
    account.archive(T0);
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(false);
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(zeroSums(accountId));

    AccountResponse response =
        service.update(
            USER,
            LEDGER,
            account.getId(),
            new UpdateAccountRequest(
                "新卡",
                AccountType.DEBIT_CARD,
                "CNY",
                "wallet",
                new BigDecimal("100"),
                LocalDate.of(2026, 12, 1),
                null,
                null,
                null,
                null,
                2));

    assertThat(response.name()).isEqualTo("新卡");
    assertThat(response.icon()).isEqualTo("wallet");
    assertThat(response.sortOrder()).isEqualTo(2);
    assertThat(response.status()).isEqualTo(AccountStatus.ARCHIVED);
    verify(account, never()).changeTypeAndCurrency(any(), any(), anyBoolean(), any(), any());
    verify(account, never()).changeOpening(any(), any(), any(), any(), any());
    verify(account).updateDetails(eq("新卡"), eq("wallet"), eq(2), isNull(), eq(T0));
    verify(accounts).save(account);
  }

  @Test
  @DisplayName("update 时改成别的账户的名称：ACT_NAME_DUPLICATE，账户没有变（ACT-I36）")
  void updateRejectsDuplicateName() {
    Account account = cashAccount("工资卡", "100", 0);
    Account other = cashAccount("奖金卡", "0", 1);
    when(accounts.findByIdForUpdate(LEDGER, account.getId())).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account, other));

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                account.getId(),
                new UpdateAccountRequest(
                    "奖金卡",
                    AccountType.DEBIT_CARD,
                    "CNY",
                    null,
                    new BigDecimal("100"),
                    LocalDate.of(2026, 12, 1),
                    null,
                    null,
                    null,
                    null,
                    0)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_NAME_DUPLICATE);
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("期初日期晚于最早的一笔：应用服务先拦下并组装明细，不再调 changeOpening（FS-ACT-02 异常第 1 条）")
  void updateAssemblesDetailsForOpeningAfterTransactions() {
    Account account = Mockito.spy(cashAccount("工资卡", "100", 0));
    UUID accountId = account.getId();
    UUID categoryId = UUID.randomUUID();
    UUID toAccountId = UUID.randomUUID();
    // 受影响的交易早于新的期初日期（12-11）：12-08 的支出和 12-09 的转账
    Transaction expense =
        recorded(LocalDate.of(2026, 12, 8), "30", TransactionType.EXPENSE, accountId, categoryId);
    Transaction transfer = transfer(LocalDate.of(2026, 12, 9), "20", accountId, toAccountId);
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(true);
    when(transactions.findEarliestTransactionDate(LEDGER, accountId))
        .thenReturn(Optional.of(LocalDate.of(2026, 12, 8)));
    // 替身里只有两笔，但总数是 6：总 message 要写明一共 6 笔（ACT-I33a 的口径）
    when(transactions.findAffectedByOpeningDate(LEDGER, accountId, LocalDate.of(2026, 12, 11), 5))
        .thenReturn(new TransactionPage(List.of(expense, transfer), 6));
    when(categories.findByLedgerIdAndId(LEDGER, categoryId))
        .thenReturn(Optional.of(category(categoryId, "餐饮")));
    Account toAccount = cashAccount("储蓄卡B", "0", 1);
    when(accounts.findById(LEDGER, toAccountId)).thenReturn(Optional.of(toAccount));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                account.getId(),
                new UpdateAccountRequest(
                    "工资卡",
                    AccountType.DEBIT_CARD,
                    "CNY",
                    null,
                    new BigDecimal("100"),
                    LocalDate.of(2026, 12, 11),
                    null,
                    null,
                    null,
                    null,
                    0)))
        .isInstanceOf(FundAccountException.class)
        .extracting(
            e -> ((FundAccountException) e).getErrorCode(),
            e -> ((FundAccountException) e).getMessage(),
            e -> ((FundAccountException) e).getDetails())
        .containsExactly(
            FundAccountErrorCode.ACT_OPENING_DATE_AFTER_TRANSACTIONS,
            "期初日期不能晚于已有的交易，一共 6 笔，列出最早的 5 笔",
            List.of(
                new ErrorDetail(
                    "openingDate", "TRANSACTION_AFTER_OPENING", "2026-12-08 支出 30.00 餐饮"),
                new ErrorDetail(
                    "openingDate", "TRANSACTION_AFTER_OPENING", "2026-12-09 转账 20.00 储蓄卡B")));
    verify(account, never()).changeOpening(any(), any(), any(), any(), any());
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("update 时并发的重名由唯一约束兜底，翻成 ACT_NAME_DUPLICATE（照 create 的写法）")
  void updateTranslatesConstraintViolationToDuplicateName() {
    Account account = cashAccount("工资卡", "100", 0);
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(false);
    when(accounts.save(any()))
        .thenThrow(new DataIntegrityViolationException("ux_accounts_ledger_id_name"));

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                accountId,
                new UpdateAccountRequest(
                    "新名",
                    AccountType.DEBIT_CARD,
                    "CNY",
                    null,
                    new BigDecimal("100"),
                    LocalDate.of(2026, 12, 1),
                    null,
                    null,
                    null,
                    null,
                    0)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_NAME_DUPLICATE);
  }

  @Test
  @DisplayName("update 把币种改成账本没启用的：ACT_CURRENCY_NOT_ENABLED，不改类型和币种（设计 2.1 节）")
  void updateRejectsCurrencyNotEnabled() {
    Account account = Mockito.spy(cashAccount("工资卡", "100", 0));
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(false);

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                accountId,
                new UpdateAccountRequest(
                    "工资卡",
                    AccountType.DEBIT_CARD,
                    "USD",
                    null,
                    new BigDecimal("100"),
                    LocalDate.of(2026, 12, 1),
                    null,
                    null,
                    null,
                    null,
                    0)))
        .isInstanceOf(FundAccountException.class)
        .extracting(e -> ((FundAccountException) e).getErrorCode())
        .isEqualTo(FundAccountErrorCode.ACT_CURRENCY_NOT_ENABLED);
    verify(ledgerService).getLedger(LEDGER);
    verify(account, never()).changeTypeAndCurrency(any(), any(), anyBoolean(), any(), any());
    verify(accounts, never()).save(any());
  }

  @Test
  @DisplayName("期初日期不晚于最早的一笔时把查到的日期传给 changeOpening（等于最早的一笔可以，ACT-I34）")
  void updateCallsChangeOpeningWithEarliestDate() {
    Account account = Mockito.spy(cashAccount("工资卡", "100", 0));
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    when(transactions.existsByAccount(LEDGER, accountId)).thenReturn(false);
    when(transactions.findEarliestTransactionDate(LEDGER, accountId))
        .thenReturn(Optional.of(LocalDate.of(2026, 12, 10)));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(zeroSums(accountId));

    service.update(
        USER,
        LEDGER,
        account.getId(),
        new UpdateAccountRequest(
            "工资卡",
            AccountType.DEBIT_CARD,
            "CNY",
            null,
            new BigDecimal("300"),
            LocalDate.of(2026, 12, 10),
            null,
            null,
            null,
            null,
            0));

    verify(account)
        .changeOpening(
            eq(new Money(new BigDecimal("300"), "CNY")),
            eq(LocalDate.of(2026, 12, 10)),
            eq(TODAY),
            eq(Optional.of(LocalDate.of(2026, 12, 10))),
            eq(T0));
    verify(accounts).save(account);
  }

  @Test
  @DisplayName("get 拼出余额和有没有交易，现金账户上信用卡的字段是空的（ACT-I24、ACT-I06 的口径）")
  void getAssemblesBalanceAndHasTransactions() {
    Account cash = cashAccount("工资卡", "100", 0);
    when(accounts.findById(LEDGER, cash.getId())).thenReturn(Optional.of(cash));
    when(transactions.existsByAccount(LEDGER, cash.getId())).thenReturn(true);
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                cash.getId(),
                new TransactionSums(
                    cash.getId(),
                    new BigDecimal("50"),
                    new BigDecimal("30"),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO)));

    AccountResponse response = service.get(USER, LEDGER, cash.getId());

    assertThat(response.balance()).isEqualByComparingTo("120");
    assertThat(response.hasTransactions()).isTrue();
    assertThat(response.outstanding()).isNull();
    assertThat(response.usedCredit()).isNull();
    assertThat(response.availableCredit()).isNull();
    assertThat(response.creditLimit()).isNull();
  }

  @Test
  @DisplayName("账户不在路径里的账本（另一个账本的、不存在的都一样）：404（设计 2.5 节）")
  void accountOutsidePathLedgerIsNotFound() {
    UUID missing = UUID.randomUUID();
    when(accounts.findById(LEDGER, missing)).thenReturn(Optional.empty());
    when(accounts.findByIdForUpdate(LEDGER, missing)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.get(USER, LEDGER, missing))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                missing,
                new UpdateAccountRequest(
                    "x",
                    AccountType.CASH,
                    "CNY",
                    null,
                    BigDecimal.ZERO,
                    TODAY,
                    null,
                    null,
                    null,
                    null,
                    0)))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    assertThatThrownBy(() -> service.archive(USER, LEDGER, missing))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    assertThatThrownBy(() -> service.unarchive(USER, LEDGER, missing))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  @Test
  @DisplayName("list 的合计含已归档的账户，items 按 includeArchived 决定（ACT-I06）")
  void listTotalsIncludeArchivedItemsFollowFlag() {
    Account cash = cashAccount("工资卡", "100", 0);
    Account archived = cashAccount("旧卡", "500", 3);
    archived.archive(T0);
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(cash, archived));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                cash.getId(),
                new TransactionSums(
                    cash.getId(),
                    new BigDecimal("50"),
                    new BigDecimal("30"),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO),
                archived.getId(),
                new TransactionSums(
                    archived.getId(),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO)));
    when(transactions.existsByAccount(LEDGER, cash.getId())).thenReturn(true);
    when(transactions.existsByAccount(LEDGER, archived.getId())).thenReturn(false);

    AccountListResponse withoutArchived = service.list(USER, LEDGER, false);
    assertThat(withoutArchived.items())
        .extracting(AccountResponse::id)
        .containsExactly(cash.getId());
    assertThat(withoutArchived.totals().cashBalance()).isEqualByComparingTo("620");
    assertThat(withoutArchived.totals().creditOutstanding()).isEqualByComparingTo("0");

    AccountListResponse withArchived = service.list(USER, LEDGER, true);
    assertThat(withArchived.items())
        .extracting(AccountResponse::id)
        .containsExactly(cash.getId(), archived.getId());
    assertThat(withArchived.items().get(1).status()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(withArchived.items().get(1).balance()).isEqualByComparingTo("500");
    assertThat(withArchived.totals().cashBalance()).isEqualByComparingTo("620");
  }

  @Test
  @DisplayName("list 的信用卡欠款合计照加负数，现金合计不变负（ACT-I06a）")
  void listTotalsAddNegativeCreditOutstanding() {
    Account credit = creditCard("招行", "-200", 0);
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(credit));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                credit.getId(),
                new TransactionSums(
                    credit.getId(),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO)));
    when(transactions.existsByAccount(LEDGER, credit.getId())).thenReturn(false);

    AccountTotals totals = service.list(USER, LEDGER, false).totals();

    assertThat(totals.creditOutstanding()).isEqualByComparingTo("-200");
    assertThat(totals.cashBalance()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("各项先折算再相加：900.00 + 3700.01 + 432.00 = 5032.01，C 的 baseBalance 是 3700.01（BAL-U01）")
  void listConvertsEachAccountThenAddsTotals() {
    // BAL-U01（需求 44、45；GR-16；设计 1.4.4 节）：汇率替身 USD 7.20（asOf 2026-12-29）、JPY 0.048、CNY 同币种 1；
    // 余额 A 900.00（CNY）、C 513.89（USD）、D 9000（JPY）
    Account a = cashAccount("现金A", "900.00", 0);
    Account c = cashAccount("美元现金C", "513.89", 1, "USD");
    Account d = cashAccount("日元现金D", "9000", 2, "JPY");
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a, c, d));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                a.getId(), zeroSumsFor(a.getId()),
                c.getId(), zeroSumsFor(c.getId()),
                d.getId(), zeroSumsFor(d.getId())));
    when(transactions.existsByAccount(eq(LEDGER), any(UUID.class))).thenReturn(false);
    when(exchangeRates.rateToBase("USD", "CNY", TODAY))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.20"), LocalDate.of(2026, 12, 29), RateBasis.ON_DATE)));
    when(exchangeRates.rateToBase("JPY", "CNY", TODAY))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("0.048"), LocalDate.of(2026, 12, 29), RateBasis.ON_DATE)));

    AccountListResponse response = service.list(USER, LEDGER, false);

    // 900.00 × 1 + 513.89 × 7.20（3700.008 → 3700.01）+ 9000 × 0.048（432.00）= 5032.01：先按本位币舍入再相加
    assertThat(response.totals().cashBalance()).isEqualByComparingTo("5032.01");
    assertThat(response.totals().creditOutstanding()).isEqualByComparingTo("0");
    assertThat(response.totals().unconvertedAccountNames()).isEmpty();
    AccountResponse cResponse = itemOf(response, c.getId());
    assertThat(cResponse.baseBalance()).isEqualByComparingTo("3700.01");
    assertThat(cResponse.baseBalanceAsOf()).isEqualTo(LocalDate.of(2026, 12, 29));
    // 同币种的 A：汇率是 1、baseBalanceAsOf 是今天
    AccountResponse aResponse = itemOf(response, a.getId());
    assertThat(aResponse.baseBalance()).isEqualByComparingTo("900");
    assertThat(aResponse.baseBalanceAsOf()).isEqualTo(TODAY);
    assertThat(itemOf(response, d.getId()).baseBalance()).isEqualByComparingTo("432");
  }

  @Test
  @DisplayName("折不出的账户 baseBalance 为空、不计入合计、名称进 unconvertedAccountNames（BAL-U02）")
  void unconvertibleAccountIsExcludedAndListedByName() {
    // BAL-U02（需求 45；设计 1.4.4 节）：BAL-U01 的 A、C、D 加 F（SGD，表外币种：fixed 网关抛异常、表里没有行），SGD→CNY 查不到
    Account a = cashAccount("现金A", "900.00", 0);
    Account c = cashAccount("美元现金C", "513.89", 1, "USD");
    Account d = cashAccount("日元现金D", "9000", 2, "JPY");
    Account f = cashAccount("新加坡现金F", "10.00", 3, "SGD");
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a, c, d, f));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                a.getId(), zeroSumsFor(a.getId()),
                c.getId(), zeroSumsFor(c.getId()),
                d.getId(), zeroSumsFor(d.getId()),
                f.getId(), zeroSumsFor(f.getId())));
    when(transactions.existsByAccount(eq(LEDGER), any(UUID.class))).thenReturn(false);
    when(exchangeRates.rateToBase("USD", "CNY", TODAY))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.20"), LocalDate.of(2026, 12, 29), RateBasis.ON_DATE)));
    when(exchangeRates.rateToBase("JPY", "CNY", TODAY))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("0.048"), LocalDate.of(2026, 12, 29), RateBasis.ON_DATE)));
    when(exchangeRates.rateToBase("SGD", "CNY", TODAY)).thenReturn(Optional.empty());

    AccountListResponse response = service.list(USER, LEDGER, false);

    // 900.00 + 3700.01 + 432.00 = 5032.01，F 的 10.00 不计入（按 1 计入了会是 5042.01）
    assertThat(response.totals().cashBalance()).isEqualByComparingTo("5032.01");
    assertThat(itemOf(response, f.getId()).baseBalance()).isNull();
    assertThat(itemOf(response, f.getId()).baseBalanceAsOf()).isNull();
    // 名称进未折算名单，次序照账户列表（这里只有一项）
    assertThat(response.totals().unconvertedAccountNames()).containsExactly("新加坡现金F");
  }

  @Test
  @DisplayName("信用卡折算的是欠款，计入 creditOutstanding 合计（更正 6；设计 1.4.4 节）")
  void creditCardConvertsItsOutstanding() {
    Account card = creditCard("美元招行", "200", 0, "USD");
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(card));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(Map.of(card.getId(), zeroSumsFor(card.getId())));
    when(transactions.existsByAccount(eq(LEDGER), any(UUID.class))).thenReturn(false);
    when(exchangeRates.rateToBase("USD", "CNY", TODAY))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.20"), LocalDate.of(2026, 12, 29), RateBasis.ON_DATE)));

    AccountListResponse response = service.list(USER, LEDGER, false);

    AccountResponse cardResponse = itemOf(response, card.getId());
    assertThat(cardResponse.outstanding()).isEqualByComparingTo("200");
    assertThat(cardResponse.balance()).isNull();
    assertThat(cardResponse.baseBalance()).isEqualByComparingTo("1440.00");
    assertThat(response.totals().creditOutstanding()).isEqualByComparingTo("1440.00");
    assertThat(response.totals().cashBalance()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("列表里同币种的账户汇率只查一次、币种字典只读一次（更正 7）")
  void rateAndDictionaryAreQueriedOncePerList() {
    Account a = cashAccount("美元现金A", "100.00", 0, "USD");
    Account g = cashAccount("美元现金G", "200.00", 1, "USD");
    Account b = cashAccount("现金B", "50.00", 2);
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a, g, b));
    when(transactions.summarizeByAccount(eq(LEDGER), anyCollection()))
        .thenReturn(
            Map.of(
                a.getId(), zeroSumsFor(a.getId()),
                g.getId(), zeroSumsFor(g.getId()),
                b.getId(), zeroSumsFor(b.getId())));
    when(transactions.existsByAccount(eq(LEDGER), any(UUID.class))).thenReturn(false);

    service.list(USER, LEDGER, false);

    verify(exchangeRates, times(1)).rateToBase(eq("USD"), eq("CNY"), any());
    verify(currencies, times(1)).listAll();
  }

  @Test
  @DisplayName("空账本的合计是 0.00、未折算名单是空数组（更正 9）")
  void emptyLedgerTotalsAreZeroWithEmptyNames() {
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of());

    AccountTotals totals = service.list(USER, LEDGER, false).totals();

    assertThat(totals.cashBalance()).isEqualByComparingTo("0");
    assertThat(totals.cashBalance().scale()).isEqualTo(2);
    assertThat(totals.creditOutstanding().scale()).isEqualTo(2);
    assertThat(totals.unconvertedAccountNames()).isEmpty();
  }

  /** 响应列表里按账户标识找一项。 */
  private static AccountResponse itemOf(AccountListResponse response, UUID accountId) {
    return response.items().stream()
        .filter(item -> item.id().equals(accountId))
        .findFirst()
        .orElseThrow(() -> new AssertionError("列表里没有账户：" + accountId));
  }

  @Test
  @DisplayName("archive 和 unarchive 先锁账户、调聚合、再保存")
  void archiveAndUnarchiveLockThenModify() {
    Account account = Mockito.spy(cashAccount("工资卡", "0", 0));
    UUID accountId = account.getId();
    when(accounts.findByIdForUpdate(LEDGER, accountId)).thenReturn(Optional.of(account));

    service.archive(USER, LEDGER, account.getId());
    verify(account).archive(T0);
    verify(accounts).save(account);

    service.unarchive(USER, LEDGER, account.getId());
    verify(account).unarchive(T0);
    verify(accounts, times(2)).save(account);
  }

  /** 造一个储蓄卡账户（真的聚合）：币种人民币，期初日期 2026-12-01。 */
  private static Account cashAccount(String name, String openingBalance, int sortOrder) {
    return cashAccount(name, openingBalance, sortOrder, "CNY");
  }

  /** 同上，币种由用例给（BAL-U 的外币账户）：期初余额和币种要一致。 */
  private static Account cashAccount(
      String name, String openingBalance, int sortOrder, String currency) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER,
        name,
        AccountType.DEBIT_CARD,
        currency,
        null,
        sortOrder,
        Money.of(openingBalance, currency),
        LocalDate.of(2026, 12, 1),
        null,
        USER,
        T0);
  }

  /** 造一个信用卡账户（真的聚合）：额度 10000，账单日 5、还款日 25。 */
  private static Account creditCard(String name, String opening, int sortOrder) {
    return creditCard(name, opening, sortOrder, "CNY");
  }

  /** 同上，币种由用例给（更正 6 的外币信用卡）。 */
  private static Account creditCard(String name, String opening, int sortOrder, String currency) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER,
        name,
        AccountType.CREDIT_CARD,
        currency,
        null,
        sortOrder,
        Money.of(opening, currency),
        LocalDate.of(2026, 12, 1),
        CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
        USER,
        T0);
  }

  /** 造一笔收入或支出（不落库）。 */
  private static Transaction recorded(
      LocalDate date, String amount, TransactionType type, UUID accountId, UUID categoryId) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER,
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
        false,
        null,
        null,
        USER,
        T0);
  }

  /** 造一笔转账（不落库）。 */
  private static Transaction transfer(LocalDate date, String amount, UUID from, UUID to) {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER,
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
        USER,
        T0);
  }

  /** 造一个支出分类（从预置的种子行复制）。 */
  private static Category category(UUID id, String name) {
    return Category.copyOfTemplate(
        id,
        LEDGER,
        new CategoryTemplateView(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            CategoryType.EXPENSE,
            name,
            false,
            false,
            1),
        T0);
  }

  /** 没有交易的账户的合计：四项全 0（summarizeByAccount 的口径）。 */
  private static Map<UUID, TransactionSums> zeroSums(UUID accountId) {
    return Map.of(accountId, zeroSumsFor(accountId));
  }

  /** 同上，单个账户的合计值（列表的替身拼 Map 用）。 */
  private static TransactionSums zeroSumsFor(UUID accountId) {
    return new TransactionSums(
        accountId, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
  }
}
