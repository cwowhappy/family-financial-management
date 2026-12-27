package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 资金账户的聚合。用例是 ACT-U01 到 ACT-U11a（ACT-U12、U13 是余额的计算，随计划 Task 3 的 AccountBalanceDomainServiceTest），见
 * test-cases/资金账户.md。
 */
class AccountTest {

  /** 用例里的 T0：创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  private static final Instant T2 = Instant.parse("2026-06-03T00:00:00Z");

  private static final Instant T3 = Instant.parse("2026-06-04T00:00:00Z");

  private static final UUID LEDGER_ID = UUID.randomUUID();

  private static final UUID CREATED_BY = UUID.randomUUID();

  /** 用例里的“今天”（按账本时区算出的业务日期，由调用方传入）。 */
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

  private static final LocalDate OPENING_DATE = LocalDate.of(2026, 12, 1);

  @Test
  @DisplayName("新建现金账户：类别、状态、默认图标和各字段都按创建时的值")
  void createCashAccountHasDefaults() {
    // ACT-U01（FS-ACT-01 处理逻辑第 1、2 步；验收 1、2、4、8）：图标不传时按类型填默认的键
    UUID id = UUID.randomUUID();

    Account account =
        Account.create(
            id,
            LEDGER_ID,
            "工资卡",
            AccountType.DEBIT_CARD,
            "CNY",
            null,
            0,
            Money.of("0", "CNY"),
            OPENING_DATE,
            null,
            CREATED_BY,
            T0);

    assertThat(account.getId()).isEqualTo(id);
    assertThat(account.getLedgerId()).isEqualTo(LEDGER_ID);
    assertThat(account.getName()).isEqualTo("工资卡");
    assertThat(account.getType()).isEqualTo(AccountType.DEBIT_CARD);
    assertThat(account.category()).isEqualTo(AccountCategory.CASH);
    assertThat(account.isCash()).isTrue();
    assertThat(account.isActive()).isTrue();
    assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(account.getCurrencyCode()).isEqualTo("CNY");
    assertThat(account.getIcon()).isEqualTo("debit-card");
    assertThat(account.getCreditTerms()).isEmpty();
    assertThat(account.getOpeningBalance().compareTo(Money.of("0", "CNY"))).isZero();
    assertThat(account.getOpeningDate()).isEqualTo(OPENING_DATE);
    assertThat(account.getSortOrder()).isZero();
    assertThat(account.getCreatedBy()).contains(CREATED_BY);
    assertThat(account.getCreatedAt()).isEqualTo(T0);
    assertThat(account.getUpdatedAt()).isEqualTo(T0);
    assertThat(account.isNew()).isTrue();
  }

  @Test
  @DisplayName("新建信用卡：类别是信用，比例不填时取缺省的 0.10")
  void createCreditCardDefaultsMinPaymentRatio() {
    // ACT-U02（FS-ACT-01；验收 2、3）
    Account account =
        createCreditCard(
            Money.of("0", "CNY"), CreditTerms.of(new BigDecimal("10000"), 5, 25, null));

    assertThat(account.category()).isEqualTo(AccountCategory.CREDIT);
    assertThat(account.isCash()).isFalse();
    assertThat(account.getCreditTerms()).isPresent();
    assertThat(account.getCreditTerms().orElseThrow().creditLimit()).isEqualByComparingTo("10000");
    assertThat(account.getCreditTerms().orElseThrow().statementDay()).isEqualTo(5);
    assertThat(account.getCreditTerms().orElseThrow().dueDay()).isEqualTo(25);
    assertThat(account.getCreditTerms().orElseThrow().minPaymentRatio())
        .isEqualByComparingTo("0.10");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creationsThatViolateTheRules")
  @DisplayName("构造时违反输入规则的被拦下；账单日和还款日相同可以")
  void createRejectsInvalidInput(
      String description,
      ThrowingCallable creation,
      String expectedField,
      String expectedCode,
      int expectedDetailCount) {
    // ACT-U03（FS-ACT-01 输入字段、异常第 2 条；验收 1、3）：每行只违反一条，不构造出对象
    if (expectedField == null) {
      assertThatCode(creation::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(creation::call)
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails()).hasSize(expectedDetailCount);
              assertThat(thrown.getDetails())
                  .anySatisfy(detail -> {
                    assertThat(detail.field()).isEqualTo(expectedField);
                    assertThat(detail.code()).isEqualTo(expectedCode);
                  });
            });
  }

