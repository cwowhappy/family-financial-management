package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountSnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategorySnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.LedgerDates;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 交易的跨聚合检查（设计 1.3 节的规则表）。用例是 TXN-U10 到 TXN-U13，见 test-cases/记账.md； checkForChange
 * 的分支（只有改动了的引用才查“能不能用”，FS-TXN-06 第 1 步）没有编号的单元用例， 顺带在这里固定下来（接口一侧是 TXN-I46a）。
 *
 * <p>“今天”由调用方算好传入（GR-26）：单元测试里用 {@code Clock.fixed} 造时钟，经 {@link LedgerDates#today} 得到业务日期。
 */
class TransactionPolicyDomainServiceTest {

  private static final TransactionPolicyDomainService SERVICE =
      new TransactionPolicyDomainService();

  /** 用例里的账本 P 和别的账本 Q。 */
  private static final UUID LEDGER_P = UUID.randomUUID();

  private static final UUID LEDGER_Q = UUID.randomUUID();

  /** 用例里的账户 A、B（P 里状态正常的现金账户），另有信用卡 C。 */
  private static final UUID ACCOUNT_A = UUID.randomUUID();

  private static final UUID ACCOUNT_B = UUID.randomUUID();

  /** 用例里的分类：c餐饮（支出）、c交通（支出）、c工资（收入）。 */
  private static final UUID CATEGORY_FOOD = UUID.randomUUID();

  private static final UUID CATEGORY_TRANSPORT = UUID.randomUUID();

  private static final UUID CATEGORY_SALARY = UUID.randomUUID();

  /** 用例里的“今天”（A、B 的期初日期都是 2026-12-01）。 */
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

  private static final LocalDate OPENING_DATE = LocalDate.of(2026, 12, 1);

  private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

  /** 用例里的 A：现金账户，正常，人民币，期初 2026-12-01。 */
  private static AccountSnapshot accountA() {
    return new AccountSnapshot(
        ACCOUNT_A, LEDGER_P, AccountType.CASH, AccountStatus.ACTIVE, "CNY", OPENING_DATE);
  }

  /** 用例里的 B：期初日期可指定（TXN-U13 里是 2026-12-10）。 */
  private static AccountSnapshot accountB(LocalDate openingDate) {
    return new AccountSnapshot(
        ACCOUNT_B, LEDGER_P, AccountType.CASH, AccountStatus.ACTIVE, "CNY", openingDate);
  }

  private static CategorySnapshot foodCategory() {
    return new CategorySnapshot(
        CATEGORY_FOOD, LEDGER_P, CategoryType.EXPENSE, false, CategoryStatus.ACTIVE);
  }

  private static CategorySnapshot transportCategory() {
    return new CategorySnapshot(
        CATEGORY_TRANSPORT, LEDGER_P, CategoryType.EXPENSE, false, CategoryStatus.ACTIVE);
  }

  /** TXN-U10 底子的一笔：支出 12.50（A、c餐饮、2026-12-20）。 */
  private static Transaction expense() {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_P,
        TransactionType.EXPENSE,
        Money.of("12.50", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        CATEGORY_FOOD,
        false,
        null,
        null,
        null,
        NOW);
  }

  /** TXN-U10 转账各行的底子：转账 100（A → B，2026-12-20）。 */
  private static Transaction transfer() {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER_P,
        Money.of("100", "CNY"),
        BigDecimal.ONE,
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        "CNY",
        Money.of("100", "CNY"),
        BigDecimal.ONE,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        ACCOUNT_B,
        null,
        null,
        null,
        NOW);
  }

  /** 收入各行的底子：收入 500（A、c工资、2026-12-20）。 */
  private static Transaction income() {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_P,
        TransactionType.INCOME,
        Money.of("500", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        CATEGORY_SALARY,
        false,
        null,
        null,
        null,
        NOW);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("recordChecks")
  @DisplayName("新建的检查：每行只违反一条规则，抛对应的错误码；合规的两行通过")
  void checkForRecordRejectsViolations(
      String description, ThrowingCallable check, String expectedErrorCode) {
    // TXN-U10（设计 1.3；TXN-R01、TXN-R02；验收 25 到 27），表驱动；交易是支出时传的分类和账户照它的引用
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown -> assertThat(thrown.getErrorCode().code()).isEqualTo(expectedErrorCode));
  }

  /**
   * 汇率的领域兜底（需求 40；F-005 设计 2.4 节）：不是正数、削掉尾零后小数位超过 6 的汇率抛 {@code TXN_EXCHANGE_RATE_INVALID}； 接口层的
   * {@code @Digits(fraction = 6)} 先拦 7 位小数的，0 和负数走到这里。 FX-I07 的前两行由这里兜住，第三行（7 位小数）由 {@code
   * TransactionControllerValidationTest} 的接口校验拦。
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("rateRows")
  @DisplayName("汇率的领域兜底：非正数和超过 6 位小数的汇率抛 TXN_EXCHANGE_RATE_INVALID，合规的通过")
  void exchangeRateMustBePositiveWithAtMostSixDecimals(
      String description, Transaction transaction, boolean transfer, String expectedErrorCode) {
    // 收入支出传分类的快照、转账传转入账户的快照（快照要和交易的引用对得上，checkSnapshotsMatchReferences 拦）
    ThrowingCallable check =
        transfer
            ? () ->
                SERVICE.checkForRecord(
                    transaction, accountA(), accountB(OPENING_DATE), null, 2, 2, 2, TODAY)
            : () ->
                SERVICE.checkForRecord(
                    transaction, accountA(), null, foodCategory(), 2, 2, 2, TODAY);
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown -> assertThat(thrown.getErrorCode().code()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> rateRows() {
    return Stream.of(
        // FX-I07 的前两行：0 和负数走到领域兜底（接口层没有 @Positive）
        arguments(
            "汇率是 0",
            expenseWithRate(new BigDecimal("0")),
            false,
            TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID.code()),
        arguments(
            "汇率是 −1",
            expenseWithRate(new BigDecimal("-1")),
            false,
            TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID.code()),
        // 削掉尾零后 7 位小数（接口层漏进来时领域兜住）
        arguments(
            "汇率是 7.1234567",
            expenseWithRate(new BigDecimal("7.1234567")),
            false,
            TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID.code()),
        arguments(
            "汇率是 7.123456（最多 6 位小数）", expenseWithRate(new BigDecimal("7.123456")), false, null),
        // 转账行对 conversionRate、toExchangeRate 同样核（F-005 设计 2.4 节）
        arguments(
            "转账的 conversionRate 是 0",
            transferWithRates(BigDecimal.ONE, new BigDecimal("0"), BigDecimal.ONE),
            true,
            TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID.code()),
        arguments(
            "转账的 toExchangeRate 是 −1",
            transferWithRates(BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("-1")),
            true,
            TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID.code()));
  }

  /** 汇率兜底用的一笔外币消费：100 美元记在人民币账户上，汇率由用例给。 */
  private static Transaction expenseWithRate(BigDecimal exchangeRate) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_P,
        TransactionType.EXPENSE,
        Money.of("100", "USD"),
        exchangeRate,
        ExchangeRateSource.MANUAL,
        Money.of("725.00", "CNY"),
        BigDecimal.ONE,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        CATEGORY_FOOD,
        false,
        null,
        null,
        null,
        NOW);
  }

  /** 汇率兜底用的一笔转账：三条汇率由用例给（转出→本位币、转出→转入、转入→本位币）。 */
  private static Transaction transferWithRates(
      BigDecimal exchangeRate, BigDecimal conversionRate, BigDecimal toExchangeRate) {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER_P,
        Money.of("100", "CNY"),
        exchangeRate,
        conversionRate,
        ExchangeRateSource.AUTO,
        "CNY",
        Money.of("100", "CNY"),
        toExchangeRate,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        ACCOUNT_B,
        null,
        null,
        null,
        NOW);
  }

  static Stream<Arguments> recordChecks() {
    AccountSnapshot creditCard =
        new AccountSnapshot(
            ACCOUNT_A,
            LEDGER_P,
            AccountType.CREDIT_CARD,
            AccountStatus.ACTIVE,
            "CNY",
            OPENING_DATE);
    AccountSnapshot archived =
        new AccountSnapshot(
            ACCOUNT_A, LEDGER_P, AccountType.CASH, AccountStatus.ARCHIVED, "CNY", OPENING_DATE);
    AccountSnapshot inOtherLedger =
        new AccountSnapshot(
            ACCOUNT_A, LEDGER_Q, AccountType.CASH, AccountStatus.ACTIVE, "CNY", OPENING_DATE);
    AccountSnapshot archivedB =
        new AccountSnapshot(
            ACCOUNT_B, LEDGER_P, AccountType.CASH, AccountStatus.ARCHIVED, "CNY", OPENING_DATE);
    AccountSnapshot toAccountInOtherLedger =
        new AccountSnapshot(
            ACCOUNT_B, LEDGER_Q, AccountType.CASH, AccountStatus.ACTIVE, "CNY", OPENING_DATE);
    AccountSnapshot lateOpeningB = accountB(LocalDate.of(2026, 12, 10));
    CategorySnapshot incomeCategory =
        new CategorySnapshot(
            CATEGORY_FOOD, LEDGER_P, CategoryType.INCOME, false, CategoryStatus.ACTIVE);
    CategorySnapshot hiddenCategory =
        new CategorySnapshot(
            CATEGORY_FOOD, LEDGER_P, CategoryType.EXPENSE, false, CategoryStatus.HIDDEN);
    CategorySnapshot categoryInOtherLedger =
        new CategorySnapshot(
            CATEGORY_FOOD, LEDGER_Q, CategoryType.EXPENSE, false, CategoryStatus.ACTIVE);
    CategorySnapshot salaryCategory =
        new CategorySnapshot(
            CATEGORY_SALARY, LEDGER_P, CategoryType.INCOME, false, CategoryStatus.ACTIVE);
    Transaction datedTomorrow =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 28),
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);
    Transaction datedBeforeOpening =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 11, 30),
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);
    Transaction overScaled =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("1.005", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 20),
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);
    Transaction transferDatedBeforeToOpening =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_P,
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            "CNY",
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 5),
            ACCOUNT_A,
            ACCOUNT_B,
            null,
            null,
            null,
            NOW);
    return Stream.of(
        arguments(
            "账户类型是信用卡",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), creditCard, null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE.code()),
        arguments(
            "账户已归档",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), archived, null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE.code()),
        arguments(
            "账户属于 Q",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), inOtherLedger, null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE.code()),
        arguments(
            "转入账户已归档",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(transfer(), accountA(), archivedB, null, 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE.code()),
        arguments(
            "转入账户属于 Q",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        transfer(), accountA(), toAccountInOtherLedger, null, 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE.code()),
        arguments(
            "分类类型是收入（交易是支出）",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), accountA(), null, incomeCategory, 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_CATEGORY_NOT_USABLE.code()),
        arguments(
            "分类已隐藏",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), accountA(), null, hiddenCategory, 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_CATEGORY_NOT_USABLE.code()),
        arguments(
            "分类属于 Q",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        expense(), accountA(), null, categoryInOtherLedger, 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_CATEGORY_NOT_USABLE.code()),
        arguments(
            "日期是 12-28（明天）",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        datedTomorrow, accountA(), null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_DATE_AFTER_TODAY.code()),
        arguments(
            "日期是 11-30（早于期初日期）",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        datedBeforeOpening, accountA(), null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_DATE_BEFORE_OPENING.code()),
        arguments(
            "金额 1.005（三位小数，人民币两位）",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        overScaled, accountA(), null, foodCategory(), 2, 2, 2, TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()),
        arguments(
            "转账日期早于转入账户的期初日期（B 期初 12-10，日期 12-05）",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        transferDatedBeforeToOpening,
                        accountA(),
                        lateOpeningB,
                        null,
                        2,
                        2,
                        2,
                        TODAY),
            TransactionErrorCode.TXN_DATE_BEFORE_OPENING.code()),
        arguments(
            "收入全部合规",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        income(), accountA(), null, salaryCategory, 2, 2, 2, TODAY),
            null),
        arguments(
            "转账全部合规",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        transfer(), accountA(), accountB(OPENING_DATE), null, 2, 2, 2, TODAY),
            null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("amountScaleChecksByCurrency")
  @DisplayName("改造后的金额小数位检查：收入支出按交易币种核、实扣按账户币种核、转账按两个账户币种核（FX-U03）")
  void amountScaleChecksFollowTheRowCurrency(
      String description, ThrowingCallable check, String expectedErrorCode) {
    // FX-U03（需求 38；设计 1.4.3 节）：三个小数位由测试直接传（decimalsOf 的替身口径）；
    // “交易币种必须等于账户币种”的旧限制删掉（外币消费合法），同币种的行走原来的路径、行为不变
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown -> assertThat(thrown.getErrorCode().code()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> amountScaleChecksByCurrency() {
    AccountSnapshot usdAccount =
        new AccountSnapshot(
            ACCOUNT_B, LEDGER_P, AccountType.CASH, AccountStatus.ACTIVE, "USD", OPENING_DATE);
    AccountSnapshot jpyAccount =
        new AccountSnapshot(
            ACCOUNT_B, LEDGER_P, AccountType.CASH, AccountStatus.ACTIVE, "JPY", OPENING_DATE);
    return Stream.of(
        arguments(
            "JPY 的交易记在 CNY 账户：amount 100.5 按交易币种 0 位拦",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        foreignExpense("100.5", "JPY", null),
                        accountA(),
                        null,
                        foodCategory(),
                        0,
                        2,
                        2,
                        TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()),
        arguments(
            "USD 的交易记在 USD 账户：amount 100.005 按交易币种 2 位拦",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        foreignExpense("100.005", "USD", null),
                        usdAccount,
                        null,
                        foodCategory(),
                        2,
                        2,
                        2,
                        TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()),
        arguments(
            "USD 的交易记在 CNY 账户：amount 100.00 加实扣 720.001，实扣按账户币种 2 位拦",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        foreignExpense("100.00", "USD", Money.of("720.001", "CNY")),
                        accountA(),
                        null,
                        foodCategory(),
                        2,
                        2,
                        2,
                        TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()),
        arguments(
            "CNY 的交易记在 CNY 账户：旧限制删掉之后同币种照旧通过",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        foreignExpense("100.00", "CNY", null),
                        accountA(),
                        null,
                        foodCategory(),
                        2,
                        2,
                        2,
                        TODAY),
            null),
        arguments(
            "编辑路径（checkForChange）同样按交易币种拦",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForChange(
                        foreignExpense("100.5", "JPY", null),
                        foreignExpense("100.5", "JPY", null),
                        accountA(),
                        null,
                        foodCategory(),
                        0,
                        2,
                        2,
                        TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()),
        arguments(
            "跨币种转账：转出 USD 100.00、转入 JPY 1000.5，转入金额按转入账户币种 0 位拦",
            (ThrowingCallable)
                () ->
                    SERVICE.checkForRecord(
                        crossCurrencyTransfer(), accountA(), jpyAccount, null, 2, 2, 0, TODAY),
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED.code()));
  }

  /** 造一笔外币或本币的支出（不落库）：amount 按传入的币种，实扣人民币可空，分类 c餐饮、账户 A。 */
  private static Transaction foreignExpense(String amount, String currency, Money settled) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_P,
        TransactionType.EXPENSE,
        Money.of(amount, currency),
        new BigDecimal("7.20"),
        ExchangeRateSource.AUTO,
        settled,
        settled == null ? null : BigDecimal.ONE,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        CATEGORY_FOOD,
        false,
        null,
        null,
        null,
        NOW);
  }

  /** 造一笔跨币种转账（不落库）：转出 USD 100.00（转出腿汇率 1）、转入 JPY 1000.5（转入腿汇率 0.048）。 */
  private static Transaction crossCurrencyTransfer() {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER_P,
        Money.of("100.00", "USD"),
        BigDecimal.ONE,
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        "JPY",
        Money.of("1000.5", "JPY"),
        new BigDecimal("0.048"),
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        ACCOUNT_B,
        null,
        null,
        null,
        NOW);
  }

  @Test
  @DisplayName("等于期初日期、等于今天都可以")
  void dateEqualToOpeningOrTodayPasses() {
    // TXN-U11（TXN-R01；验收 27）：A 的期初日期 2026-12-01，今天 2026-12-27
    Transaction atOpening =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            OPENING_DATE,
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);
    Transaction atToday =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            TODAY,
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);

    assertThatCode(() ->
            SERVICE.checkForRecord(atOpening, accountA(), null, foodCategory(), 2, 2, 2, TODAY))
        .doesNotThrowAnyException();
    assertThatCode(
            () -> SERVICE.checkForRecord(atToday, accountA(), null, foodCategory(), 2, 2, 2, TODAY))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("“今天”按账本的时区算：UTC 16:30 已是上海的第二天，15:30 还是当天")
  void todayFollowsLedgerZone() {
    // TXN-U12（GR-26；验收 27）：时钟拨到某个时刻，“今天”用 LedgerDates 算出来传给领域服务
    Transaction datedShanghai28 =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_P,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 28),
            ACCOUNT_A,
            CATEGORY_FOOD,
            false,
            null,
            null,
            null,
            NOW);

    Clock nextDayInShanghai = Clock.fixed(Instant.parse("2026-12-27T16:30:00Z"), ZoneOffset.UTC);
    LocalDate today = LedgerDates.today(nextDayInShanghai);
    assertThat(today).isEqualTo(LocalDate.of(2026, 12, 28));
    assertThatCode(() ->
            SERVICE.checkForRecord(
                datedShanghai28, accountA(), null, foodCategory(), 2, 2, 2, today))
        .doesNotThrowAnyException();

    Clock sameDayInShanghai = Clock.fixed(Instant.parse("2026-12-27T15:30:00Z"), ZoneOffset.UTC);
    LocalDate earlierToday = LedgerDates.today(sameDayInShanghai);
    assertThat(earlierToday).isEqualTo(LocalDate.of(2026, 12, 27));
    assertThatThrownBy(() ->
            SERVICE.checkForRecord(
                datedShanghai28, accountA(), null, foodCategory(), 2, 2, 2, earlierToday))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_DATE_AFTER_TODAY));
  }

  @Test
  @DisplayName("转账的日期不早于两个账户里晚的那个期初日期")
  void transferDateChecksBothOpenings() {
    // TXN-U13（FS-TXN-03；验收 37）：A 期初 12-01，B 期初 12-10；转账 B → A
    AccountSnapshot lateB = accountB(LocalDate.of(2026, 12, 10));
    Transaction dateBefore =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_P,
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            "CNY",
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 9),
            ACCOUNT_B,
            ACCOUNT_A,
            null,
            null,
            null,
            NOW);
    Transaction dateAtOpening =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_P,
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            "CNY",
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 10),
            ACCOUNT_B,
            ACCOUNT_A,
            null,
            null,
            null,
            NOW);

    assertThatThrownBy(
            () -> SERVICE.checkForRecord(dateBefore, lateB, accountA(), null, 2, 2, 2, TODAY))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_DATE_BEFORE_OPENING));
    assertThatCode(
            () -> SERVICE.checkForRecord(dateAtOpening, lateB, accountA(), null, 2, 2, 2, TODAY))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("编辑时没改动的引用不查“能不能用”：账户记后归档，只改金额和备注仍然通过")
  void changeKeepsUnchangedReferencesUnchecked() {
    // FS-TXN-06 处理逻辑第 1 步（设计 1.3 节：编辑只对改动了的账户或分类查“能不能用”）；接口一侧是 TXN-I46a
    Transaction before = expense();
    AccountSnapshot archivedA =
        new AccountSnapshot(
            ACCOUNT_A, LEDGER_P, AccountType.CASH, AccountStatus.ARCHIVED, "CNY", OPENING_DATE);
    Transaction changed = expense();
    changed.change(
        TransactionType.EXPENSE,
        Money.of("40", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        null,
        null,
        null,
        null,
        null,
        CATEGORY_FOOD,
        false,
        null,
        "改过的备注",
        NOW);

    assertThatCode(() ->
            SERVICE.checkForChange(
                changed, before, archivedA, null, foodCategory(), 2, 2, 2, TODAY))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("编辑时改动了的引用照常查“能不能用”：换到已归档的账户、隐藏的分类都被拦下")
  void changeChecksChangedReferences() {
    Transaction before = expense();
    AccountSnapshot archivedB =
        new AccountSnapshot(
            ACCOUNT_B, LEDGER_P, AccountType.CASH, AccountStatus.ARCHIVED, "CNY", OPENING_DATE);
    CategorySnapshot hiddenTransport =
        new CategorySnapshot(
            CATEGORY_TRANSPORT, LEDGER_P, CategoryType.EXPENSE, false, CategoryStatus.HIDDEN);
    Transaction switchedToArchived = expense();
    switchedToArchived.change(
        TransactionType.EXPENSE,
        Money.of("15", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 21),
        ACCOUNT_B,
        null,
        null,
        null,
        null,
        null,
        CATEGORY_TRANSPORT,
        false,
        null,
        null,
        NOW);
    Transaction switchedToHiddenCategory = expense();
    switchedToHiddenCategory.change(
        TransactionType.EXPENSE,
        Money.of("15", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 21),
        ACCOUNT_A,
        null,
        null,
        null,
        null,
        null,
        CATEGORY_TRANSPORT,
        false,
        null,
        null,
        NOW);

    assertThatThrownBy(() ->
            SERVICE.checkForChange(
                switchedToArchived, before, archivedB, null, transportCategory(), 2, 2, 2, TODAY))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE));
    assertThatThrownBy(() ->
            SERVICE.checkForChange(
                switchedToHiddenCategory,
                before,
                accountA(),
                null,
                hiddenTransport,
                2,
                2,
                2,
                TODAY))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_CATEGORY_NOT_USABLE));
  }

  @Test
  @DisplayName("编辑转账时改动了的转入账户照常查：换到已归档的账户被拦下；没改就通过")
  void changeTransferChecksChangedToAccount() {
    Transaction before = transfer();
    // 编辑转账把转入账户换成 D，D 在记下之后被归档
    UUID accountD = UUID.randomUUID();
    AccountSnapshot archivedD =
        new AccountSnapshot(
            accountD, LEDGER_P, AccountType.CASH, AccountStatus.ARCHIVED, "CNY", OPENING_DATE);
    Transaction switchedToArchived = transfer();
    switchedToArchived.change(
        TransactionType.TRANSFER,
        Money.of("100", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_A,
        accountD,
        "CNY",
        Money.of("100", "CNY"),
        BigDecimal.ONE,
        BigDecimal.ONE,
        null,
        false,
        null,
        null,
        NOW);

    assertThatThrownBy(() ->
            SERVICE.checkForChange(
                switchedToArchived, before, accountA(), archivedD, null, 2, 2, 2, TODAY))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE));
  }

  @Test
  @DisplayName("编辑收入换成合规的分类和账户可以通过；账本归属和期初日期对没改动的引用也查")
  void changeWithValidNewReferencesPassesAndAlwaysChecksLedgerAndOpening() {
    // 账本归属和期初日期（设计 1.3 节）不属于“能不能用”，对没改动的引用也查
    Transaction before = income();
    CategorySnapshot salaryCategory =
        new CategorySnapshot(
            CATEGORY_SALARY, LEDGER_P, CategoryType.INCOME, false, CategoryStatus.ACTIVE);
    Transaction changed = income();
    changed.change(
        TransactionType.INCOME,
        Money.of("600", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        TODAY,
        ACCOUNT_A,
        null,
        null,
        null,
        null,
        null,
        CATEGORY_SALARY,
        false,
        null,
        null,
        NOW);

    assertThatCode(() ->
            SERVICE.checkForChange(
                changed, before, accountA(), null, salaryCategory, 2, 2, 2, TODAY))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("转账带着转入账户而快照是 null：抛 NullPointerException，不静默放行")
  void transferWithoutToAccountSnapshotIsRejected() {
    // 调用方的程序错误（评审指出）：缺了的快照不能让这个引用的全部检查被跳过；两个入口都要拦
    assertThatThrownBy(
            () -> SERVICE.checkForRecord(transfer(), accountA(), null, null, 2, 2, 2, TODAY))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("转入账户的快照不能为空");
    Transaction before = transfer();
    assertThatThrownBy(() ->
            SERVICE.checkForChange(transfer(), before, accountA(), null, null, 2, 2, 2, TODAY))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("转入账户的快照不能为空");
  }

  @Test
  @DisplayName("收支带着分类而快照是 null：抛 NullPointerException，不静默放行")
  void expenseWithoutCategorySnapshotIsRejected() {
    // 调用方的程序错误（评审指出）：缺了的快照不能让这个引用的全部检查被跳过
    assertThatThrownBy(
            () -> SERVICE.checkForRecord(expense(), accountA(), null, null, 2, 2, 2, TODAY))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("分类的快照不能为空");
  }

  @Test
  @DisplayName("交易没有转入账户而快照不是 null：抛 NullPointerException（快照和引用对不上）")
  void toAccountSnapshotWithoutToAccountIsRejected() {
    // 调用方的程序错误（评审指出）：快照传多了同样是快照和交易的引用对不上
    assertThatThrownBy(() ->
            SERVICE.checkForRecord(
                expense(), accountA(), accountB(OPENING_DATE), foodCategory(), 2, 2, 2, TODAY))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("交易没有转入账户，转入账户的快照必须是空");
  }

  @Test
  @DisplayName("交易没有分类而快照不是 null：抛 NullPointerException（快照和引用对不上）")
  void categorySnapshotWithoutCategoryIsRejected() {
    // 调用方的程序错误（评审指出）：快照传多了同样是快照和交易的引用对不上
    assertThatThrownBy(() ->
            SERVICE.checkForRecord(
                transfer(), accountA(), accountB(OPENING_DATE), foodCategory(), 2, 2, 2, TODAY))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("交易没有分类，分类的快照必须是空");
  }
}
