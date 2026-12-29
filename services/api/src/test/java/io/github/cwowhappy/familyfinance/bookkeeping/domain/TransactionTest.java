package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 交易的聚合。用例是 TXN-U01 到 TXN-U09（TXN-U10 到 TXN-U13 是跨聚合的检查，见 TransactionPolicyDomainServiceTest），见
 * test-cases/记账.md。
 */
class TransactionTest {

  /** 用例里的账本 P。 */
  private static final UUID LEDGER_ID = UUID.randomUUID();

  /** 用例里的账户 A、B。 */
  private static final UUID ACCOUNT_A = UUID.randomUUID();

  private static final UUID ACCOUNT_B = UUID.randomUUID();

  /** 用例里的分类：c餐饮（支出）、c交通（支出）、c工资（收入）、c收回借款（收入、带本金往来标记）。 */
  private static final UUID CATEGORY_FOOD = UUID.randomUUID();

  private static final UUID CATEGORY_TRANSPORT = UUID.randomUUID();

  private static final UUID CATEGORY_SALARY = UUID.randomUUID();

  private static final UUID CATEGORY_LEND_RECOVER = UUID.randomUUID();

  /** 用例里的记账人 zhang、li。 */
  private static final UUID ZHANG = UUID.randomUUID();

  private static final UUID LI = UUID.randomUUID();

