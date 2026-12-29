package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionResult;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.RequestFingerprint;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.StoredResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.TransactionPolicyDomainService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateQueryService;
import io.github.cwowhappy.familyfinance.currency.application.RateBasis;
import io.github.cwowhappy.familyfinance.currency.application.ResolvedRate;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.family.application.MemberProfileAccess;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/**
 * 记账应用服务的用例编排（计划 Task 6）：幂等的四条分支（TXN-I24、I25、I28 的编排）、锁的调用顺序（先账户后分类， F-003 决策
 * 04）、条件必填、找不到的账户或分类、update 里没改动的引用不查、页码换算。领域规则本身在领域聚合和 {@link
 * TransactionPolicyDomainService}（真的实例）里， 这里只核对编排。
 *
 * <p>仓储、幂等网关、指纹和 ledger、currency 模块的应用服务用 Mockito 替身；聚合用真的实例。“今天”由固定的时钟给出： T0 是 UTC 的 18
 * 点，账本时区（Asia/Shanghai）的今天是 2026-12-27（GR-26）。
 */
class TransactionServiceTest {

  /** 用例里的 T0：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant T0 = Instant.parse("2026-12-26T18:00:00Z");

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

  private static final UUID USER = UUID.randomUUID();

  private static final UUID LEDGER = UUID.randomUUID();

  /** F-005 的用例里固定的账户和分类标识（FX-U06 的底子交易引用它们，锁的替身按它们返回）。 */
  private static final UUID ACCOUNT_ID = UUID.randomUUID();

  private static final UUID CATEGORY_ID = UUID.randomUUID();

  private static final String PATH = "/api/v1/ledgers/" + LEDGER + "/transactions";

  private static final String RAW_BODY = "{\"type\":\"EXPENSE\",\"amount\":\"12.50\"}";

  private final AccountRepository accounts = mock(AccountRepository.class);

  private final TransactionRepository transactions = mock(TransactionRepository.class);

  private final CategoryRepository categories = mock(CategoryRepository.class);

  private final IdempotencyGateway idempotency = mock(IdempotencyGateway.class);

  private final RequestFingerprint fingerprint = mock(RequestFingerprint.class);

  private final LedgerAccessService ledgerAccess = mock(LedgerAccessService.class);

  private final CurrencyQueryService currencies = mock(CurrencyQueryService.class);

  /** 汇率查询的替身（F-005）：FX-U06 的表驱动里按日期给值，同币种的行用例不经过它。 */
  private final ExchangeRateQueryService rates = mock(ExchangeRateQueryService.class);

  /** 预置分类定位的替身（F-005）：编排的用例里手续费那笔的分支单独核。 */
  private final PresetCategoryLocator presetCategories = mock(PresetCategoryLocator.class);

  /** 领域服务的 spy：包住真实的实例（规则照常生效，不换替身），只为了用 {@code InOrder} 断言 检查被调的次序——检查在两把锁之后、保存之前（F-003 决策 04）。 */
  private final TransactionPolicyDomainService policy = spy(new TransactionPolicyDomainService());

  /**
   * 分类策略的 spy：包住真实的实例（withDescendants 照常展开），只为了核对 流水的列表先展开分类、再查仓储的次序（F-003 决策 03），照 {@link #policy}
   * 的写法。
   */
  private final CategoryPolicyDomainService categoryPolicy = spy(new CategoryPolicyDomainService());

  /** 账本的应用服务替身：成员档案的规则按账本的类型判（F-004 设计 1.5 节），用例里的账本是个人账本。 */
  private final LedgerService ledgers = mock(LedgerService.class);

  /** 家庭模块的成员档案查询替身：个人账本里不取绑定的档案，姓名映射给空。 */
  private final MemberProfileAccess memberProfiles = mock(MemberProfileAccess.class);

  private TransactionService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    service =
        new TransactionService(
            accounts,
            transactions,
            categories,
            idempotency,
            fingerprint,
            policy,
            categoryPolicy,
            currencies,
            rates,
            presetCategories,
            ledgerAccess,
            ledgers,
            memberProfiles,
            new UuidV7Generator(clock),
            clock);
    when(accounts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    when(transactions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    // 名称的查询：一次取全，按标识找
    when(accounts.findAllByLedgerId(LEDGER, true)).thenAnswer(invocation -> List.of());
    when(categories.findAllByLedgerId(LEDGER)).thenAnswer(invocation -> List.of());
    // 成员档案的规则按账本的类型判：用例里的账本都是个人账本（成员为空，姓名映射空）
    when(ledgers.getLedger(LEDGER)).thenReturn(personalLedger());
    when(memberProfiles.namesOf(any())).thenReturn(Map.of());
    // 小数位：流水列表的金额输出按币种位（F-005 决策 10）——字典替身给人民币 2 位
    when(currencies.decimalsOf("CNY")).thenReturn(2);
    when(currencies.listAll())
        .thenReturn(List.of(new CurrencyResponse("CNY", "人民币", "156", 2, "¥")));
  }

  private void stubIdempotencyNewKey(String key, String fingerprintValue) {
    when(fingerprint.of("POST", PATH, RAW_BODY)).thenReturn(fingerprintValue);
    when(idempotency.tryReserve(USER, key, fingerprintValue)).thenReturn(true);
  }

  private void stubIdempotencyStored(
      String key, String fingerprintValue, String storedFingerprint, Integer status, String body) {
    when(fingerprint.of("POST", PATH, RAW_BODY)).thenReturn(fingerprintValue);
    when(idempotency.tryReserve(USER, key, fingerprintValue)).thenReturn(false);
    when(idempotency.findStored(USER, key))
        .thenReturn(Optional.of(new StoredResponse(storedFingerprint, status, body)));
  }

  private RecordTransactionRequest expenseRequest(
      UUID accountId, UUID categoryId, String amount, LocalDate date, String note) {
    return new RecordTransactionRequest(
        TransactionType.EXPENSE,
        new BigDecimal(amount),
        accountId,
        null,
        null,
        categoryId,
        null,
        date,
        note,
        null,
        null,
        null,
        null,
        null);
  }

  // ---------------------------------------------------------------- 幂等的四条分支

  @Test
  @DisplayName("record 判记账权限，get 和 list 判读权限，update 和 delete 判改流水权限（设计 2.5 节）")
  void permissionChecksPerUseCase() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    stubReferences(a, dining);

    // record：RECORD_TRANSACTION
    service.record(
        USER,
        LEDGER,
        expenseRequest(a.getId(), dining.getId(), "12.50", LocalDate.of(2026, 12, 20), "午饭"),
        key,
        "POST",
        PATH,
        RAW_BODY);
    verify(ledgerAccess).requireRecordTransaction(USER, LEDGER);

    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    when(transactions.search(eq(LEDGER), any(TransactionFilter.class), eq(0), eq(20)))
        .thenReturn(searchPage(List.of(transaction), 1));

    // get：READ
    service.get(USER, LEDGER, transaction.getId());
    verify(ledgerAccess, times(1)).requireRead(USER, LEDGER);
    // list：READ（第二档）
    service.list(USER, LEDGER, filterByAccounts(a.getId()), 1, 20);
    verify(ledgerAccess, times(2)).requireRead(USER, LEDGER);
    // update：MODIFY_TRANSACTION
    service.update(
        USER,
        LEDGER,
        transaction.getId(),
        expenseRequest(a.getId(), dining.getId(), "15", LocalDate.of(2026, 12, 20), "晚饭"));
    verify(ledgerAccess).requireModifyTransaction(USER, LEDGER);
    // delete：MODIFY_TRANSACTION（第二档）
    service.delete(USER, LEDGER, transaction.getId());
    verify(ledgerAccess, times(2)).requireModifyTransaction(USER, LEDGER);
  }

