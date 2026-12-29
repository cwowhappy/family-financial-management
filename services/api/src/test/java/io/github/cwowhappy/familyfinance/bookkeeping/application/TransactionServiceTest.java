package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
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
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.FxSettlementDomainService;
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
import java.util.Collection;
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
    // 损益的联动用包着真实实现的实例（仓储、定位器和标识生成器都是上面的替身）：联动的行为是真的，替身只替到仓储这一层
    FxGainLossLinker fxLinker =
        new FxGainLossLinker(
            transactions, categories, presetCategories, new UuidV7Generator(clock));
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
            fxLinker,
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

  /** FX-U06 的编辑请求：交易币种保持美元（和账户不同），汇率三件套由用例给；账户由用例给（币种对变了的行换成别的币种的账户）。 */
  private RecordTransactionRequest fxEditRequest(
      UUID accountId, BigDecimal exchangeRate, Boolean restoreAutoRate, LocalDate date) {
    return new RecordTransactionRequest(
        TransactionType.EXPENSE,
        new BigDecimal("100"),
        accountId,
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
        restoreAutoRate,
        null,
        null);
  }

  /** FX-U06 币种对变了的那一行用的日元账户（标识固定，锁定替身按它返回）。 */
  private static final UUID JPY_ACCOUNT_ID = UUID.randomUUID();

  /** 造一个日元账户（真的聚合）：其余同 {@link #accountA()}。 */
  private static Account jpyAccount() {
    return Account.create(
        JPY_ACCOUNT_ID,
        LEDGER,
        "现金D",
        AccountType.DEBIT_CARD,
        "JPY",
        null,
        2,
        Money.of("10000", "JPY"),
        LocalDate.of(2026, 12, 1),
        null,
        USER,
        T0);
  }

  private void stubFxEdit(Transaction transaction, UUID accountId) {
    when(ledgers.getLedger(LEDGER)).thenReturn(fxLedger());
    when(transactions.findByLedgerIdAndId(LEDGER, transaction.getId()))
        .thenReturn(Optional.of(transaction));
    Account target = accountId.equals(ACCOUNT_ID) ? accountA() : jpyAccount();
    // 锁定列表把原来引用的账户和改后的账户都给出来（update 把改动前后的引用合起来锁）
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(List.of(accountA(), target));
    when(categories.findAllForUpdate(LEDGER, Set.of(CATEGORY_ID))).thenReturn(List.of(dining()));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(accountA(), target));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining()));
    when(currencies.decimalsOf("USD")).thenReturn(2);
    // 汇率查询替身按 2026-12-24 返回 7.00（FX-U06 的前置条件；账户币种人民币就是本位币，走同币种的分支不查它）
    when(rates.rate("USD", "CNY", "CNY", LocalDate.of(2026, 12, 24)))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("7.00"), LocalDate.of(2026, 12, 24), RateBasis.ON_DATE)));
    // 币种对变了的那一行（换到日元账户）：USD→JPY 的自动交叉汇率 7.20 ÷ 0.048 = 150
    when(rates.rate("USD", "JPY", "CNY", LocalDate.of(2026, 12, 24)))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("150"), LocalDate.of(2026, 12, 24), RateBasis.ON_DATE)));
    // “实扣→本位币”的那条腿：JPY→CNY
    when(rates.rateToBase("JPY", "CNY", LocalDate.of(2026, 12, 24)))
        .thenReturn(
            Optional.of(
                new ResolvedRate(
                    new BigDecimal("0.048"), LocalDate.of(2026, 12, 24), RateBasis.ON_DATE)));
    when(currencies.decimalsOf("JPY")).thenReturn(0);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fxEditRateSemantics")
  @DisplayName("编辑外币交易的汇率语义六种：手动、恢复自动、自动重取、手动保持、币种对变了重取、没变才沿用（FX-U06）")
  void updateExchangeRateSemantics(
      String description,
      Transaction existing,
      java.util.UUID accountId,
      BigDecimal requestExchangeRate,
      Boolean restoreAutoRate,
      String expectedRate,
      String expectedSettled,
      ExchangeRateSource expectedSource) {
    LocalDate newDate = LocalDate.of(2026, 12, 24);
    stubFxEdit(existing, accountId == null ? ACCOUNT_ID : accountId);

    TransactionResponse response =
        service.update(
            USER,
            LEDGER,
            existing.getId(),
            fxEditRequest(
                accountId == null ? ACCOUNT_ID : accountId,
                requestExchangeRate,
                restoreAutoRate,
                newDate));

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
            null,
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
            null,
            "7.25",
            "725.00",
            ExchangeRateSource.MANUAL),
        // 币种对变了（换成日元账户）、原 MANUAL、不带汇率：旧值属于旧的币种对，不沿用——
        // 按新币种对重取交叉 150、实扣回默认 100 × 150 = 15000（日元 0 位）、来源 AUTO（评审修复轮加的两行）
        org.junit.jupiter.params.provider.Arguments.of(
            "币种对变了（原 MANUAL）：重取",
            recordedForeignExpenseStatic(
                new BigDecimal("7.25"), ExchangeRateSource.MANUAL, "725.00"),
            JPY_ACCOUNT_ID,
            null,
            null,
            "150",
            "15000",
            ExchangeRateSource.AUTO),
        // 币种对没变、原 MANUAL、不带汇率：照旧沿用（钉住“只在币种对变了时”这一条，免得把 FX-I12 的语义改坏）
        org.junit.jupiter.params.provider.Arguments.of(
            "币种对没变（原 MANUAL）：沿用",
            recordedForeignExpenseStatic(
                new BigDecimal("7.25"), ExchangeRateSource.MANUAL, "725.00"),
            ACCOUNT_ID,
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
            null,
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
            null,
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
        null,
        null,
        null);
  }

  // ------------------------------------------- F-005：跨币种转账与汇兑损益（TRF-I09 的四行、TRF-I08、GR-20、FX-I14）

  /** 跨币种转账的转入账户 C（美元），标识固定（锁定替身按它返回）。 */
  private static final UUID USD_ACCOUNT_ID = UUID.randomUUID();

  /** 同币种转账的第二个人民币账户 A2，标识固定。 */
  private static final UUID SECOND_CNY_ACCOUNT_ID = UUID.randomUUID();

  private static final UUID GAIN_CATEGORY_ID = UUID.randomUUID();

  private static final UUID LOSS_CATEGORY_ID = UUID.randomUUID();

  /** 损益联动的用例里的转账日期（TRF-I09 的底子转账都是这一天）。 */
  private static final LocalDate TRANSFER_DATE = LocalDate.of(2026, 12, 20);

  /** 转出账户 A：人民币（标识固定，锁定替身按它返回）。 */
  private static Account cnyAccountA() {
    return cashAccount(ACCOUNT_ID, "现金A", "100", 0);
  }

  /** 转入账户 C：美元（真的聚合）。 */
  private static Account usdAccountC() {
    return Account.create(
        USD_ACCOUNT_ID,
        LEDGER,
        "现金C",
        AccountType.DEBIT_CARD,
        "USD",
        null,
        1,
        Money.of("500", "USD"),
        LocalDate.of(2026, 12, 1),
        null,
        USER,
        T0);
  }

  /** 汇兑收益的分类（真的聚合，从预置行复制）。 */
  private static Category gainCategory() {
    return Category.copyOfTemplate(
        GAIN_CATEGORY_ID,
        LEDGER,
        new CategoryTemplateView(
            PresetCategoryLocator.EXCHANGE_GAIN_TEMPLATE_ID,
            CategoryType.INCOME,
            "汇兑收益",
            false,
            false,
            1),
        T0);
  }

  /** 汇兑损失的分类（真的聚合）。 */
  private static Category lossCategory() {
    return Category.copyOfTemplate(
        LOSS_CATEGORY_ID,
        LEDGER,
        new CategoryTemplateView(
            PresetCategoryLocator.EXCHANGE_LOSS_TEMPLATE_ID,
            CategoryType.EXPENSE,
            "汇兑损失",
            false,
            false,
            1),
        T0);
  }

  /** 一笔跨币种转账 A→C（真的聚合，不落库）：转出腿 100.00 × 1、转入腿 toAmount × 7.20。 */
  private static Transaction crossCurrencyTransfer(String toAmount) {
    return Transaction.transfer(
        UUID.randomUUID(),
        LEDGER,
        Money.of("100", "CNY"),
        BigDecimal.ONE,
        FxSettlementDomainService.conversionRateOf(
            Money.of("100", "CNY"), Money.of(toAmount, "USD")),
        ExchangeRateSource.AUTO,
        "USD",
        Money.of(toAmount, "USD"),
        new BigDecimal("7.20"),
        2,
        TRANSFER_DATE,
        ACCOUNT_ID,
        USD_ACCOUNT_ID,
        null,
        null,
        USER,
        T0);
  }

  /** 一行已有的汇兑损益（真的聚合）：类型和金额由用例给，挂在转入账户名下、指向底子转账。 */
  private static Transaction existingFxRow(
      TransactionType type, String amount, UUID categoryId, UUID transferId) {
    return Transaction.recordExchangeGainLoss(
        UUID.randomUUID(),
        LEDGER,
        type,
        Money.of(amount, "CNY"),
        TRANSFER_DATE,
        2,
        categoryId,
        USD_ACCOUNT_ID,
        transferId,
        null,
        T0);
  }

  /** 把跨币种转账的编排替身备好：两个账户、两条到本位币的汇率、交叉汇率、损益分类。 */
  private void stubCrossCurrencyTransfer(Transaction transfer) {
    when(transactions.findByLedgerIdAndId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(transfer));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(List.of(cnyAccountA(), usdAccountC()));
    when(accounts.findAllByLedgerId(LEDGER, true))
        .thenReturn(List.of(cnyAccountA(), usdAccountC()));
    when(currencies.decimalsOf("USD")).thenReturn(2);
    when(rates.rateToBase("USD", "CNY", TRANSFER_DATE))
        .thenReturn(
            Optional.of(
                new ResolvedRate(new BigDecimal("7.20"), TRANSFER_DATE, RateBasis.ON_DATE)));
    when(rates.rate("CNY", "USD", "CNY", TRANSFER_DATE))
        .thenReturn(
            Optional.of(
                new ResolvedRate(new BigDecimal("0.138889"), TRANSFER_DATE, RateBasis.ON_DATE)));
    when(presetCategories.find(
            LEDGER, PresetCategoryLocator.EXCHANGE_GAIN_TEMPLATE_ID, CategoryType.INCOME, "汇兑收益"))
        .thenReturn(Optional.of(gainCategory()));
    when(presetCategories.find(
            LEDGER, PresetCategoryLocator.EXCHANGE_LOSS_TEMPLATE_ID, CategoryType.EXPENSE, "汇兑损失"))
        .thenReturn(Optional.of(lossCategory()));
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenAnswer(invocation -> {
          Collection<?> ids = invocation.getArgument(1);
          return ids.contains(GAIN_CATEGORY_ID) ? List.of(gainCategory()) : List.of(lossCategory());
        });
  }

  /** 跨币种转账的编辑请求：只改转入金额（其余照底子），转出金额 100、日期不变。 */
  private RecordTransactionRequest transferEditRequest(String toAmount) {
    return new RecordTransactionRequest(
        TransactionType.TRANSFER,
        new BigDecimal("100"),
        null,
        ACCOUNT_ID,
        USD_ACCOUNT_ID,
        null,
        null,
        TRANSFER_DATE,
        null,
        null,
        null,
        null,
        null,
        null,
        toAmount == null ? null : new BigDecimal(toAmount),
        null);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fxLinkageRows")
  @DisplayName("损益行的联动三行：没有→建、同向→改、异向→删旧建新（TRF-I09 ①②③ 的编排）")
  void updateTransferLinksTheFxRow(
      String description,
      TransactionType existingType,
      String existingAmount,
      String editedToAmount,
      TransactionType expectedType,
      String expectedAmount) {
    // 底子转账统一是 ③ 的形状（转入 13.00、两腿 100.00/93.60、损失 6.40）；“原来没有损益行”用替身返回空表达——
    // 联动只看“查到查不到”，和底子转账自身的差额无关
    Transaction transfer = crossCurrencyTransfer("13.00");
    UUID transferId = transfer.getId();
    Transaction existingRow =
        existingType == null
            ? null
            : existingFxRow(
                existingType,
                existingAmount,
                existingType == TransactionType.INCOME ? GAIN_CATEGORY_ID : LOSS_CATEGORY_ID,
                transferId);
    if (existingRow != null) {
      when(transactions.findByLedgerIdAndRelatedTransactionId(LEDGER, transferId))
          .thenReturn(Optional.of(existingRow));
    }
    stubCrossCurrencyTransfer(transfer);

    service.update(USER, LEDGER, transferId, transferEditRequest(editedToAmount));

    // 编辑后的两腿是 100.00 / 100.80，收益 0.80
    ArgumentCaptor<Transaction> saved = ArgumentCaptor.forClass(Transaction.class);
    verify(transactions, atLeastOnce()).save(saved.capture());
    List<Transaction> savedFxRows =
        saved.getAllValues().stream()
            .filter(row -> row.getSource() == TransactionSource.FX_GAIN_LOSS)
            .toList();
    if (existingRow == null) {
      // ①：原来没有而差额不是 0 → 建一行新的，不再有别的损益行
      assertThat(savedFxRows).as("%s：恰好建了一行损益", description).hasSize(1);
      Transaction newRow = savedFxRows.getFirst();
      assertThat(newRow.isDeleted()).as("%s：新行不是删除的", description).isFalse();
      assertThat(newRow.getType()).as("%s：新行的类型", description).isEqualTo(expectedType);
      assertThat(newRow.getAmount().amount())
          .as("%s：新行的金额", description)
          .isEqualByComparingTo(expectedAmount);
      assertThat(newRow.getRelatedTransactionId())
          .as("%s：指向这笔转账", description)
          .contains(transferId);
      assertThat(newRow.getAccountId()).as("%s：挂在转入账户名下", description).isEqualTo(USD_ACCOUNT_ID);
      return;
    }
    if (existingRow.getType() == expectedType) {
      // ②：同向 → 原行金额改成新的差额，不再建新行
      assertThat(existingRow.isDeleted()).as("%s：同向的行不删", description).isFalse();
      assertThat(existingRow.getType()).as("%s：类型不变", description).isEqualTo(expectedType);
      assertThat(existingRow.getAmount().amount())
          .as("%s：金额改成新的差额", description)
          .isEqualByComparingTo(expectedAmount);
      assertThat(savedFxRows).as("%s：动的只有原来那一行，没有建新行", description).containsExactly(existingRow);
      return;
    }
    // ③：方向变了 → 旧行逻辑删、新行是目标方向（Transaction.change 不让改类型）
    assertThat(existingRow.isDeleted()).as("%s：旧行逻辑删", description).isTrue();
    verify(transactions).save(existingRow);
    assertThat(savedFxRows).as("%s：删了旧的一行、建了新的一行", description).hasSize(2);
    Transaction newRow =
        savedFxRows.stream().filter(row -> !row.isDeleted()).findFirst().orElseThrow();
    assertThat(newRow.getType()).as("%s：新行的类型", description).isEqualTo(expectedType);
    assertThat(newRow.getAmount().amount())
        .as("%s：新行的金额", description)
        .isEqualByComparingTo(expectedAmount);
    assertThat(newRow.getRelatedTransactionId()).as("%s：指向这笔转账", description).contains(transferId);
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> fxLinkageRows() {
    return Stream.of(
        // ①：替身里没有已存的损益行，编辑转入 14.00（收益 0.80）→ 建一行收益 0.80
        org.junit.jupiter.params.provider.Arguments.of(
            "原来没有而差额不是 0：建", null, null, "14.00", TransactionType.INCOME, "0.80"),
        // ②：已存的损益行是收益 0.01（同向），编辑转入 14.00（收益 0.80）→ 原行金额改成 0.80
        org.junit.jupiter.params.provider.Arguments.of(
            "有且同向：改", TransactionType.INCOME, "0.01", "14.00", TransactionType.INCOME, "0.80"),
        // ③：已存的损益行是支出 6.40（异向），编辑转入 14.00（收益 0.80）→ 删旧建新
        org.junit.jupiter.params.provider.Arguments.of(
            "方向变了：删旧建新", TransactionType.EXPENSE, "6.40", "14.00", TransactionType.INCOME, "0.80"));
  }

  @Test
  @DisplayName("差额变 0：编辑后两腿相等，损益行逻辑删、不建新行（TRF-I09 ④ 的编排）")
  void updateTransferToZeroDifferenceDeletesTheFxRow() {
    // ④ 的底子照用例：D（日元）→A（人民币）转出 1000、转入 48.00，两腿 48.00/48.00 差额 0 没有损益行；
    // 改成转入 50.00 建了收益 2.00 之后，再改回 48.00 差额变 0——这里直接造“已有收益行、编辑回两腿相等”的形状
    Account jpyAccount =
        Account.create(
            UUID.randomUUID(),
            LEDGER,
            "现金D",
            AccountType.DEBIT_CARD,
            "JPY",
            null,
            2,
            Money.of("10000", "JPY"),
            LocalDate.of(2026, 12, 1),
            null,
            USER,
            T0);
    Transaction transfer =
        Transaction.transfer(
            UUID.randomUUID(),
            LEDGER,
            Money.of("1000", "JPY"),
            new BigDecimal("0.048"),
            new BigDecimal("0.048"),
            ExchangeRateSource.AUTO,
            "CNY",
            Money.of("50.00", "CNY"),
            BigDecimal.ONE,
            2,
            TRANSFER_DATE,
            jpyAccount.getId(),
            ACCOUNT_ID,
            null,
            null,
            USER,
            T0);
    Transaction fxRow =
        existingFxRow(TransactionType.INCOME, "2.00", GAIN_CATEGORY_ID, transfer.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(transfer));
    when(transactions.findByLedgerIdAndRelatedTransactionId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(fxRow));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(List.of(jpyAccount, cnyAccountA()));
    when(accounts.findAllByLedgerId(LEDGER, true)).thenReturn(List.of(jpyAccount, cnyAccountA()));
    when(rates.rateToBase("JPY", "CNY", TRANSFER_DATE))
        .thenReturn(
            Optional.of(
                new ResolvedRate(new BigDecimal("0.048"), TRANSFER_DATE, RateBasis.ON_DATE)));
    when(currencies.decimalsOf("JPY")).thenReturn(0);
    when(presetCategories.find(
            LEDGER, PresetCategoryLocator.EXCHANGE_GAIN_TEMPLATE_ID, CategoryType.INCOME, "汇兑收益"))
        .thenReturn(Optional.of(gainCategory()));

    // 编辑转入 48.00：两腿 48.00/48.00，差额 0
    service.update(
        USER,
        LEDGER,
        transfer.getId(),
        new RecordTransactionRequest(
            TransactionType.TRANSFER,
            new BigDecimal("1000"),
            null,
            jpyAccount.getId(),
            ACCOUNT_ID,
            null,
            null,
            TRANSFER_DATE,
            null,
            null,
            null,
            null,
            null,
            null,
            new BigDecimal("48.00"),
            null));

    assertThat(fxRow.isDeleted()).as("差额 0 时损益行逻辑删").isTrue();
    ArgumentCaptor<Transaction> saved = ArgumentCaptor.forClass(Transaction.class);
    verify(transactions, atLeastOnce()).save(saved.capture());
    assertThat(saved.getAllValues())
        .as("保存的是转账行和被删的损益行，没有建新行")
        .containsExactlyInAnyOrder(transfer, fxRow);
  }

  @Test
  @DisplayName("删除转账把名下还没删除的损益行一起逻辑删，同一个编排里先后保存（GR-20；TRF-I10 的编排）")
  void deleteTransferDeletesTheLinkedFxRow() {
    Transaction transfer = crossCurrencyTransfer("13.89");
    Transaction fxRow =
        existingFxRow(TransactionType.INCOME, "0.01", GAIN_CATEGORY_ID, transfer.getId());
    when(transactions.findByLedgerIdAndId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(transfer));
    when(transactions.findByLedgerIdAndRelatedTransactionId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(fxRow));
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(List.of(cnyAccountA(), usdAccountC()));

    service.delete(USER, LEDGER, transfer.getId());

    assertThat(transfer.isDeleted()).as("转账行逻辑删").isTrue();
    assertThat(fxRow.isDeleted()).as("损益行跟着逻辑删").isTrue();
    InOrder order = inOrder(transactions);
    order.verify(transactions).save(transfer);
    order.verify(transactions).save(fxRow);
  }

  @Test
  @DisplayName("删除差额为 0 的转账：没有损益行可带走，只删转账自己")
  void deleteTransferWithoutFxRowDeletesOnlyTheTransfer() {
    Transaction transfer = crossCurrencyTransfer("13.89");
    when(transactions.findByLedgerIdAndId(LEDGER, transfer.getId()))
        .thenReturn(Optional.of(transfer));
    when(transactions.findByLedgerIdAndRelatedTransactionId(LEDGER, transfer.getId()))
        .thenReturn(Optional.empty());
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(List.of(cnyAccountA(), usdAccountC()));

    service.delete(USER, LEDGER, transfer.getId());

    assertThat(transfer.isDeleted()).isTrue();
    verify(transactions, times(1)).save(any(Transaction.class));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fxRowAccessKinds")
  @DisplayName("update、delete 碰到汇兑损益行抛 TXN_FX_NOT_EDITABLE，且不加锁、不保存（TRF-I08 的编排）")
  void fxRowAccessIsRejectedBeforeLocking(String description, boolean delete) {
    Transaction fxRow =
        existingFxRow(TransactionType.EXPENSE, "0.01", LOSS_CATEGORY_ID, UUID.randomUUID());
    when(transactions.findByLedgerIdAndId(LEDGER, fxRow.getId())).thenReturn(Optional.of(fxRow));

    if (delete) {
      assertThatThrownBy(() -> service.delete(USER, LEDGER, fxRow.getId()))
          .isInstanceOf(TransactionException.class)
          .extracting(e -> ((TransactionException) e).getErrorCode())
          .isEqualTo(TransactionErrorCode.TXN_FX_NOT_EDITABLE);
    } else {
      assertThatThrownBy(() ->
              service.update(
                  USER,
                  LEDGER,
                  fxRow.getId(),
                  new RecordTransactionRequest(
                      TransactionType.EXPENSE,
                      new BigDecimal("0.02"),
                      UUID.randomUUID(),
                      null,
                      null,
                      UUID.randomUUID(),
                      null,
                      LocalDate.of(2026, 12, 20),
                      null,
                      null,
                      null,
                      null,
                      null,
                      null,
                      null,
                      null)))
          .isInstanceOf(TransactionException.class)
          .extracting(e -> ((TransactionException) e).getErrorCode())
          .isEqualTo(TransactionErrorCode.TXN_FX_NOT_EDITABLE);
    }
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
    verify(transactions, never()).save(any());
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> fxRowAccessKinds() {
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of("编辑", false),
        org.junit.jupiter.params.provider.Arguments.of("删除", true));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("transferFieldSetRequests")
  @DisplayName(
      "字段集五行：转账带 exchangeRate、currency、restoreAutoRate、同币种转账带 conversionRate、收入支出带 conversionRate 各是 UNEXPECTED（FX-I14 的编排）")
  void transferFieldSetIsRejected(
      String description, RecordTransactionRequest request, String field, String message) {
    String key = aKey();
    stubIdempotencyNewKey(key, "fp1");
    // 锁定替身把三个账户都给出来：跨币种的两个、同币种行的第二个人民币账户（字段集的检查在锁账户之后）
    when(accounts.findAllForUpdate(eq(LEDGER), anyCollection()))
        .thenReturn(
            List.of(
                cnyAccountA(),
                Account.create(
                    SECOND_CNY_ACCOUNT_ID,
                    LEDGER,
                    "现金A2",
                    AccountType.DEBIT_CARD,
                    "CNY",
                    null,
                    1,
                    Money.of("0", "CNY"),
                    LocalDate.of(2026, 12, 1),
                    null,
                    USER,
                    T0),
                usdAccountC()));

    assertThatThrownBy(() -> service.record(USER, LEDGER, request, key, "POST", PATH, RAW_BODY))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    verify(transactions, never()).save(any());
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> transferFieldSetRequests() {
    return Stream.of(
        // 转账（两个账户币种不同）带 exchangeRate：那条汇率是“转出币种→本位币”，转账不认（补充说明更正 2）
        org.junit.jupiter.params.provider.Arguments.of(
            "转账带 exchangeRate",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("100"),
                null,
                ACCOUNT_ID,
                USD_ACCOUNT_ID,
                null,
                null,
                TRANSFER_DATE,
                null,
                null,
                new BigDecimal("7.25"),
                null,
                null,
                null,
                null,
                null),
            "exchangeRate",
            "转账不认手动汇率"),
        // 同币种转账带 conversionRate：两个账户币种相同时跨币种的字段不认（TRF-I01 的第二次、FX-I14）
        org.junit.jupiter.params.provider.Arguments.of(
            "同币种转账带 conversionRate",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("100"),
                null,
                ACCOUNT_ID,
                SECOND_CNY_ACCOUNT_ID,
                null,
                null,
                TRANSFER_DATE,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                new BigDecimal("1")),
            "conversionRate",
            "同币种的转账不认转出→转入的汇率"),
        // 收入支出带 conversionRate：只有转账有（FX-I14）
        org.junit.jupiter.params.provider.Arguments.of(
            "收入支出带 conversionRate",
            new RecordTransactionRequest(
                TransactionType.EXPENSE,
                new BigDecimal("12.50"),
                ACCOUNT_ID,
                null,
                null,
                CATEGORY_ID,
                null,
                TRANSFER_DATE,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                new BigDecimal("1")),
            "conversionRate",
            "只有转账有转出→转入的汇率"),
        // 跨币种转账带 currency：币种本身就在转账的拒绝之列（设计 2.4 节的字段集表“转账”行的第一项）
        org.junit.jupiter.params.provider.Arguments.of(
            "跨币种转账带 currency",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("100"),
                null,
                ACCOUNT_ID,
                USD_ACCOUNT_ID,
                null,
                null,
                TRANSFER_DATE,
                null,
                "USD",
                null,
                null,
                null,
                null,
                null,
                null),
            "currency",
            "转账不认交易的币种"),
        // 跨币种转账带 restoreAutoRate：恢复自动汇率只属于外币消费的编辑（设计 2.4 节，同一行的第五项）
        org.junit.jupiter.params.provider.Arguments.of(
            "跨币种转账带 restoreAutoRate",
            new RecordTransactionRequest(
                TransactionType.TRANSFER,
                new BigDecimal("100"),
                null,
                ACCOUNT_ID,
                USD_ACCOUNT_ID,
                null,
                null,
                TRANSFER_DATE,
                null,
                null,
                null,
                null,
                null,
                Boolean.TRUE,
                null,
                null),
            "restoreAutoRate",
            "转账不认恢复自动汇率"));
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