  /** 记账的时刻 T0；T1、T2 是后面的修改和删除时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  private static final Instant T2 = Instant.parse("2026-06-03T00:00:00Z");

  /** TXN-U01 的一笔：支出 12.50（A、c餐饮、2026-12-20、“午饭”）。 */
  private static Transaction lunchExpense() {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_ID,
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
        "午饭",
        ZHANG,
        T0);
  }

  /** TXN-U08 的底子：收入 500（c工资、不带本金往来标记）。 */
  private static Transaction salaryIncome() {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_ID,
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
        ZHANG,
        T0);
  }

  @Test
  @DisplayName("记一笔支出：类型、金额、汇率、本位币金额、来源和各字段都按传入的值")
  void recordExpenseKeepsAllFields() {
    // TXN-U01（FS-TXN-01 处理逻辑第 2、3、4 步；BR-12；验收 29）：分类不带本金往来标记，本金金额为空
    Transaction transaction = lunchExpense();

    assertThat(transaction.getId()).isNotNull();
    assertThat(transaction.getLedgerId()).isEqualTo(LEDGER_ID);
    assertThat(transaction.getType()).isEqualTo(TransactionType.EXPENSE);
    assertThat(transaction.getAmount().compareTo(Money.of("12.50", "CNY"))).isZero();
    assertThat(transaction.getExchangeRate()).isEqualByComparingTo("1");
    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("12.50");
    assertThat(transaction.getPrincipalAmount()).isEmpty();
    assertThat(transaction.getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    assertThat(transaction.getAccountId()).isEqualTo(ACCOUNT_A);
    assertThat(transaction.getCategoryId()).contains(CATEGORY_FOOD);
    assertThat(transaction.getToAccountId()).isEmpty();
    assertThat(transaction.getNote()).contains("午饭");
    assertThat(transaction.getSource()).isEqualTo(TransactionSource.MANUAL);
    assertThat(transaction.getCreatedBy()).contains(ZHANG);
    assertThat(transaction.getCreatedAt()).isEqualTo(T0);
    assertThat(transaction.getUpdatedAt()).isEqualTo(T0);
    assertThat(transaction.isDeleted()).isFalse();
    assertThat(transaction.getDeletedAt()).isEmpty();
    assertThat(transaction.getDeletedBy()).isEmpty();
  }

  @Test
  @DisplayName("记一笔带本金往来标记的收入：本金金额等于金额")
  void recordIncomeWithPrincipalFlowMarksPrincipalAmount() {
    // TXN-U02（FS-TXN-01 处理逻辑第 3 步；GR-10；验收 29、33）：分类 c收回借款 带本金往来标记
    Transaction transaction =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.INCOME,
            Money.of("500", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 20),
            ACCOUNT_A,
            CATEGORY_LEND_RECOVER,
            true,
            null,
            null,
            ZHANG,
            T0);

    assertThat(transaction.getType()).isEqualTo(TransactionType.INCOME);
    assertThat(transaction.getPrincipalAmount()).isPresent();
    assertThat(transaction.getPrincipalAmount().orElseThrow()).isEqualByComparingTo("500");
    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("500.00");
    assertThat(transaction.getNote()).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("baseAmountsAfterRounding")
  @DisplayName("本位币金额 = 金额 × 汇率，HALF_UP 保留两位；汇率和本位币金额都不变号")
  void baseAmountIsAmountTimesRateHalfUp(
      String description, String amount, String exchangeRate, String expectedBaseAmount) {
    // TXN-U03（GR-13；数据模型 3.6；验收 29），表驱动；后三行的汇率不是 1，跨币种随 F-005
    Transaction transaction =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.EXPENSE,
            Money.of(amount, "CNY"),
            new BigDecimal(exchangeRate),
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
            ZHANG,
            T0);

    assertThat(transaction.getBaseAmount())
        .as("金额 %s × 汇率 %s 的本位币金额", amount, exchangeRate)
        .isEqualByComparingTo(expectedBaseAmount);
    assertThat(transaction.getBaseAmount().signum()).isPositive();
    assertThat(transaction.getExchangeRate().signum()).isPositive();
  }

  static Stream<Arguments> baseAmountsAfterRounding() {
    return Stream.of(
        arguments("12.50 × 1", "12.50", "1", "12.50"),
        arguments("0.01 × 1", "0.01", "1", "0.01"),
        arguments("999999.99 × 1", "999999.99", "1", "999999.99"),
        arguments("12.50 × 1.005", "12.50", "1.005", "12.56"),
        arguments("0.01 × 1.005", "0.01", "1.005", "0.01"),
        arguments("12.34 × 1.333", "12.34", "1.333", "16.45"));
  }

  @Test
  @DisplayName("外币消费记一笔：原币金额、汇率、实扣金额和汇率来源都原样保存，本位币金额 = 实扣 × 账户币种→本位币（FX-U01）")
  void recordForeignCurrencyExpenseKeepsSettledAmountAndRateSource() {
    // FX-U01（需求 23、24；决策 05；设计 1.4.1 节）：实扣非空时 base_amount = settled × settledToBaseRate
    // （账户币种→本位币的汇率由应用服务取好传入，这里是 1——账户 B 就是本位币账户），不再等于 amount × exchange_rate
    Transaction auto =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.EXPENSE,
            Money.of("100.00", "USD"),
            new BigDecimal("7.20"),
            ExchangeRateSource.AUTO,
            Money.of("720.00", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 29),
            ACCOUNT_B,
            CATEGORY_FOOD,
            false,
            null,
            null,
            ZHANG,
            T0);
    assertThat(auto.getAmount().compareTo(Money.of("100.00", "USD"))).isZero();
    assertThat(auto.getExchangeRate()).isEqualByComparingTo("7.20");
    assertThat(auto.getSettledAmount())
        .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("720.00"));
    assertThat(auto.getBaseAmount()).isEqualByComparingTo("720.00");
    assertThat(auto.getExchangeRateSource()).isEqualTo(ExchangeRateSource.AUTO);
    assertThat(auto.getRelatedTransactionId()).as("record 建出来的行没有关联交易").isEmpty();

    Transaction manual =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.EXPENSE,
            Money.of("100.00", "USD"),
            new BigDecimal("7.25"),
            ExchangeRateSource.MANUAL,
            Money.of("725.00", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 29),
            ACCOUNT_B,
            CATEGORY_FOOD,
            false,
            null,
            null,
            ZHANG,
            T0);
    assertThat(manual.getExchangeRateSource()).isEqualTo(ExchangeRateSource.MANUAL);
    assertThat(manual.getExchangeRate()).isEqualByComparingTo("7.25");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("applyAmountBranches")
  @DisplayName("applyAmount 的分支：有实扣按实扣折本位币、没有按金额 × 汇率，都按本位币的小数位舍入（FX-U02）")
  void applyAmountFollowsBranches(
      String description,
      String amount,
      String exchangeRate,
      String settledAmount,
      int baseCurrencyDecimals,
      String expectedBaseAmount) {
    // FX-U02（需求 24；决策 05、09；设计 1.4.1 节）：折算的小数位不再写死两位，由调用方按本位币的小数位传入
    Transaction transaction =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.EXPENSE,
            Money.of(amount, "USD"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            settledAmount == null ? null : Money.of(settledAmount, "CNY"),
            settledAmount == null ? null : BigDecimal.ONE,
            baseCurrencyDecimals,
            LocalDate.of(2026, 12, 29),
            ACCOUNT_B,
            CATEGORY_FOOD,
            false,
            null,
            null,
            ZHANG,
            T0);

    assertThat(transaction.getBaseAmount())
        .as(description)
        .isEqualByComparingTo(expectedBaseAmount);
  }

  static Stream<Arguments> applyAmountBranches() {
    return Stream.of(
        arguments("同币种无实扣：100 × 1 = 100.00", "100", "1", null, 2, "100.00"),
        arguments("有实扣按实扣算：720.50 × 1 = 720.50", "100", "1", "720.50", 2, "720.50"),
        arguments("实扣按 0 位小数的本位币舍入：720.50 → 721", "100", "1", "720.50", 0, "721"),
        arguments("无实扣按金额 × 汇率算，0 位下舍入：100.50 × 1 → 101", "100.50", "1", null, 0, "101"));
  }

  @Test
  @DisplayName("转账两腿各算进本位币金额：base_amount = 金额 × 汇率、to_base_amount = 转入金额 × 转入腿汇率（FX-U02）")
  void transferComputesBaseAmountsForBothLegs() {
    // FX-U02（设计 1.4.1 节）：transfer 的 exchangeRate 是“本行金额的币种→本位币”，表单上那条转出→转入在 conversionRate；
    // toExchangeRate 是转入币种→本位币
    Transaction transaction =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            "JPY",
            Money.of("1000", "JPY"),
            new BigDecimal("0.048"),
            2,
            LocalDate.of(2026, 12, 20),
            ACCOUNT_A,
            ACCOUNT_B,
            null,
            null,
            ZHANG,
            T0);

    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("100.00");
    assertThat(transaction.getToBaseAmount())
        .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("48.00"));
    assertThat(transaction.getToCurrency()).contains("JPY");
    assertThat(transaction.getToAmount())
        .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("1000"));
    assertThat(transaction.getConversionRate())
        .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("1"));
    assertThat(transaction.getSettledAmount()).as("转账行没有实扣金额").isEmpty();
    assertThat(transaction.getRelatedTransactionId()).as("transfer 建出来的行没有关联交易").isEmpty();
  }

  @Test
  @DisplayName("转账两腿的补全：同币种 to_currency = 币种、to_amount = 金额、两条汇率都是 1；跨币种两腿各按本位币的小数位舍入（TRF-U02）")
  void transferCompletesBothLegsAndRoundsEachBaseAmount() {
    // TRF-U02（需求 32；决策 05；设计 1.4.1、1.4.5 节）：同币种的补全值照 Task 3 的等价值；跨币种的转出腿
    // 100.00 × 1 = 100.00，转入腿 13.89 × 7.20 = 100.008 → 100.01（两腿各按本位币的小数位 HALF_UP）
    Transaction sameCurrency =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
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
            ZHANG,
            T0);

    assertThat(sameCurrency.getToCurrency()).as("同币种：to_currency = 币种").contains("CNY");
    assertThat(sameCurrency.getToAmount())
        .hasValueSatisfying(
            v -> assertThat(v).as("同币种：to_amount = 金额").isEqualByComparingTo("100"));
    assertThat(sameCurrency.getConversionRate())
        .hasValueSatisfying(
            v -> assertThat(v).as("同币种：conversion_rate 1").isEqualByComparingTo("1"));
    assertThat(sameCurrency.getToExchangeRate())
        .hasValueSatisfying(v ->
            assertThat(v)
                .as("同币种：to_exchange_rate = exchange_rate")
                .isEqualByComparingTo(sameCurrency.getExchangeRate()));
    assertThat(sameCurrency.getBaseAmount()).isEqualByComparingTo("100.00");
    assertThat(sameCurrency.getToBaseAmount())
        .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("100.00"));

    Transaction crossCurrency =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
            Money.of("100.00", "CNY"),
            BigDecimal.ONE,
            new BigDecimal("0.138889"),
            ExchangeRateSource.AUTO,
            "USD",
            Money.of("13.89", "USD"),
            new BigDecimal("7.20"),
            2,
            LocalDate.of(2026, 12, 20),
            ACCOUNT_A,
            ACCOUNT_B,
            null,
            null,
            ZHANG,
            T0);

    assertThat(crossCurrency.getBaseAmount())
        .as("转出腿：100.00 × 1 = 100.00")
        .isEqualByComparingTo("100.00");
    assertThat(crossCurrency.getToBaseAmount())
        .hasValueSatisfying(v ->
            assertThat(v).as("转入腿：13.89 × 7.20 = 100.008 → 100.01").isEqualByComparingTo("100.01"));
  }

  @Test
  @DisplayName("实扣金额和“实扣→本位币”的汇率只给一个：抛 NullPointerException，调用方的程序错误（FX-U01）")
  void settledAmountAndSettledToBaseRateMustComeTogether() {
    // FX-U01（设计 1.4.1 节）：settledAmount 非空时 settledToBaseRate 必填，为空时必须也是空
    assertThatNullPointerException()
        .isThrownBy(() ->
            Transaction.record(
                UUID.randomUUID(),
                LEDGER_ID,
                TransactionType.EXPENSE,
                Money.of("100.00", "USD"),
                new BigDecimal("7.20"),
                ExchangeRateSource.AUTO,
                Money.of("720.00", "CNY"),
                null,
                2,
                LocalDate.of(2026, 12, 29),
                ACCOUNT_B,
                CATEGORY_FOOD,
                false,
                null,
                null,
                ZHANG,
                T0));
    assertThatNullPointerException()
        .isThrownBy(() ->
            Transaction.record(
                UUID.randomUUID(),
                LEDGER_ID,
                TransactionType.EXPENSE,
                Money.of("100.00", "USD"),
                new BigDecimal("7.20"),
                ExchangeRateSource.AUTO,
                null,
                BigDecimal.ONE,
                2,
                LocalDate.of(2026, 12, 29),
                ACCOUNT_B,
                CATEGORY_FOOD,
                false,
                null,
                null,
                ZHANG,
                T0));
  }

  @Test
  @DisplayName("汇兑损益行：来源 FX_GAIN_LOSS、汇率 1、来源自动、relatedTransactionId 是传入的值，本位币金额按本位币小数位（FX-U02）")
  void recordExchangeGainLossBuildsTheLinkedRow() {
    // 设计 1.4.5 节（决策 06）：只有这个工厂写 relatedTransactionId；type 只能是收入或支出，传转账是调用方的程序错误
    UUID transferId = UUID.randomUUID();
    Transaction transaction =
        Transaction.recordExchangeGainLoss(
            UUID.randomUUID(),
            LEDGER_ID,
            TransactionType.EXPENSE,
            Money.of("0.5", "CNY"),
            LocalDate.of(2026, 12, 20),
            2,
            CATEGORY_FOOD,
            ACCOUNT_B,
            transferId,
            null,
            T0);

    assertThat(transaction.getType()).isEqualTo(TransactionType.EXPENSE);
    assertThat(transaction.getAmount().compareTo(Money.of("0.5", "CNY"))).isZero();
    assertThat(transaction.getExchangeRate()).isEqualByComparingTo("1");
    assertThat(transaction.getExchangeRateSource()).isEqualTo(ExchangeRateSource.AUTO);
    assertThat(transaction.getSource()).isEqualTo(TransactionSource.FX_GAIN_LOSS);
    assertThat(transaction.getRelatedTransactionId()).contains(transferId);
    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("0.50");
    assertThat(transaction.getCategoryId()).contains(CATEGORY_FOOD);
    assertThat(transaction.getAccountId()).isEqualTo(ACCOUNT_B);
    assertThatNullPointerException()
        .as("汇兑损益行传转账类型是调用方的程序错误")
        .isThrownBy(() ->
            Transaction.recordExchangeGainLoss(
                UUID.randomUUID(),
                LEDGER_ID,
                TransactionType.TRANSFER,
                Money.of("0.5", "CNY"),
                LocalDate.of(2026, 12, 20),
                2,
                CATEGORY_FOOD,
                ACCOUNT_B,
                transferId,
                null,
                T0));
    assertThatNullPointerException()
        .as("汇兑损益行传空类型同样是调用方的程序错误")
        .isThrownBy(() ->
            Transaction.recordExchangeGainLoss(
                UUID.randomUUID(),
                LEDGER_ID,
                null,
                Money.of("0.5", "CNY"),
                LocalDate.of(2026, 12, 20),
                2,
                CATEGORY_FOOD,
                ACCOUNT_B,
                transferId,
                null,
                T0));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("transferLegValuesOnAnExpenseChange")
  @DisplayName("change 给收入支出带了转账转入腿的值：抛 NullPointerException，调用方的程序错误")
  void changeRejectsTransferLegValuesOnAnExpense(
      String description,
      String toCurrency,
      Money toAmount,
      BigDecimal toExchangeRate,
      BigDecimal conversionRate) {
    // 设计 1.4.1 节（ck_transactions_by_type 要求收入支出行两腿全空）：聚合是最后一道，带了就是程序错误
    assertThatNullPointerException()
        .isThrownBy(() ->
            lunchExpense()
                .change(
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
                    toCurrency,
                    toAmount,
                    toExchangeRate,
                    conversionRate,
                    CATEGORY_TRANSPORT,
                    false,
                    null,
                    "晚饭",
                    T1));
  }

  static Stream<Arguments> transferLegValuesOnAnExpenseChange() {
    return Stream.of(
        arguments("带转入腿的币种", "JPY", null, null, null),
        arguments("带转入金额", null, Money.of("1000", "JPY"), null, null),
        arguments("带转入腿的汇率", null, null, new BigDecimal("0.048"), null),
        arguments("带转出→转入的汇率", null, null, null, BigDecimal.ONE));
  }

  @Test
  @DisplayName("change 给转账带了实扣金额：抛 NullPointerException，调用方的程序错误")
  void changeRejectsSettledAmountOnATransfer() {
    // 设计 1.4.1 节（ck_transactions_by_type 要求转账行 settled_amount 为空）：聚合是最后一道
    Transaction transferred =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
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
            ZHANG,
            T0);
    assertThatNullPointerException()
        .isThrownBy(() ->
            transferred.change(
                TransactionType.TRANSFER,
                Money.of("100", "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                Money.of("100", "CNY"),
                BigDecimal.ONE,
                2,
                LocalDate.of(2026, 12, 20),
                ACCOUNT_A,
                ACCOUNT_B,
                "CNY",
                Money.of("100", "CNY"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                null,
                false,
                null,
                null,
                T1));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("recordsThatViolateTheRules")
  @DisplayName("缺必填项或金额不是正数的记不下来：异常带对应的字段")
  void recordRejectsInvalidInput(
      String description, ThrowingCallable record, String expectedField, String expectedCode) {
    // TXN-U04（FS-TXN-01 异常第 1 条；验收 24、29）：每行只违反一条，不构造出对象，异常里带对应的字段
    assertThatThrownBy(record::call)
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails()).hasSize(1);
              assertThat(thrown.getDetails().get(0).field()).isEqualTo(expectedField);
              assertThat(thrown.getDetails().get(0).code()).isEqualTo(expectedCode);
            });
  }

  static Stream<Arguments> recordsThatViolateTheRules() {
    return Stream.of(
        arguments(
            "金额是 0",
            (ThrowingCallable)
                () -> expenseWith(Money.of("0", "CNY"), LocalDate.of(2026, 12, 20), ACCOUNT_A),
            "amount",
            "POSITIVE"),
        arguments(
            "金额是负数",
            (ThrowingCallable)
                () -> expenseWith(Money.of("-5", "CNY"), LocalDate.of(2026, 12, 20), ACCOUNT_A),
            "amount",
            "POSITIVE"),
        arguments(
            "没有交易日期",
            (ThrowingCallable) () -> expenseWith(Money.of("12.50", "CNY"), null, ACCOUNT_A),
            "transactionDate",
            "NOT_NULL"),
        arguments(
            "没有资金账户",
            (ThrowingCallable)
                () -> expenseWith(Money.of("12.50", "CNY"), LocalDate.of(2026, 12, 20), null),
            "accountId",
            "REQUIRED"),
        arguments(
            "没有分类",
            (ThrowingCallable)
                () ->
                    Transaction.record(
                        UUID.randomUUID(),
                        LEDGER_ID,
                        TransactionType.EXPENSE,
                        Money.of("12.50", "CNY"),
                        BigDecimal.ONE,
                        ExchangeRateSource.AUTO,
                        null,
                        null,
                        2,
                        LocalDate.of(2026, 12, 20),
                        ACCOUNT_A,
                        null,
                        false,
                        null,
                        null,
                        ZHANG,
                        T0),
            "categoryId",
            "REQUIRED"));
  }

  /** 造一笔支出，金额、日期、账户照传入的值，其余字段和 TXN-U01 相同。 */
  private static Transaction expenseWith(Money amount, LocalDate transactionDate, UUID accountId) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER_ID,
        TransactionType.EXPENSE,
        amount,
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        transactionDate,
        accountId,
        CATEGORY_FOOD,
        false,
        null,
        null,
        ZHANG,
        T0);
  }

  @Test
  @DisplayName("记一笔转账：类型、转出转入账户，没有分类和本金金额")
  void transferKeepsBothAccountsAndHasNoCategory() {
    // TXN-U05（FS-TXN-03 处理逻辑第 1、4 步；验收 36）
    Transaction transaction =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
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
            "搬家",
            ZHANG,
            T0);

    assertThat(transaction.getType()).isEqualTo(TransactionType.TRANSFER);
    assertThat(transaction.getAmount().compareTo(Money.of("100", "CNY"))).isZero();
    assertThat(transaction.getAccountId()).isEqualTo(ACCOUNT_A);
    assertThat(transaction.getToAccountId()).contains(ACCOUNT_B);
    assertThat(transaction.getCategoryId()).isEmpty();
    assertThat(transaction.getPrincipalAmount()).isEmpty();
    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("100.00");
    assertThat(transaction.getNote()).contains("搬家");
    assertThat(transaction.getSource()).isEqualTo(TransactionSource.MANUAL);
  }

  @Test
  @DisplayName("转账的转出和转入是同一个账户：抛 TXN_SAME_ACCOUNT")
  void transferToSameAccountIsRejected() {
    // TXN-U06（FS-TXN-03 异常第 1 条；验收 35）
    assertThatThrownBy(() ->
            Transaction.transfer(
                UUID.randomUUID(),
                LEDGER_ID,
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
                ACCOUNT_A,
                null,
                null,
                ZHANG,
                T0))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(TransactionErrorCode.TXN_SAME_ACCOUNT));
  }

  @Test
  @DisplayName("record 传转账类型是调用方的程序错误：抛 IllegalArgumentException")
  void recordRejectsTransferType() {
    // 设计 1.3 节（工厂各自只收自己类型的字段）：转账用 transfer，record 传 TRANSFER 是程序错误
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            Transaction.record(
                UUID.randomUUID(),
                LEDGER_ID,
                TransactionType.TRANSFER,
                Money.of("100", "CNY"),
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
                ZHANG,
                T0));
  }

  @Test
  @DisplayName("change 传了类型用不到的引用：VALIDATION_FAILED 拦下（UNEXPECTED，聚合兜底的同一规则）")
  void changeRejectsReferencesOfTheWrongType() {
    // 设计 2.2 节（请求体按类型有字段集；聚合的 checkUnexpected 是同一规则的兜底）：转账带分类、支出带转入账户
    Transaction transferred =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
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
            ZHANG,
            T0);
    assertThatThrownBy(() ->
            transferred.change(
                TransactionType.TRANSFER,
                Money.of("100", "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                null,
                null,
                2,
                LocalDate.of(2026, 12, 20),
                ACCOUNT_A,
                ACCOUNT_B,
                "CNY",
                Money.of("100", "CNY"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                CATEGORY_FOOD,
                false,
                null,
                null,
                T1))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails().get(0).field()).isEqualTo("categoryId");
              assertThat(thrown.getDetails().get(0).code()).isEqualTo("UNEXPECTED");
            });

    assertThatThrownBy(() ->
            lunchExpense()
                .change(
                    TransactionType.EXPENSE,
                    Money.of("15", "CNY"),
                    BigDecimal.ONE,
                    ExchangeRateSource.AUTO,
                    null,
                    null,
                    2,
                    LocalDate.of(2026, 12, 21),
                    ACCOUNT_B,
                    ACCOUNT_A,
                    null,
                    null,
                    null,
                    null,
                    CATEGORY_TRANSPORT,
                    false,
                    null,
                    "晚饭",
                    T1))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails().get(0).field()).isEqualTo("toAccountId");
              assertThat(thrown.getDetails().get(0).code()).isEqualTo("UNEXPECTED");
            });
  }

  @Test
  @DisplayName("编辑按传入的值改金额、账户、分类、日期和备注；类型不能改")
  void changeAppliesValuesButKeepsType() {
    // TXN-U07（FS-TXN-06 处理逻辑第 1、2 步；TXN-R03；验收 40）：改成收入抛 TXN_TYPE_IMMUTABLE，对象不变
    Transaction transaction = lunchExpense();

    transaction.change(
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
        "晚饭",
        T1);

    assertThat(transaction.getType()).isEqualTo(TransactionType.EXPENSE);
    assertThat(transaction.getAmount().compareTo(Money.of("15", "CNY"))).isZero();
    assertThat(transaction.getBaseAmount()).isEqualByComparingTo("15.00");
    assertThat(transaction.getAccountId()).isEqualTo(ACCOUNT_B);
    assertThat(transaction.getCategoryId()).contains(CATEGORY_TRANSPORT);
    assertThat(transaction.getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 21));
    assertThat(transaction.getNote()).contains("晚饭");
    assertThat(transaction.getPrincipalAmount()).isEmpty();
    assertThat(transaction.getUpdatedAt()).isEqualTo(T1);

    assertThatThrownBy(() ->
            transaction.change(
                TransactionType.INCOME,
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
                "晚饭",
                T2))
        .isInstanceOfSatisfying(
            TransactionException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(TransactionErrorCode.TXN_TYPE_IMMUTABLE));
    // 类型变了抛异常，对象不变：金额、修改时间还是上一次的
    assertThat(transaction.getType()).isEqualTo(TransactionType.EXPENSE);
    assertThat(transaction.getAmount().compareTo(Money.of("15", "CNY"))).isZero();
    assertThat(transaction.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("编辑换成带本金往来标记的分类：本金金额跟着标记重算，换回去再变回空")
  void changeRecalculatesPrincipalAmountFromCategory() {
    // TXN-U08（FS-TXN-04 处理逻辑第 5 步；验收 41）
    Transaction transaction = salaryIncome();

    transaction.change(
        TransactionType.INCOME,
        Money.of("500", "CNY"),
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
        CATEGORY_LEND_RECOVER,
        true,
        null,
        null,
        T1);
    assertThat(transaction.getPrincipalAmount()).isPresent();
    assertThat(transaction.getPrincipalAmount().orElseThrow()).isEqualByComparingTo("500");

    transaction.change(
        TransactionType.INCOME,
        Money.of("500", "CNY"),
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
        CATEGORY_SALARY,
        false,
        null,
        null,
        T2);
    assertThat(transaction.getPrincipalAmount()).isEmpty();
  }

  @Test
  @DisplayName("删除记删除人和删除时间；已删除的再删不变")
  void deleteMarksDeletionAndIsIdempotent() {
    // TXN-U09（FS-TXN-06 处理逻辑第 4 步；GR-18；验收 42）
    Transaction transaction = lunchExpense();

    transaction.delete(T1, ZHANG);
    assertThat(transaction.isDeleted()).isTrue();
    assertThat(transaction.getDeletedAt()).contains(T1);
    assertThat(transaction.getDeletedBy()).contains(ZHANG);

    transaction.delete(T2, LI);
    assertThat(transaction.getDeletedAt()).contains(T1);
    assertThat(transaction.getDeletedBy()).contains(ZHANG);
  }

  @Test
  @DisplayName("三个工厂原样保存成员档案、传空时是空，聚合不判空（FAM-U26）")
  void factoriesKeepMemberProfileAsGivenWithoutNullCheck() {
    // FAM-U26（设计 1.5 节；决策 07；验收 34、35）：必填与否取决于账本的类型，由应用服务判（Task 9），
    // 聚合里原样保存、不判空——传空也照收，不抛
    UUID profileJia = UUID.randomUUID();
    UUID profileYi = UUID.randomUUID();

    Transaction recorded =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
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
            profileJia,
            "午饭",
            ZHANG,
            T0);
    Transaction transferred =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER_ID,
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
            profileJia,
            "搬家",
            ZHANG,
            T0);
    Transaction edited = lunchExpense();
    edited.change(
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
        profileYi,
        "晚饭",
        T1);

    assertThat(recorded.getMemberProfileId()).as("record 原样保存成员档案").contains(profileJia);
    assertThat(transferred.getMemberProfileId()).as("transfer 原样保存成员档案").contains(profileJia);
    assertThat(edited.getMemberProfileId()).as("change 原样保存成员档案").contains(profileYi);

    Transaction withoutProfile =
        Transaction.record(
            UUID.randomUUID(),
            LEDGER_ID,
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
            "午饭",
            ZHANG,
            T0);
    assertThat(withoutProfile.getMemberProfileId()).as("传空时是空").isEmpty();
  }

  @Test
  @DisplayName("已删除的交易不能再修改：change 抛 IllegalStateException，对象不变")
  void changeOnDeletedTransactionIsRejected() {
    // 评审后的修复：聚合不变量的兜底（接口上对已删除的交易 PUT 是 404，由 Task 6 的应用服务负责）
    Transaction transaction = lunchExpense();
    transaction.delete(T1, ZHANG);

    assertThatThrownBy(() ->
            transaction.change(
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
                "晚饭",
                T2))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("已删除的交易不能修改");
    // 对象不变：金额还是原来的，修改时间停在删除那一次（delete 会更新 updatedAt，change 不能再动它）
    assertThat(transaction.getAmount().compareTo(Money.of("12.50", "CNY"))).isZero();
    assertThat(transaction.getUpdatedAt()).isEqualTo(T1);
  }
}