  static Stream<Arguments> creationsThatViolateTheRules() {
    return Stream.of(
        arguments(
            "名称空",
            (ThrowingCallable) () -> create(" ", AccountType.DEBIT_CARD, null),
            "name",
            "NOT_BLANK",
            1),
        arguments(
            "名称 21 个字",
            (ThrowingCallable) () -> create("账".repeat(21), AccountType.DEBIT_CARD, null),
            "name",
            "SIZE",
            1),
        arguments(
            "信用卡不带条款",
            (ThrowingCallable) () -> create("招行", AccountType.CREDIT_CARD, null),
            "creditLimit",
            "REQUIRED",
            3),
        arguments(
            "额度是 0",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("0"), 5, 25, null)),
            "creditLimit",
            "POSITIVE",
            1),
        arguments(
            "额度是负数",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("-1"), 5, 25, null)),
            "creditLimit",
            "POSITIVE",
            1),
        arguments(
            "账单日是 0",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 0, 25, null)),
            "statementDay",
            "MIN",
            1),
        arguments(
            "账单日是 29",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 29, 25, null)),
            "statementDay",
            "MAX",
            1),
        arguments(
            "还款日是 29",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 5, 29, null)),
            "dueDay",
            "MAX",
            1),
        arguments(
            "比例是 0",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 5, 25, new BigDecimal("0"))),
            "minPaymentRatio",
            "DECIMAL_MIN",
            1),
        arguments(
            "比例是 1.01",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 5, 25, new BigDecimal("1.01"))),
            "minPaymentRatio",
            "DECIMAL_MAX",
            1),
        arguments(
            "非信用卡带了条款",
            (ThrowingCallable)
                () ->
                    create(
                        "工资卡",
                        AccountType.DEBIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 5, 25, null)),
            "terms",
            "UNEXPECTED",
            1),
        arguments(
            "账单日和还款日相同可以",
            (ThrowingCallable)
                () ->
                    create(
                        "招行",
                        AccountType.CREDIT_CARD,
                        CreditTerms.of(new BigDecimal("10000"), 5, 5, null)),
            null,
            null,
            0));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("typesAndCategories")
  @DisplayName("类别由类型决定：信用卡是信用，其余是现金；默认图标键是类型名的小写连字符形式")
  void categoryIsDerivedFromType(
      AccountType type,
      AccountCategory expectedCategory,
      boolean expectedCash,
      String expectedIconKey) {
    // ACT-U04（FS-ACT-01 处理逻辑第 2 步；验收 2）；默认图标键的规则见设计 3.3 节（ACT-I11 的依据）
    Account account = create(type);

    assertThat(account.category()).isEqualTo(expectedCategory);
    assertThat(account.isCash()).isEqualTo(expectedCash);
    assertThat(Account.defaultIconKey(type)).isEqualTo(expectedIconKey);
    assertThat(account.getIcon()).isEqualTo(expectedIconKey);
  }

  static Stream<Arguments> typesAndCategories() {
    return Stream.of(
        arguments(AccountType.CASH, AccountCategory.CASH, true, "cash"),
        arguments(AccountType.DEBIT_CARD, AccountCategory.CASH, true, "debit-card"),
        arguments(AccountType.THIRD_PARTY, AccountCategory.CASH, true, "third-party"),
        arguments(AccountType.STORED_VALUE, AccountCategory.CASH, true, "stored-value"),
        arguments(AccountType.CREDIT_CARD, AccountCategory.CREDIT, false, "credit-card"));
  }

  @Test
  @DisplayName("改名称、图标、排序和条款：已归档的也可以改，名称或条款不合法时对象不变")
  void updateDetailsChangesDetailsAndRejectsInvalidOnes() {
    // ACT-U05（FS-ACT-01 处理逻辑第 3 步；验收 5）
    Account account =
        createCreditCard(
            Money.of("0", "CNY"), CreditTerms.of(new BigDecimal("10000"), 5, 25, null));

    account.updateDetails(
        "招行卡",
        "wallet",
        3,
        CreditTerms.of(new BigDecimal("20000"), 10, 20, new BigDecimal("0.2")),
        T1);

    assertThat(account.getName()).isEqualTo("招行卡");
    assertThat(account.getIcon()).isEqualTo("wallet");
    assertThat(account.getSortOrder()).isEqualTo(3);
    assertThat(account.getCreditTerms().orElseThrow().creditLimit()).isEqualByComparingTo("20000");
    assertThat(account.getCreditTerms().orElseThrow().statementDay()).isEqualTo(10);
    assertThat(account.getType()).isEqualTo(AccountType.CREDIT_CARD);
    assertThat(account.getCurrencyCode()).isEqualTo("CNY");
    assertThat(account.getOpeningBalance().compareTo(Money.of("0", "CNY"))).isZero();
    assertThat(account.getUpdatedAt()).isEqualTo(T1);

    // 名称超长被拦下，对象不变
    assertThatThrownBy(() -> account.updateDetails("招".repeat(21), "wallet", 3, validTerms(), T1))
        .isInstanceOfSatisfying(
            DomainException.class, thrown -> assertThat(detail(thrown, "name")).isEqualTo("SIZE"));
    assertThat(account.getName()).isEqualTo("招行卡");
    assertThat(account.getUpdatedAt()).isEqualTo(T1);

    // 条款的范围在构造条款时就被拦下，对象不变
    assertThatThrownBy(() ->
            account.updateDetails(
                "招行卡", "wallet", 3, CreditTerms.of(new BigDecimal("20000"), 0, 20, null), T1))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> assertThat(detail(thrown, "statementDay")).isEqualTo("MIN"));
    assertThat(account.getCreditTerms().orElseThrow().statementDay()).isEqualTo(10);

    // 信用卡的条款不能为空（编辑同样要带条款）
    assertThatThrownBy(() -> account.updateDetails("招行卡", "wallet", 3, null, T1))
        .isInstanceOfSatisfying(
            DomainException.class, thrown -> assertThat(thrown.getDetails()).hasSize(3));
    assertThat(account.getUpdatedAt()).isEqualTo(T1);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("typeChangesWithoutTransactions")
  @DisplayName("没有交易时可以改类型（含和信用卡之间）和币种，条款随类型一起改；改得不一致被拦下")
  void changeTypeAndCurrencyWithoutTransactions(
      String description, AccountType fromType, AccountType toType, String toCurrency, String mode)
      throws Throwable {
    // ACT-U06（FS-ACT-01 处理逻辑第 4、5 步，ACT-R01、ACT-R02；验收 6）；最后两行是条款和类型不一致的补充行
    Account account = create(fromType);
    CreditTerms terms =
        "terms".equals(mode) ? CreditTerms.of(new BigDecimal("10000"), 5, 25, null) : null;

    if ("missing".equals(mode)) {
      // 改成信用卡却不带条款：条款必填，明细每个缺的字段一项 REQUIRED
      assertThatThrownBy(() -> account.changeTypeAndCurrency(toType, toCurrency, false, null, T1))
          .isInstanceOfSatisfying(
              DomainException.class,
              thrown -> {
                assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
                assertThat(thrown.getDetails()).hasSize(3);
                assertThat(detail(thrown, "creditLimit")).isEqualTo("REQUIRED");
                assertThat(detail(thrown, "statementDay")).isEqualTo("REQUIRED");
                assertThat(detail(thrown, "dueDay")).isEqualTo("REQUIRED");
              });
      assertThat(account.getType()).isEqualTo(fromType);
      assertThat(account.getUpdatedAt()).isEqualTo(T0);
      return;
    }
    if ("unexpected".equals(mode)) {
      // 改成现金却带了条款：只有信用卡能带条款
      assertThatThrownBy(
              () -> account.changeTypeAndCurrency(toType, toCurrency, false, validTerms(), T1))
          .isInstanceOfSatisfying(
              DomainException.class,
              thrown -> assertThat(detail(thrown, "terms")).isEqualTo("UNEXPECTED"));
      assertThat(account.getType()).isEqualTo(fromType);
      assertThat(account.getUpdatedAt()).isEqualTo(T0);
      return;
    }

    account.changeTypeAndCurrency(toType, toCurrency, false, terms, T1);

    assertThat(account.getType()).isEqualTo(toType);
    assertThat(account.getCurrencyCode()).isEqualTo(toCurrency);
    assertThat(account.getUpdatedAt()).isEqualTo(T1);
    if ("terms".equals(mode)) {
      // 改成信用卡后条款是传入的（ACT-U06、ACT-I30：类型和条款在同一步里保持一致）
      assertThat(account.getCreditTerms()).contains(terms);
      assertThat(account.getCreditTerms().orElseThrow().minPaymentRatio())
          .isEqualByComparingTo("0.10");
    } else {
      // 改出信用卡后条款清空；现金账户本来就没有条款
      assertThat(account.getCreditTerms()).isEmpty();
    }
  }

  static Stream<Arguments> typeChangesWithoutTransactions() {
    return Stream.of(
        arguments("储蓄卡改币种", AccountType.DEBIT_CARD, AccountType.DEBIT_CARD, "USD", "ok"),
        arguments("储蓄卡改成信用卡（带条款）", AccountType.DEBIT_CARD, AccountType.CREDIT_CARD, "CNY", "terms"),
        arguments("信用卡改成现金，条款清空", AccountType.CREDIT_CARD, AccountType.CASH, "CNY", "ok"),
        arguments("现金改成第三方支付", AccountType.CASH, AccountType.THIRD_PARTY, "CNY", "ok"),
        arguments(
            "改成信用卡却不带条款被拦下", AccountType.DEBIT_CARD, AccountType.CREDIT_CARD, "CNY", "missing"),
        arguments("改成现金却带了条款被拦下", AccountType.CREDIT_CARD, AccountType.CASH, "CNY", "unexpected"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("typeChangesWithTransactions")
  @DisplayName("有交易时改币种、改成或改出信用卡被拦下；现金账户之间改类型可以")
  void changeTypeAndCurrencyLockedByTransactions(
      String description,
      AccountType fromType,
      AccountType toType,
      String toCurrency,
      boolean expectSuccess)
      throws Throwable {
    // ACT-U07（ACT-R01、ACT-R02；验收 6）
    Account account = create(fromType);
    String originalCurrency = account.getCurrencyCode();

    if (expectSuccess) {
      account.changeTypeAndCurrency(toType, toCurrency, true, null, T1);
      assertThat(account.getType()).isEqualTo(toType);
      assertThat(account.getCurrencyCode()).isEqualTo(toCurrency);
      assertThat(account.getUpdatedAt()).isEqualTo(T1);
      return;
    }

    assertThatThrownBy(() -> account.changeTypeAndCurrency(toType, toCurrency, true, null, T1))
        .isInstanceOfSatisfying(
            FundAccountException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FundAccountErrorCode.ACT_TYPE_OR_CURRENCY_LOCKED));
    assertThat(account.getType()).isEqualTo(fromType);
    assertThat(account.getCurrencyCode()).isEqualTo(originalCurrency);
    assertThat(account.getUpdatedAt()).isEqualTo(T0);
  }

  static Stream<Arguments> typeChangesWithTransactions() {
    return Stream.of(
        arguments("储蓄卡改币种", AccountType.DEBIT_CARD, AccountType.DEBIT_CARD, "USD", false),
        arguments("储蓄卡改成信用卡", AccountType.DEBIT_CARD, AccountType.CREDIT_CARD, "CNY", false),
        arguments("信用卡改成储蓄卡", AccountType.CREDIT_CARD, AccountType.DEBIT_CARD, "CNY", false),
        arguments("储蓄卡改成第三方支付", AccountType.DEBIT_CARD, AccountType.THIRD_PARTY, "CNY", true));
  }

  @Test
  @DisplayName("改期初：可以为负、为 0，期初日期可以提前")
  void changeOpeningMovesBalanceAndDate() {
    // ACT-U08（FS-ACT-02 处理逻辑第 2 步、异常第 2 条；验收 8、9）
    Account account = create(AccountType.DEBIT_CARD);

    account.changeOpening(Money.of("-50", "CNY"), OPENING_DATE, TODAY, Optional.empty(), T1);
    assertThat(account.getOpeningBalance().compareTo(Money.of("-50", "CNY"))).isZero();
    assertThat(account.getOpeningDate()).isEqualTo(OPENING_DATE);
    assertThat(account.getUpdatedAt()).isEqualTo(T1);

    account.changeOpening(
        Money.of("0", "CNY"), LocalDate.of(2026, 12, 10), TODAY, Optional.empty(), T2);
    assertThat(account.getOpeningBalance().compareTo(Money.of("0", "CNY"))).isZero();
    assertThat(account.getOpeningDate()).isEqualTo(LocalDate.of(2026, 12, 10));
    assertThat(account.getUpdatedAt()).isEqualTo(T2);

    account.changeOpening(
        Money.of("300", "CNY"), LocalDate.of(2026, 11, 1), TODAY, Optional.empty(), T3);
    assertThat(account.getOpeningBalance().compareTo(Money.of("300", "CNY"))).isZero();
    assertThat(account.getOpeningDate()).isEqualTo(LocalDate.of(2026, 11, 1));
    assertThat(account.getUpdatedAt()).isEqualTo(T3);
  }

  @Test
  @DisplayName("期初日期晚于今天时被拦下，等于今天可以")
  void changeOpeningRejectsFutureDate() {
    // ACT-U09（FS-ACT-02 输入字段；验收 8）
    Account account = create(AccountType.DEBIT_CARD);

    assertThatThrownBy(() ->
            account.changeOpening(
                Money.of("0", "CNY"), LocalDate.of(2026, 12, 28), TODAY, Optional.empty(), T1))
        .isInstanceOfSatisfying(
            FundAccountException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FundAccountErrorCode.ACT_OPENING_DATE_IN_FUTURE));
    assertThat(account.getOpeningDate()).isEqualTo(OPENING_DATE);
    assertThat(account.getUpdatedAt()).isEqualTo(T0);

    assertThatCode(() ->
            account.changeOpening(
                Money.of("0", "CNY"), LocalDate.of(2026, 12, 27), TODAY, Optional.empty(), T1))
        .doesNotThrowAnyException();
    assertThat(account.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("期初日期晚于最早的一笔交易时被拦下，等于最早那笔的日期可以，没有交易时不拦")
  void changeOpeningRejectsDateAfterTransactions() {
    // ACT-U10（FS-ACT-02 异常第 1 条；验收 10）
    LocalDate earliestTransaction = LocalDate.of(2026, 12, 10);
    Account account = create(AccountType.DEBIT_CARD);

    assertThatThrownBy(() ->
            account.changeOpening(
                Money.of("0", "CNY"),
                LocalDate.of(2026, 12, 11),
                TODAY,
                Optional.of(earliestTransaction),
                T1))
        .isInstanceOfSatisfying(
            FundAccountException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FundAccountErrorCode.ACT_OPENING_DATE_AFTER_TRANSACTIONS));
    assertThat(account.getOpeningDate()).isEqualTo(OPENING_DATE);
    assertThat(account.getUpdatedAt()).isEqualTo(T0);

    assertThatCode(() ->
            account.changeOpening(
                Money.of("0", "CNY"),
                earliestTransaction,
                TODAY,
                Optional.of(earliestTransaction),
                T1))
        .doesNotThrowAnyException();
    assertThat(account.getUpdatedAt()).isEqualTo(T1);

    assertThatCode(() ->
            account.changeOpening(
                Money.of("0", "CNY"), LocalDate.of(2026, 12, 26), TODAY, Optional.empty(), T2))
        .doesNotThrowAnyException();
    assertThat(account.getUpdatedAt()).isEqualTo(T2);
  }

  @Test
  @DisplayName("归档：现金账户可以归档，期初为 0 的信用卡可以，期初欠款不为 0 的信用卡被拦下")
  void archiveRules() {
    // ACT-U11（FS-ACT-04 处理逻辑第 1、2 步、异常；验收 22）
    Account cash = create(AccountType.CASH);
    cash.archive(T2);
    assertThat(cash.getStatus()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(cash.isActive()).isFalse();
    assertThat(cash.getUpdatedAt()).isEqualTo(T2);

    Account creditWithoutOutstanding = createCreditCard(Money.of("0", "CNY"), validTerms());
    creditWithoutOutstanding.archive(T1);
    assertThat(creditWithoutOutstanding.getStatus()).isEqualTo(AccountStatus.ARCHIVED);

    Account creditWithOutstanding = createCreditCard(Money.of("200", "CNY"), validTerms());
    assertThatThrownBy(() -> creditWithOutstanding.archive(T1))
        .isInstanceOfSatisfying(
            FundAccountException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FundAccountErrorCode.ACT_CREDIT_OUTSTANDING));
    assertThat(creditWithOutstanding.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(creditWithOutstanding.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("归档和取消归档都是幂等的；已归档的账户期初一样时放行、不一样时被拦下")
  void archiveAndUnarchiveAreIdempotent() {
    // ACT-U11a（FS-ACT-04 处理逻辑第 5 步；验收 21）+ FS-ACT-02 的前置条件（账户已归档时改期初）
    Account archived = create(AccountType.DEBIT_CARD);
    archived.archive(T1);

    archived.unarchive(T2);
    assertThat(archived.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(archived.getUpdatedAt()).isEqualTo(T2);

    assertThatCode(() -> archived.unarchive(T3)).doesNotThrowAnyException();
    assertThat(archived.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(archived.getUpdatedAt()).isEqualTo(T2);

    archived.archive(T3);
    assertThat(archived.getStatus()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(archived.getUpdatedAt()).isEqualTo(T3);

    // 已经归档的再归档：不变也不抛
    assertThatCode(() -> archived.archive(T3)).doesNotThrowAnyException();
    assertThat(archived.getStatus()).isEqualTo(AccountStatus.ARCHIVED);
    assertThat(archived.getUpdatedAt()).isEqualTo(T3);

    // 正常的账户取消归档：仍是 ACTIVE，不抛
    Account active = create(AccountType.DEBIT_CARD);
    assertThatCode(() -> active.unarchive(T1)).doesNotThrowAnyException();
    assertThat(active.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(active.getUpdatedAt()).isEqualTo(T0);

    // 已归档的账户改期初：传来的值和原有的一样才放行，否则抛 ACT_ARCHIVED
    assertThatCode(() ->
            archived.changeOpening(Money.of("0", "CNY"), OPENING_DATE, TODAY, Optional.empty(), T3))
        .doesNotThrowAnyException();
    assertThat(archived.getUpdatedAt()).isEqualTo(T3);
    assertThatThrownBy(() ->
            archived.changeOpening(
                Money.of("300", "CNY"), OPENING_DATE, TODAY, Optional.empty(), T3))
        .isInstanceOfSatisfying(
            FundAccountException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FundAccountErrorCode.ACT_ARCHIVED));
    assertThat(archived.getOpeningBalance().compareTo(Money.of("0", "CNY"))).isZero();
    assertThat(archived.getUpdatedAt()).isEqualTo(T3);
  }

  /** 按类型新建一个账户（信用卡带合法的条款），期初余额 0、期初日期 2026-12-01、币种人民币。 */
  private static Account create(AccountType type) {
    CreditTerms terms = type == AccountType.CREDIT_CARD ? validTerms() : null;
    return create("工资卡", type, terms);
  }

  /** 用传入的名称、类型和条款构造账户，其余的取固定值（期初余额 0、排序 0、期初日期 2026-12-01）。 */
  private static Account create(String name, AccountType type, CreditTerms terms) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER_ID,
        name,
        type,
        "CNY",
        null,
        0,
        Money.of("0", "CNY"),
        OPENING_DATE,
        terms,
        CREATED_BY,
        T0);
  }

  private static Account createCreditCard(Money openingBalance, CreditTerms terms) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER_ID,
        "招行",
        AccountType.CREDIT_CARD,
        "CNY",
        null,
        0,
        openingBalance,
        OPENING_DATE,
        terms,
        CREATED_BY,
        T0);
  }

  /** 合法的信用卡条款：额度 10000、账单日 5、还款日 25，比例取缺省。 */
  private static CreditTerms validTerms() {
    return CreditTerms.of(new BigDecimal("10000"), 5, 25, null);
  }

  /** 取异常明细里指定字段的 code，没有时断言失败。 */
  private static String detail(DomainException thrown, String field) {
    return thrown.getDetails().stream()
        .filter(d -> d.field().equals(field))
        .findFirst()
        .orElseThrow(() -> new AssertionError("明细里没有字段 " + field))
        .code();
  }
}