  @Test
  @DisplayName("幂等分支一：新键占住，业务走完保存并 storeResponse，返回新建的结果（TXN-I15 的编排）")
  void recordWithNewKeyStoresResponse() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    stubReferences(a, dining);

    RecordTransactionResult result =
        service.record(
            USER,
            LEDGER,
            expenseRequest(a.getId(), dining.getId(), "12.50", LocalDate.of(2026, 12, 20), "午饭"),
            key,
            "POST",
            PATH,
            RAW_BODY);

    assertThat(result.created()).isNotNull();
    assertThat(result.created().type()).isEqualTo(TransactionType.EXPENSE);
    assertThat(result.created().amount()).isEqualByComparingTo("12.50");
    assertThat(result.created().currency()).isEqualTo("CNY");
    assertThat(result.created().exchangeRate()).isEqualByComparingTo("1");
    assertThat(result.created().baseAmount()).isEqualByComparingTo("12.50");
    assertThat(result.created().accountName()).isEqualTo("现金A");
    assertThat(result.created().categoryName()).isEqualTo("餐饮");
    InOrder order = inOrder(idempotency, accounts, transactions);
    order.verify(idempotency).tryReserve(USER, key, "fp1");
    order.verify(accounts).findAllForUpdate(eq(LEDGER), anyCollection());
    order.verify(transactions).save(any(Transaction.class));
    ArgumentCaptor<TransactionResponse> stored = ArgumentCaptor.forClass(TransactionResponse.class);
    order.verify(idempotency).storeResponse(eq(USER), eq(key), eq(201), stored.capture());
    assertThat(stored.getValue()).isEqualTo(result.created());
  }

  @Test
  @DisplayName("幂等分支二：键已占用、指纹相同，返回存下的结果，不再做业务（TXN-I24 的编排）")
  void recordWithSameFingerprintReturnsStoredResult() {
    String storedBody = "{\"id\":\"原样返回的正文\"}";
    String key = aKey();
    stubIdempotencyStored(key, "fp1", "fp1", 201, storedBody);

    RecordTransactionResult result =
        service.record(
            USER,
            LEDGER,
            expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "12.50", TODAY, null),
            key,
            "POST",
            PATH,
            RAW_BODY);

    assertThat(result.created()).isNull();
    assertThat(result.storedStatus()).isEqualTo(201);
    assertThat(result.storedBody()).isEqualTo(storedBody);
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
    verify(idempotency, never()).storeResponse(any(), any(), anyInt(), any());
  }

  @Test
  @DisplayName("幂等分支三：键已占用、指纹不同，409 IDEMPOTENCY_KEY_REUSED，不做业务（TXN-I25 的编排）")
  void recordWithDifferentFingerprintIsRejected() {
    String key = aKey();
    stubIdempotencyStored(key, "fp2", "fp1", 201, "{}");

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "20", TODAY, null),
                key,
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.IDEMPOTENCY_KEY_REUSED);
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("幂等分支四：存下的结果缺状态码或正文，是程序错误，抛 IllegalStateException 不静默")
  void storedResultWithoutStatusOrBodyIsAnError() {
    String key = aKey();
    stubIdempotencyStored(key, "fp1", "fp1", null, "{}");
    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "12.50", TODAY, null),
                key,
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(IllegalStateException.class);

    String key2 = aKey();
    stubIdempotencyStored(key2, "fp1", "fp1", 201, null);
    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "12.50", TODAY, null),
                key2,
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("缺幂等键或不是 UUID：422 VALIDATION_FAILED，明细的 field 是 Idempotency-Key（TXN-I14、I14a 的编排）")
  void recordRequiresUuidIdempotencyKey() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(a.getId(), dining.getId(), "12.50", TODAY, null),
                " ",
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("Idempotency-Key", "REQUIRED", "幂等键必须提供")));

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(a.getId(), dining.getId(), "12.50", TODAY, null),
                "not-a-uuid",
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("Idempotency-Key", "INVALID_FORMAT", "幂等键必须是 UUID")));

    // UUID.fromString 接受段长不足的写法（"1-1-1-1-1"、35 个字符），严格的判断按固定位置和段长拦
    List<String> shortForms =
        List.of(
            "1-1-1-1-1",
            "0000000-0000-0000-0000-00000000000",
            "123e4567-e89b-42d3-a456-42661417400");
    for (String shortForm : shortForms) {
      assertThatThrownBy(() ->
              service.record(
                  USER,
                  LEDGER,
                  expenseRequest(a.getId(), dining.getId(), "12.50", TODAY, null),
                  shortForm,
                  "POST",
                  PATH,
                  RAW_BODY))
          .as("短段的写法 %s 也要被拦", shortForm)
          .isInstanceOf(DomainException.class)
          .extracting(
              e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
          .containsExactly(
              GlobalErrorCode.VALIDATION_FAILED,
              List.of(new ErrorDetail("Idempotency-Key", "INVALID_FORMAT", "幂等键必须是 UUID")));
    }

    verify(idempotency, never()).tryReserve(any(), any(), any());
  }

  @Test
  @DisplayName("原始的请求正文没留下来：IllegalStateException，不算指纹也不占键（程序错误不静默）")
  void recordWithoutRawBodyIsAnError() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    stubIdempotencyNewKey(aKey(), "fp1");

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(a.getId(), dining.getId(), "12.50", TODAY, null),
                aKey(),
                "POST",
                PATH,
                null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("原始的请求正文");
    verify(idempotency, never()).tryReserve(any(), any(), any());
  }

  // ---------------------------------------------------------------- 条件必填和引用的快照

  @Test
  @DisplayName("转账缺转入账户：VALIDATION_FAILED、toAccountId/REQUIRED，且在锁账户之前判（TXN-I23 的编排）")
  void recordTransferWithoutToAccountFailsBeforeLocking() {
    Account a = cashAccount("现金A", "100", 0);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.TRANSFER,
            new BigDecimal("60"),
            null,
            a.getId(),
            null,
            null,
            null,
            LocalDate.of(2026, 12, 20),
            "搬家",
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("toAccountId", "REQUIRED", "转入账户必须提供")));
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
  }

  @Test
  @DisplayName("支出缺分类：VALIDATION_FAILED、categoryId/REQUIRED（TXN-I19 的最后一行的编排）")
  void recordExpenseWithoutCategoryFails() {
    Account a = cashAccount("现金A", "100", 0);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.EXPENSE,
            new BigDecimal("12.50"),
            a.getId(),
            null,
            null,
            null,
            null,
            LocalDate.of(2026, 12, 20),
            null,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getDetails())
        .isEqualTo(List.of(new ErrorDetail("categoryId", "REQUIRED", "分类必须提供")));
  }

  /** TXN-I61 的编排行：新建时带了类型用不到的引用字段（设计 2.2 节的字段集），期望的明细是 field/UNEXPECTED。 */
  static Stream<org.junit.jupiter.params.provider.Arguments> createRequestsUnexpectedField() {
    UUID account = UUID.randomUUID();
    UUID from = UUID.randomUUID();
    UUID to = UUID.randomUUID();
    UUID category = UUID.randomUUID();
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of(
            "转账带了 accountId",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("60"),
                account,
                from,
                to,
                null,
                null,
                LocalDate.of(2026, 12, 20),
                "搬家",
                null,
                null,
                null,
                null,
                null),
            "accountId",
            "转账不带 accountId，转出账户写 fromAccountId"),
        org.junit.jupiter.params.provider.Arguments.of(
            "转账带了 categoryId",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("60"),
                null,
                from,
                to,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                "搬家",
                null,
                null,
                null,
                null,
                null),
            "categoryId",
            "转账没有分类"),
        org.junit.jupiter.params.provider.Arguments.of(
            "支出带了 fromAccountId",
            new RecordTransactionRequest(
                TransactionType.EXPENSE,
                new BigDecimal("12.50"),
                account,
                from,
                null,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                null,
                null,
                null,
                null,
                null,
                null),
            "fromAccountId",
            "只有转账有转出账户"),
        org.junit.jupiter.params.provider.Arguments.of(
            "支出带了 toAccountId",
            new RecordTransactionRequest(
                TransactionType.EXPENSE,
                new BigDecimal("12.50"),
                account,
                null,
                to,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                null,
                null,
                null,
                null,
                null,
                null),
            "toAccountId",
            "只有转账有转入账户"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("createRequestsUnexpectedField")
  @DisplayName("新建拒绝类型用不到的引用字段：VALIDATION_FAILED、明细 UNEXPECTED，在锁账户之前（TXN-I61 的编排）")
  void recordRejectsUnexpectedReferenceField(
      String description, RecordTransactionRequest request, String field, String message) {
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    // 多余的标识不锁账户：检查在 findAllForUpdate 之前
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
  }

  /** TXN-I62 的编排行：编辑时带了类型用不到的引用字段；被编辑的交易类型要和请求一致（TXN-R03）。 */
  static Stream<org.junit.jupiter.params.provider.Arguments> updateRequestsUnexpectedField() {
    UUID account = UUID.randomUUID();
    UUID from = UUID.randomUUID();
    UUID to = UUID.randomUUID();
    UUID category = UUID.randomUUID();
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of(
            "编辑转账带了 accountId",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("60"),
                account,
                from,
                to,
                null,
                null,
                LocalDate.of(2026, 12, 20),
                "搬家",
                null,
                null,
                null,
                null,
                null),
            TransactionType.TRANSFER,
            "accountId",
            "转账不带 accountId，转出账户写 fromAccountId"),
        org.junit.jupiter.params.provider.Arguments.of(
            "编辑转账带了 categoryId",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("60"),
                null,
                from,
                to,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                "搬家",
                null,
                null,
                null,
                null,
                null),
            TransactionType.TRANSFER,
            "categoryId",
            "转账没有分类"),
        org.junit.jupiter.params.provider.Arguments.of(
            "编辑支出带了 fromAccountId",
            new RecordTransactionRequest(
                TransactionType.EXPENSE,
                new BigDecimal("12.50"),
                account,
                from,
                null,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                null,
                null,
                null,
                null,
                null,
                null),
            TransactionType.EXPENSE,
            "fromAccountId",
            "只有转账有转出账户"),
        org.junit.jupiter.params.provider.Arguments.of(
            "编辑支出带了 toAccountId",
            new RecordTransactionRequest(
                TransactionType.EXPENSE,
                new BigDecimal("12.50"),
                account,
                null,
                to,
                category,
                null,
                LocalDate.of(2026, 12, 20),
                null,
                null,
                null,
                null,
                null,
                null),
            TransactionType.EXPENSE,
            "toAccountId",
            "只有转账有转入账户"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("updateRequestsUnexpectedField")
  @DisplayName("编辑拒绝类型用不到的引用字段：VALIDATION_FAILED、明细 UNEXPECTED，在锁账户之前（TXN-I62 的编排）")
  void updateRejectsUnexpectedReferenceField(
      String description,
      RecordTransactionRequest request,
      TransactionType existingType,
      String field,
      String message) {
    Transaction transaction =
        existingType == TransactionType.TRANSFER
            ? recordedTransfer(LocalDate.of(2026, 12, 20), UUID.randomUUID(), UUID.randomUUID())
            : recordedExpense(LocalDate.of(2026, 12, 20), UUID.randomUUID(), UUID.randomUUID());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));

    assertThatThrownBy(() -> service.update(USER, LEDGER, transaction.getId(), request))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("引用的账户在这个账本里找不到：TXN_ACCOUNT_NOT_USABLE、说明和领域服务的同一句（TXN-I18 的编排）")
  void recordWithUnknownAccountIsNotUsable() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(
                    a.getId(), dining.getId(), "12.50", LocalDate.of(2026, 12, 20), null),
                key,
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(TransactionException.class)
        .extracting(e -> ((TransactionException) e).getErrorCode(), Throwable::getMessage)
        .containsExactly(TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE, "要选本账本里状态正常的现金账户");
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("引用的分类在这个账本里找不到：TXN_CATEGORY_NOT_USABLE、说明和领域服务的同一句（TXN-I19 的编排）")
  void recordWithUnknownCategoryIsNotUsable() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.record(
                USER,
                LEDGER,
                expenseRequest(
                    a.getId(), dining.getId(), "12.50", LocalDate.of(2026, 12, 20), null),
                key,
                "POST",
                PATH,
                RAW_BODY))
        .isInstanceOf(TransactionException.class)
        .extracting(e -> ((TransactionException) e).getErrorCode(), Throwable::getMessage)
        .containsExactly(TransactionErrorCode.TXN_CATEGORY_NOT_USABLE, "分类和交易的类型对不上，或者已经隐藏了");
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("record 转账时把两个账户一起锁，锁在保存之前（决策 04）")
  void transferLocksBothAccountsBeforeSaving() {
    Account from = cashAccount("现金A", "100", 0);
    Account to = cashAccount("储蓄卡B", "200", 1);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp7");
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(from, to));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(from, to));
    when(currencies.decimalsOf("CNY")).thenReturn(2);
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.TRANSFER,
            new BigDecimal("60"),
            null,
            from.getId(),
            to.getId(),
            null,
            null,
            LocalDate.of(2026, 12, 20),
            "搬家",
            null,
            null,
            null,
            null,
            null);

    RecordTransactionResult result =
        service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY);

    verify(accounts)
        .findAllForUpdate(
            eq(LEDGER),
            org.mockito.ArgumentMatchers.argThat(ids -> {
              List<UUID> list = List.copyOf(ids);
              return list.containsAll(List.of(from.getId(), to.getId())) && list.size() == 2;
            }));
    assertThat(result.created().type()).isEqualTo(TransactionType.TRANSFER);
    assertThat(result.created().categoryId()).isNull();
    assertThat(result.created().categoryName()).isNull();
    assertThat(result.created().toAccountId()).isEqualTo(to.getId());
    assertThat(result.created().toAccountName()).isEqualTo("储蓄卡B");
    InOrder order = inOrder(accounts, transactions);
    order.verify(accounts).findAllForUpdate(any(), anyCollection());
    order.verify(transactions).save(any(Transaction.class));
  }

  // ---------------------------------------------------------------- 锁分类的次序（F-003 决策 04）

  @Test
  @DisplayName("record 次序：锁账户 → 锁分类 → 领域的检查 → 保存（F-003 决策 04 的编排）")
  void recordLocksCategoryAfterAccountsBeforePolicyCheck() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of(dining));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    service.record(
        USER,
        LEDGER,
        expenseRequest(a.getId(), dining.getId(), "12.50", LocalDate.of(2026, 12, 20), "午饭"),
        key,
        "POST",
        PATH,
        RAW_BODY);

    // 收入支出恰好锁引用的这一个分类（转账没有分类，不锁，见 transferLocksBothAccountsBeforeSaving）
    verify(categories).findAllForUpdate(LEDGER, Set.of(dining.getId()));
    // 次序断言把检查排进去（policy 是包着真实实例的 spy）：检查被夹在两把锁和保存之间，是断言的事实，不是推理
    InOrder order = inOrder(accounts, categories, policy, transactions);
    order.verify(accounts).findAllForUpdate(any(), anyCollection());
    order.verify(categories).findAllForUpdate(LEDGER, Set.of(dining.getId()));
    order
        .verify(policy)
        .checkForRecord(any(), any(), any(), any(), anyInt(), anyInt(), anyInt(), any());
    order.verify(transactions).save(any(Transaction.class));
  }

  @Test
  @DisplayName("update 次序：锁账户 → 锁这一笔的分类（改没改都锁）→ 领域的检查 → 保存（F-003 决策 04 的编排）")
  void updateLocksCategoryEvenWhenUnchanged() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of(dining));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    // 请求里的分类和原来相同：没有改动的分类引用也锁（编辑时只要这一笔有分类就锁它，控制者更正过的口径）
    service.update(
        USER,
        LEDGER,
        transaction.getId(),
        expenseRequest(a.getId(), dining.getId(), "15", LocalDate.of(2026, 12, 20), "晚饭"));

    verify(categories).findAllForUpdate(LEDGER, Set.of(dining.getId()));
    // 检查被夹在两把锁和保存之间（policy 是包着真实实例的 spy，规则照常生效）
    InOrder order = inOrder(accounts, categories, policy, transactions);
    order.verify(accounts).findAllForUpdate(any(), anyCollection());
    order.verify(categories).findAllForUpdate(LEDGER, Set.of(dining.getId()));
    order
        .verify(policy)
        .checkForChange(any(), any(), any(), any(), any(), anyInt(), anyInt(), anyInt(), any());
    order.verify(transactions).save(transaction);
  }

  // ---------------------------------------------------------------- update

  @Test
  @DisplayName("update 改金额和备注：过了 checkForChange 才保存，响应带账户和分类的名称（TXN-I43、I46a 的编排）")
  void updateChangesAmountAndNoteThroughChecks() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of(dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    TransactionResponse response =
        service.update(
            USER,
            LEDGER,
            transaction.getId(),
            expenseRequest(a.getId(), dining.getId(), "15", LocalDate.of(2026, 12, 21), "晚饭"));

    assertThat(response.amount()).isEqualByComparingTo("15");
    assertThat(response.note()).isEqualTo("晚饭");
    assertThat(response.transactionDate()).isEqualTo(LocalDate.of(2026, 12, 21));
    assertThat(response.accountName()).isEqualTo("现金A");
    assertThat(response.categoryName()).isEqualTo("餐饮");
    verify(transactions).save(transaction);
    InOrder order = inOrder(accounts, transactions);
    order.verify(accounts).findAllForUpdate(any(), anyCollection());
    order.verify(transactions).save(transaction);
  }

  @Test
  @DisplayName("update 的类型和原来不一样：TXN_TYPE_IMMUTABLE，在条件必填之前判（TXN-I46 第五行的口径）")
  void updateWithTypeChangeFailsBeforeRequiredChecks() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.TRANSFER,
            new BigDecimal("12.50"),
            null,
            a.getId(),
            null,
            null,
            null,
            LocalDate.of(2026, 12, 20),
            null,
            null,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.update(USER, LEDGER, transaction.getId(), request))
        .isInstanceOf(TransactionException.class)
        .extracting(e -> ((TransactionException) e).getErrorCode(), Throwable::getMessage)
        .containsExactly(TransactionErrorCode.TXN_TYPE_IMMUTABLE, "交易的类型不能修改");
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("update 没改动的引用不查能不能用：账户归档后只改金额和备注能通过（TXN-I46a 的编排）")
  void updateWithUnchangedArchivedAccountStillPasses() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    a.archive(T0);
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of(dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    TransactionResponse response =
        service.update(
            USER,
            LEDGER,
            transaction.getId(),
            expenseRequest(a.getId(), dining.getId(), "40", LocalDate.of(2026, 12, 20), "改过的备注"));

    assertThat(response.amount()).isEqualByComparingTo("40");
    assertThat(response.note()).isEqualTo("改过的备注");
    assertThat(response.accountId()).isEqualTo(a.getId());
  }

  @Test
  @DisplayName("update 换了账户而新账户已归档：TXN_ACCOUNT_NOT_USABLE（改动了的引用才查，TXN-I46 第三行的编排）")
  void updateToArchivedAccountIsRejected() {
    Account a = cashAccount("现金A", "100", 0);
    Account archived = cashAccount("旧卡", "0", 1);
    archived.archive(T0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a, archived));
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId()))).thenReturn(List.of(dining));
    when(currencies.decimalsOf("CNY")).thenReturn(2);

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                transaction.getId(),
                expenseRequest(
                    archived.getId(), dining.getId(), "15", LocalDate.of(2026, 12, 21), null)))
        .isInstanceOf(TransactionException.class)
        .extracting(e -> ((TransactionException) e).getErrorCode())
        .isEqualTo(TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE);
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("update 不在路径里的账本或已删除的交易：404，什么都不锁（TXN-I42、I49 的编排）")
  void updateMissingOrDeletedTransactionIsNotFound() {
    when(transactions.findByLedgerIdAndId(LEDGER, UUID.randomUUID())).thenReturn(Optional.empty());
    Transaction deleted = recordedExpense(TODAY, UUID.randomUUID(), UUID.randomUUID());
    deleted.delete(T0, USER);
    when(transactions.findByLedgerIdAndId(LEDGER, deleted.getId()))
        .thenReturn(Optional.of(deleted));

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                UUID.randomUUID(),
                expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "1", TODAY, null)))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                deleted.getId(),
                expenseRequest(UUID.randomUUID(), UUID.randomUUID(), "1", TODAY, null)))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
  }

  // ---------------------------------------------------------------- get、list、delete

  @Test
  @DisplayName("get 不存在或已删除都是 404（TXN-I42、I49 的编排）")
  void getMissingOrDeletedIsNotFound() {
    when(transactions.findByLedgerIdAndId(eq(LEDGER), any())).thenReturn(Optional.empty());
    Transaction deleted = recordedExpense(TODAY, UUID.randomUUID(), UUID.randomUUID());
    deleted.delete(T0, USER);
    UUID deletedId = deleted.getId();
    when(transactions.findByLedgerIdAndId(LEDGER, deletedId)).thenReturn(Optional.of(deleted));

    assertThatThrownBy(() -> service.get(USER, LEDGER, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    assertThatThrownBy(() -> service.get(USER, LEDGER, deletedId))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  @Test
  @DisplayName("list 把接口从 1 起的页码换算成仓储从 0 起的页码，page、pageSize 照请求的回（TXN-I07 的编排）")
  void listConvertsPageToOneBasedRepositoryPage() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.search(eq(LEDGER), any(TransactionFilter.class), eq(1), eq(20)))
        .thenReturn(
            new TransactionSearchPage(
                List.of(transaction), 45, new BigDecimal("512.50"), new BigDecimal("312.50")));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(a));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));

    TransactionListResponse response =
        service.list(USER, LEDGER, filterByAccounts(a.getId()), 2, 20);

    assertThat(response.page()).isEqualTo(2);
    assertThat(response.pageSize()).isEqualTo(20);
    assertThat(response.total()).isEqualTo(45);
    assertThat(response.items()).hasSize(1);
    assertThat(response.items().getFirst().accountName()).isEqualTo("现金A");
    assertThat(response.incomeTotal()).isEqualByComparingTo("512.50");
    assertThat(response.expenseTotal()).isEqualByComparingTo("312.50");
  }

  @Test
  @DisplayName("list 不带账户时查全部流水，页码同样换算（TXN-I05 的编排）")
  void listWithoutAccountQueriesAll() {
    when(transactions.search(eq(LEDGER), any(TransactionFilter.class), eq(0), eq(20)))
        .thenReturn(searchPage(List.of(), 0));

    TransactionListResponse response = service.list(USER, LEDGER, noFilter(), 1, 20);

    assertThat(response.items()).isEmpty();
    assertThat(response.total()).isZero();
    // 没选分类时仓储收到的是空集（为空就不筛，SQL 里不出这一项）
    ArgumentCaptor<TransactionFilter> passed = ArgumentCaptor.forClass(TransactionFilter.class);
    verify(transactions).search(eq(LEDGER), passed.capture(), eq(0), eq(20));
    assertThat(passed.getValue().categoryIds()).isEmpty();
    verify(ledgerAccess).requireRead(USER, LEDGER);
  }

  @Test
  @DisplayName("list 先展开分类（含下级）再查仓储，展开后的集合替换进条件、其余九项照抄（F-003 决策 03 的编排）")
  void listExpandsCategoriesBeforeSearching() {
    // 餐饮 挂着下级 早餐：选中的 餐饮 展开成 餐饮 + 早餐（withDescendants 的规则本身由
    // CategoryPolicyDomainServiceTest 覆盖，这里核对的是“被调了、展开后的集合传给了仓储”）
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Category breakfast =
        Category.create(
            UUID.randomUUID(),
            LEDGER,
            CategoryType.EXPENSE,
            "早餐",
            Optional.of(dining.getId()),
            Optional.empty(),
            false,
            false,
            USER,
            2,
            T0);
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, breakfast));
    when(transactions.search(eq(LEDGER), any(TransactionFilter.class), eq(0), eq(20)))
        .thenReturn(searchPage(List.of(), 0));

    service.list(
        USER,
        LEDGER,
        new TransactionFilter(
            Set.of(a.getId()),
            Set.of(dining.getId()),
            Set.of(TransactionType.EXPENSE),
            "%早饭%",
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 27),
            new BigDecimal("1"),
            new BigDecimal("300"),
            Boolean.TRUE,
            Set.of()),
        1,
        20);

    // 先展开、后查仓储
    InOrder order = inOrder(categoryPolicy, transactions);
    order.verify(categoryPolicy).withDescendants(eq(Set.of(dining.getId())), anyList());
    order.verify(transactions).search(eq(LEDGER), any(TransactionFilter.class), eq(0), eq(20));
    // 传给仓储的条件：分类集合替换成展开后的（餐饮 + 早餐），其余八项照抄
    ArgumentCaptor<TransactionFilter> passed = ArgumentCaptor.forClass(TransactionFilter.class);
    verify(transactions).search(eq(LEDGER), passed.capture(), eq(0), eq(20));
    assertThat(passed.getValue().accountIds()).containsExactly(a.getId());
    assertThat(passed.getValue().categoryIds())
        .containsExactlyInAnyOrder(dining.getId(), breakfast.getId());
    assertThat(passed.getValue().types()).containsExactly(TransactionType.EXPENSE);
    assertThat(passed.getValue().keyword()).isEqualTo("%早饭%");
    assertThat(passed.getValue().dateFrom()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(passed.getValue().dateTo()).isEqualTo(LocalDate.of(2026, 12, 27));
    assertThat(passed.getValue().amountMin()).isEqualByComparingTo("1");
    assertThat(passed.getValue().amountMax()).isEqualByComparingTo("300");
    assertThat(passed.getValue().principal()).isTrue();
    assertThat(passed.getValue().memberProfileIds()).isEmpty();
  }

  @Test
  @DisplayName("日期区间前后颠倒：VALIDATION_FAILED，明细恰好一项 dateTo/RANGE（SRCH-I18 的编排）")
  void reversedDateRangeIsRejected() {
    TransactionFilter filter =
        TransactionFilter.of(
            List.of(),
            List.of(),
            List.of(),
            null,
            LocalDate.of(2026, 12, 27),
            LocalDate.of(2026, 12, 26),
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.list(USER, LEDGER, filter, 1, 20))
        .isInstanceOfSatisfying(
            DomainException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(ex.getDetails())
                  .extracting(ErrorDetail::field, ErrorDetail::code)
                  .containsExactly(tuple("dateTo", "RANGE"));
            });
    verify(transactions, never()).search(any(), any(), anyInt(), anyInt());
  }

  @Test
  @DisplayName("金额区间前后颠倒：VALIDATION_FAILED，明细恰好一项 amountMax/RANGE（SRCH-I20 的编排）")
  void reversedAmountRangeIsRejected() {
    TransactionFilter filter =
        TransactionFilter.of(
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            null,
            new BigDecimal("300"),
            new BigDecimal("60"),
            null,
            null);

    assertThatThrownBy(() -> service.list(USER, LEDGER, filter, 1, 20))
        .isInstanceOfSatisfying(
            DomainException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(ex.getDetails())
                  .extracting(ErrorDetail::field, ErrorDetail::code)
                  .containsExactly(tuple("amountMax", "RANGE"));
            });
    verify(transactions, never()).search(any(), any(), anyInt(), anyInt());
  }

  @Test
  @DisplayName("delete 先锁涉及的账户再删，已删除的和不存在的是 404（TXN-I48、I49、I50 的编排）")
  void deleteLocksThenMarksDeleted() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    Transaction transaction =
        recordedExpense(LocalDate.of(2026, 12, 20), a.getId(), dining.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(a));

    service.delete(USER, LEDGER, transaction.getId());

    assertThat(transaction.isDeleted()).isTrue();
    verify(transactions).save(transaction);
    InOrder order = inOrder(accounts, transactions);
    order.verify(accounts).findAllForUpdate(any(), anyCollection());
    order.verify(transactions).save(transaction);

    // 第二次删除：404，不再锁（TXN-I50）
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    assertThatThrownBy(() -> service.delete(USER, LEDGER, transaction.getId()))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  // ---------------------------------------------------------------- F-005：编辑的汇率语义（FX-U06）和字段集

  /** FX-U06 的编辑请求：交易币种保持美元（和账户不同），汇率三件套由用例给。 */
  private RecordTransactionRequest fxEditRequest(
      BigDecimal exchangeRate, Boolean restoreAutoRate, LocalDate date) {
    return new RecordTransactionRequest(
        TransactionType.EXPENSE,
        new BigDecimal("100"),
        ACCOUNT_ID,
        null,
        null,
        CATEGORY_ID,
        null,
        date,
        null,
        "USD",
        exchangeRate,
        null,
        null,
        restoreAutoRate);
  }

  private void stubFxEdit(Transaction transaction) {
    when(ledgers.getLedger(LEDGER)).thenReturn(fxLedger());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(accountA()));
    when(categories.findAllForUpdate(LEDGER, Set.of(CATEGORY_ID))).thenReturn(List.of(dining()));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(accountA()));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining()));
    when(currencies.decimalsOf("USD")).thenReturn(2);
    // 汇率查询替身按 2026-12-24 返回 7.00（FX-U06 的前置条件；账户币种人民币就是本位币，走同币种的分支不查它）
    when(rates.rate("USD", "CNY", "CNY", LocalDate.of(2026, 12, 24)))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.00"), LocalDate.of(2026, 12, 24), RateBasis.ON_DATE)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fxEditRateSemantics")
  @DisplayName("编辑外币交易的汇率语义四种：手动、恢复自动、自动重取、手动保持（FX-U06）")
  void updateExchangeRateSemantics(
      String description,
      Transaction existing,
      BigDecimal requestExchangeRate,
      Boolean restoreAutoRate,
      String expectedRate,
      String expectedSettled,
      ExchangeRateSource expectedSource) {
    LocalDate newDate = LocalDate.of(2026, 12, 24);
    stubFxEdit(existing);

    TransactionResponse response =
        service.update(
            USER,
            LEDGER,
            existing.getId(),
            fxEditRequest(requestExchangeRate, restoreAutoRate, newDate));

    assertThat(response.exchangeRate()).as("%s：汇率", description).isEqualByComparingTo(expectedRate);
    assertThat(response.settledAmount())
        .as("%s：实扣", description)
        .isEqualByComparingTo(expectedSettled);
    assertThat(response.exchangeRateSource()).as("%s：来源", description).isEqualTo(expectedSource);
    verify(transactions).save(existing);
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> fxEditRateSemantics() {
    return Stream.of(
        // 请求带 exchangeRate 7.25 → 按手动：汇率 7.25、实扣沿用原值 725.00、来源 MANUAL
        org.junit.jupiter.params.provider.Arguments.of(
            "带 exchangeRate 7.25（原 MANUAL）",
            recordedForeignExpenseStatic(
                new BigDecimal("7.25"), ExchangeRateSource.MANUAL, "725.00"),
            new BigDecimal("7.25"),
            null,
            "7.25",
            "725.00",
            ExchangeRateSource.MANUAL),
        // 带 restoreAutoRate:true → 汇率换成自动 7.00、实扣回默认（100 × 7.00 = 700.00）、来源 AUTO
        org.junit.jupiter.params.provider.Arguments.of(
            "带 restoreAutoRate:true（原 MANUAL）",
            recordedForeignExpenseStatic(
                new BigDecimal("7.25"), ExchangeRateSource.MANUAL, "725.00"),
            null,
            Boolean.TRUE,
            "7",
            "700.00",
            ExchangeRateSource.AUTO),
        // 什么都不带、原来源 AUTO → 按新日期重取 7.00、实扣回默认 700.00、来源 AUTO
        org.junit.jupiter.params.provider.Arguments.of(
            "什么都不带（原 AUTO）",
            recordedForeignExpenseStatic(new BigDecimal("7.10"), ExchangeRateSource.AUTO, "710.00"),
            null,
            null,
            "7",
            "700.00",
            ExchangeRateSource.AUTO),
        // 什么都不带、原来源 MANUAL → 汇率 7.25 不变、实扣沿用 725.00、来源 MANUAL
        org.junit.jupiter.params.provider.Arguments.of(
            "什么都不带（原 MANUAL）",
            recordedForeignExpenseStatic(
                new BigDecimal("7.25"), ExchangeRateSource.MANUAL, "725.00"),
            null,
            null,
            "7.25",
            "725.00",
            ExchangeRateSource.MANUAL));
  }

  /** 静态造数（MethodSource 里用）：FX-U06 的底子交易。 */
  private static Transaction recordedForeignExpenseStatic(
      BigDecimal exchangeRate, ExchangeRateSource source, String settledAmount) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER,
        TransactionType.EXPENSE,
        Money.of("100", "USD"),
        exchangeRate,
        source,
        settledAmount == null ? null : Money.of(settledAmount, "CNY"),
        settledAmount == null ? null : BigDecimal.ONE,
        2,
        LocalDate.of(2026, 12, 20),
        ACCOUNT_ID,
        CATEGORY_ID,
        false,
        null,
        null,
        USER,
        T0);
  }

  @Test
  @DisplayName("差额不大于 0 带 recordFee：VALIDATION_FAILED、明细恰好一条 recordFee/UNEXPECTED（FX-I05 的编排）")
  void recordFeeWithNonPositiveDifferenceFails() {
    Account a = accountA();
    Category dining = dining();
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    when(ledgers.getLedger(LEDGER)).thenReturn(fxLedger());
    stubReferences(a, dining);
    when(currencies.decimalsOf("USD")).thenReturn(2);
    when(rates.rate("USD", "CNY", "CNY", LocalDate.of(2026, 12, 20)))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.20"), LocalDate.of(2026, 12, 20), RateBasis.ON_DATE)));
    RecordTransactionRequest request = fxRecordRequest(LocalDate.of(2026, 12, 20), "720.00", true);

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("recordFee", "UNEXPECTED", "实际扣款金额不大于折算金额，没有手续费可记")));
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("币种不在账本启用的清单里：VALIDATION_FAILED、明细恰好一条 currency/UNEXPECTED（设计 2.4 节）")
  void currencyOutsideEnabledListFails() {
    Account a = accountA();
    Category dining = dining();
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    stubReferences(a, dining);
    RecordTransactionRequest request = fxRecordRequest(LocalDate.of(2026, 12, 20), "720.00", null);
    // 币种换成字典里有的、账本没启用的欧元（fxRecordRequest 给的是美元）
    RecordTransactionRequest eur =
        new RecordTransactionRequest(
            TransactionType.EXPENSE,
            new BigDecimal("100"),
            a.getId(),
            null,
            null,
            dining.getId(),
            null,
            LocalDate.of(2026, 12, 20),
            null,
            "EUR",
            null,
            new BigDecimal("720.00"),
            null,
            null);

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("currency", "UNEXPECTED", "币种必须是账户的币种，或者是本账本启用的币种")));
    assertThatThrownBy(() -> service.record(USER, LEDGER, eur, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getDetails())
        .isEqualTo(List.of(new ErrorDetail("currency", "UNEXPECTED", "币种必须是账户的币种，或者是本账本启用的币种")));
    verify(transactions, never()).save(any());
  }

  @Test
  @DisplayName("同币种的交易带实际扣款金额：VALIDATION_FAILED、明细恰好一条 settledAmount/UNEXPECTED（设计 2.4 节）")
  void sameCurrencyWithSettledAmountIsUnexpected() {
    Account a = cashAccount("现金A", "100", 0);
    Category dining = category("餐饮", CategoryType.EXPENSE, false);
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    stubReferences(a, dining);
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.EXPENSE,
            new BigDecimal("12.50"),
            a.getId(),
            null,
            null,
            dining.getId(),
            null,
            LocalDate.of(2026, 12, 20),
            null,
            null,
            null,
            new BigDecimal("12.50"),
            null,
            null);

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("settledAmount", "UNEXPECTED", "同币种的交易没有实际扣款金额")));
    verify(transactions, never()).save(any());
  }

  /** FX 消费的记一笔请求：美元记在人民币账户上，实扣和 recordFee 由用例给。 */
  private RecordTransactionRequest fxRecordRequest(
      LocalDate date, String settledAmount, Boolean recordFee) {
    return new RecordTransactionRequest(
        TransactionType.EXPENSE,
        new BigDecimal("100"),
        ACCOUNT_ID,
        null,
        null,
        CATEGORY_ID,
        null,
        date,
        null,
        "USD",
        null,
        settledAmount == null ? null : new BigDecimal(settledAmount),
        recordFee,
        null);
  }

  // ---------------------------------------------------------------- 造数和替身的辅助

  /** 不筛任何条件的查找条件（全部为空）。 */
  private static TransactionFilter noFilter() {
    return TransactionFilter.of(null, null, null, null, null, null, null, null, null, null);
  }

  /** 只按账户筛选的查找条件（其余为空）。 */
  private static TransactionFilter filterByAccounts(UUID... accountIds) {
    return TransactionFilter.of(
        List.of(accountIds), List.of(), List.of(), null, null, null, null, null, null, null);
  }

  /** 仓储替身的一页：替身没有算合计，给两个 0.00 占住响应的字段。 */
  private static TransactionSearchPage searchPage(List<Transaction> items, long total) {
    return new TransactionSearchPage(items, total, new BigDecimal("0.00"), new BigDecimal("0.00"));
  }

  /** 用例里的个人账本（成员档案的规则按账本的类型判，F-004 设计 1.5 节）。 */
  private static LedgerResponse personalLedger() {
    return new LedgerResponse(
        LEDGER,
        "个人账本",
        LedgerType.PERSONAL,
        "default",
        "CNY",
        List.of("CNY"),
        LedgerStatus.ACTIVE,
        T0,
        null);
  }

  /** FX 的用例里的个人账本：启用了美元（外币消费的币种必须在启用清单里，设计 2.4 节）。 */
  private static LedgerResponse fxLedger() {
    return new LedgerResponse(
        LEDGER,
        "个人账本",
        LedgerType.PERSONAL,
        "default",
        "CNY",
        List.of("CNY", "USD"),
        LedgerStatus.ACTIVE,
        T0,
        null);
  }

  /** 替身：锁回账户和分类（快照都从锁到的实例里取），名称的映射也照它们准备（响应的组装）。 */
  private void stubReferences(Account account, Category category) {
    if (account != null) {
      when(accounts.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(account));
      when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(account));
    }
    if (category != null) {
      when(categories.findAllForUpdate(LEDGER, Set.of(category.getId())))
          .thenReturn(List.of(category));
      when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(category));
    }
    when(currencies.decimalsOf("CNY")).thenReturn(2);
  }

  /** 造一个储蓄卡账户（真的聚合）：币种人民币，期初日期 2026-12-01。 */
  private static Account cashAccount(String name, String openingBalance, int sortOrder) {
    return cashAccount(UUID.randomUUID(), name, openingBalance, sortOrder);
  }

  /** 同 {@link #cashAccount(String, String, int)}，标识由调用方给。 */
  private static Account cashAccount(UUID id, String name, String openingBalance, int sortOrder) {
    return Account.create(
        id,
        LEDGER,
        name,
        AccountType.DEBIT_CARD,
        "CNY",
        null,
        sortOrder,
        Money.of(openingBalance, "CNY"),
        LocalDate.of(2026, 12, 1),
        null,
        USER,
        T0);
  }

  /** FX-U06 的账户 A：标识固定（底子交易引用它，锁的替身按它返回）。 */
  private static Account accountA() {
    return cashAccount(ACCOUNT_ID, "现金A", "100", 0);
  }

  /** FX-U06 的分类：标识固定（底子交易引用它，锁的替身按它返回）。 */
  private static Category dining() {
    return category(CATEGORY_ID, "餐饮", CategoryType.EXPENSE, false);
  }

  /** 造一个分类（从预置的种子行复制）。 */
  private static Category category(String name, CategoryType type, boolean principalFlow) {
    return Category.copyOfTemplate(
        UUID.randomUUID(),
        LEDGER,
        new CategoryTemplateView(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            type,
            name,
            false,
            principalFlow,
            1),
        T0);
  }

  /** 同 {@link #category(String, CategoryType, boolean)}，标识由调用方给。 */
  private static Category category(UUID id, String name, CategoryType type, boolean principalFlow) {
    return Category.copyOfTemplate(
        id,
        LEDGER,
        new CategoryTemplateView(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            type,
            name,
            false,
            principalFlow,
            1),
        T0);
  }

  /** 造一笔支出（真的聚合，不落库）。 */
  private Transaction recordedExpense(LocalDate date, UUID accountId, UUID categoryId) {
    return Transaction.record(
        UUID.randomUUID(),
        LEDGER,
        TransactionType.EXPENSE,
        Money.of("12.50", "CNY"),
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
        "午饭",
        USER,
        T0);
  }

  /** 造一笔转账（真的聚合，不落库）。 */
  private Transaction recordedTransfer(LocalDate date, UUID fromAccountId, UUID toAccountId) {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER,
        Money.of("60", "CNY"),
        BigDecimal.ONE,
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        "CNY",
        Money.of("60", "CNY"),
        BigDecimal.ONE,
        2,
        date,
        fromAccountId,
        toAccountId,
        null,
        "搬家",
        USER,
        T0);
  }

  /** 造一个合法的幂等键（必须是 UUID，TXN-I14a 的口径）。 */
  private static String aKey() {
    return UUID.randomUUID().toString();
  }
}
