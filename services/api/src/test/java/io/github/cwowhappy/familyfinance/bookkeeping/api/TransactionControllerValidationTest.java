package io.github.cwowhappy.familyfinance.bookkeeping.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.bookkeeping.application.FxGainLossLinker;
import io.github.cwowhappy.familyfinance.bookkeeping.application.PresetCategoryLocator;
import io.github.cwowhappy.familyfinance.bookkeeping.application.TransactionDefaultsService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.TransactionService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.RequestFingerprint;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.TransactionPolicyDomainService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateQueryService;
import io.github.cwowhappy.familyfinance.family.application.MemberProfileAccess;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUserArgumentResolver;
import io.github.cwowhappy.familyfinance.shared.api.GlobalExceptionHandler;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 记一笔的请求在接口边缘的校验（TXN-I14、I14a、I17、I23、I63 里和参数有关的行，见 test-cases/记账.md 2.2 节）： 格式的问题由 Bean
 * Validation 拦（明细码用约束的名字，接口设计 5.1 节）；缺幂等键、键不是 UUID、转账缺转入账户 由应用服务抛 {@code VALIDATION_FAILED}，借真的
 * {@link TransactionService}（协作者用替身）在独立环境里走到它们。
 *
 * <p>用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler} 和 {@link RawBodyCachingAdvice}。
 * 这个版本（Spring Framework 7.0.12）的 standaloneSetup 把 {@code setControllerAdvice} 注册的 advice bean 放进
 * StubWebApplicationContext， {@code RequestMappingHandlerAdapter} 初始化时从上下文里找
 * {@code @RestControllerAdvice} 的 bean 组装 advice 链，所以两个都生效； MockHttpServletRequest 支持属性， advice 经
 * {@code RequestContextHolder} 把原始正文放进请求属性、Controller 再取出来，链路在独立环境里和完整环境一致（2026-12-27
 * 按字节码核实并在用例里断言）。
 */
class TransactionControllerValidationTest {

  private static final String PATH = "/api/v1/ledgers/{ledgerId}/transactions";

  private final AccountRepository accounts = mock(AccountRepository.class);

  private final TransactionRepository transactions = mock(TransactionRepository.class);

  private final CategoryRepository categories = mock(CategoryRepository.class);

  private final IdempotencyGateway idempotency = mock(IdempotencyGateway.class);

  private final RequestFingerprint fingerprint = mock(RequestFingerprint.class);

  private final CurrencyQueryService currencies = mock(CurrencyQueryService.class);

  private final ExchangeRateQueryService rates = mock(ExchangeRateQueryService.class);

  private final PresetCategoryLocator presetCategories = mock(PresetCategoryLocator.class);

  /** 损益联动的替身：切片里走到应用服务的用例都在它的分支之前抛出（字段集、成员档案）。 */
  private final FxGainLossLinker fxLinker = mock(FxGainLossLinker.class);

  private final LedgerAccessService ledgerAccess = mock(LedgerAccessService.class);

  /** 账本的应用服务替身和成员档案查询替身：切片里走到应用服务的用例都在账本类型判定之前抛出（F-004）。 */
  private final LedgerService ledgers = mock(LedgerService.class);

  private final MemberProfileAccess memberProfiles = mock(MemberProfileAccess.class);

  private MockMvc mockMvc;

  private UUID ledgerId;

  @BeforeEach
  void setUp() {
    TransactionService transactionService =
        new TransactionService(
            accounts,
            transactions,
            categories,
            idempotency,
            fingerprint,
            new TransactionPolicyDomainService(),
            new CategoryPolicyDomainService(),
            currencies,
            rates,
            presetCategories,
            fxLinker,
            ledgerAccess,
            ledgers,
            memberProfiles,
            new io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator(
                Clock.fixed(Instant.parse("2026-12-26T18:00:00Z"), ZoneOffset.UTC)),
            Clock.fixed(Instant.parse("2026-12-26T18:00:00Z"), ZoneOffset.UTC));
    // 走到应用服务深处的用例（过了校验的合法请求、金额小数位）：成员档案的规则按账本的类型判，切片里的账本按个人账本放行
    when(ledgers.getLedger(any()))
        .thenReturn(
            new io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse(
                ledgerId,
                "个人账本",
                io.github.cwowhappy.familyfinance.ledger.domain.LedgerType.PERSONAL,
                "default",
                "CNY",
                List.of("CNY"),
                io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus.ACTIVE,
                Instant.parse("2026-12-26T18:00:00Z"),
                null));
    when(memberProfiles.namesOf(any())).thenReturn(Map.of());
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new TransactionController(
                    transactionService, mock(TransactionDefaultsService.class)))
            .setControllerAdvice(new GlobalExceptionHandler(), new RawBodyCachingAdvice())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();
    // 当前用户：独立环境里过滤器不跑，直接放进安全上下文（参数解析器从这里取）
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                new CurrentUser(UUID.randomUUID(), UUID.randomUUID(), false), null));
    ledgerId = UUID.randomUUID();
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  /** TXN-I17 的表驱动：每行一次请求、只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<Arguments> invalidBodies() {
    String twoHundredOne = "字".repeat(201);
    String validHeader = "Idempotency-Key: " + UUID.randomUUID();
    return Stream.of(
        Arguments.of(
            validHeader,
            "{\"type\":\"EXPENSE\",\"amount\":\"0\",\"accountId\":\""
                + UUID.randomUUID()
                + "\",\"categoryId\":\""
                + UUID.randomUUID()
                + "\",\"transactionDate\":\"2026-12-20\"}",
            "amount",
            "POSITIVE"),
        Arguments.of(
            validHeader,
            "{\"type\":\"EXPENSE\",\"amount\":\"-5\",\"accountId\":\""
                + UUID.randomUUID()
                + "\",\"categoryId\":\""
                + UUID.randomUUID()
                + "\",\"transactionDate\":\"2026-12-20\"}",
            "amount",
            "POSITIVE"),
        Arguments.of(
            validHeader,
            "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\""
                + UUID.randomUUID()
                + "\",\"categoryId\":\""
                + UUID.randomUUID()
                + "\",\"transactionDate\":\"2026-12-20\",\"note\":\""
                + twoHundredOne
                + "\"}",
            "note",
            "SIZE"),
        Arguments.of(
            validHeader,
            "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\""
                + UUID.randomUUID()
                + "\",\"categoryId\":\""
                + UUID.randomUUID()
                + "\"}",
            "transactionDate",
            "NOT_NULL"),
        // TXN-I63（列精度）：amount 列 numeric(19,4) 的整数部分最多 15 位，16 位被 DIGITS 拦
        Arguments.of(
            validHeader,
            "{\"type\":\"EXPENSE\",\"amount\":\"1234567890123456\",\"accountId\":\""
                + UUID.randomUUID()
                + "\",\"categoryId\":\""
                + UUID.randomUUID()
                + "\",\"transactionDate\":\"2026-12-20\"}",
            "amount",
            "DIGITS"));
  }

  @ParameterizedTest(name = "字段 {2} 的约束 {3}")
  @MethodSource("invalidBodies")
  @DisplayName("格式不对的请求是 422 VALIDATION_FAILED，明细里写明字段和约束名（TXN-I17）")
  void invalidBodyIsValidationFailedWithConstraintDetail(
      String header, String body, String field, String code) throws Exception {
    String[] headerParts = header.split(": ", 2);
    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .header(headerParts[0], headerParts[1])
                .content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：不占幂等键
    verify(idempotency, never()).tryReserve(any(), any(), any());
  }

  @Test
  @DisplayName("缺幂等键：422 VALIDATION_FAILED，明细恰好一项 Idempotency-Key/REQUIRED（TXN-I14）")
  void missingIdempotencyKeyIsRequired() throws Exception {
    String body =
        "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\""
            + UUID.randomUUID()
            + "\",\"categoryId\":\""
            + UUID.randomUUID()
            + "\",\"transactionDate\":\"2026-12-20\"}";

    mockMvc
        .perform(post(PATH, ledgerId).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"))
        .andExpect(jsonPath("$.details[0].code").value("REQUIRED"));
    verify(idempotency, never()).tryReserve(any(), any(), any());
  }

  @Test
  @DisplayName("幂等键不是 UUID：422 VALIDATION_FAILED，明细恰好一项 Idempotency-Key/INVALID_FORMAT（TXN-I14a）")
  void nonUuidIdempotencyKeyIsInvalidFormat() throws Exception {
    String body =
        "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\""
            + UUID.randomUUID()
            + "\",\"categoryId\":\""
            + UUID.randomUUID()
            + "\",\"transactionDate\":\"2026-12-20\"}";

    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "not-a-uuid")
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"))
        .andExpect(jsonPath("$.details[0].code").value("INVALID_FORMAT"));
    verify(idempotency, never()).tryReserve(any(), any(), any());
  }

  @Test
  @DisplayName("转账缺转入账户：422 VALIDATION_FAILED，明细恰好一项 toAccountId/REQUIRED（TXN-I23）")
  void transferWithoutToAccountIsRequired() throws Exception {
    String body =
        "{\"type\":\"TRANSFER\",\"amount\":\"60\",\"fromAccountId\":\""
            + UUID.randomUUID()
            + "\",\"transactionDate\":\"2026-12-20\"}";

    when(idempotency.tryReserve(any(), any(), any())).thenReturn(true);
    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("toAccountId"))
        .andExpect(jsonPath("$.details[0].code").value("REQUIRED"));
    verify(accounts, never()).findAllForUpdate(any(), anyCollection());
  }

  @Test
  @DisplayName("小数 5 位但整数部分没超列：过了 @Digits，到应用服务里变成 TXN_ACCOUNT_NOT_USABLE（TXN-I64 的切片）")
  void amountOverCurrencyScaleIsNotADigitsViolation() throws Exception {
    // "10.00001" 的小数位归领域服务按币种核（TXN_AMOUNT_SCALE_EXCEEDED），@Digits 只限整数部分，
    // 不能把它变成 DIGITS。锁到的账户是空的（替身没给）：请求走完校验、占键、条件必填，在锁账户那里停下。
    String body =
        "{\"type\":\"EXPENSE\",\"amount\":\"10.00001\",\"accountId\":\""
            + UUID.randomUUID()
            + "\",\"categoryId\":\""
            + UUID.randomUUID()
            + "\",\"transactionDate\":\"2026-12-20\"}";
    when(fingerprint.of(any(), any(), any())).thenReturn("fp");
    when(idempotency.tryReserve(any(), any(), any())).thenReturn(true);

    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("TXN_ACCOUNT_NOT_USABLE"));
  }

  @Test
  @DisplayName("合法的请求放行到应用服务，原始正文经 RawBodyCachingAdvice 到了指纹（调整一的链路）")
  void validBodyReachesTheServiceWithRawBody() throws Exception {
    String body =
        "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\""
            + UUID.randomUUID()
            + "\",\"categoryId\":\""
            + UUID.randomUUID()
            + "\",\"transactionDate\":\"2026-12-20\"}";
    when(fingerprint.of(any(), any(), any())).thenReturn("fp");
    when(idempotency.tryReserve(any(), any(), any())).thenReturn(true);

    // 锁不到账户（替身里没有）：请求走完“占键、条件必填”，在快照那里停下，422 TXN_ACCOUNT_NOT_USABLE
    MvcResult result =
        mockMvc
            .perform(
                post(PATH, ledgerId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content(body))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("TXN_ACCOUNT_NOT_USABLE"))
            .andReturn();

    assertThat(result.getResponse().getContentAsString()).contains("要选本账本里状态正常的现金账户");
    // 方法、路径和原始的请求正文文本一起参与指纹：正文一字不差（advice 缓存的是客户端发来的字节）
    InOrder order = Mockito.inOrder(fingerprint, idempotency);
    order
        .verify(fingerprint)
        .of(eq("POST"), eq("/api/v1/ledgers/" + ledgerId + "/transactions"), eq(body));
    order.verify(idempotency).tryReserve(any(), any(), eq("fp"));
  }

  @Test
  @DisplayName("关键词超过 200 字是 422 VALIDATION_FAILED、明细恰好一项 keyword/SIZE（SRCH-I29）")
  void keywordOver200CharactersIsSizeViolation() throws Exception {
    mockMvc
        .perform(get(PATH, ledgerId).queryParam("keyword", "字".repeat(201)))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("keyword"))
        .andExpect(jsonPath("$.details[0].code").value("SIZE"));
    // 校验失败在进应用服务之前：没有查过仓储
    verify(transactions, never()).search(any(), any(), anyInt(), anyInt());
  }

  @Test
  @DisplayName("关键词恰好 200 个字：过了上限的边界，请求走到应用服务、查到了仓储（SRCH-I29 的边界）")
  void keywordOfExactly200CharactersReachesTheService() throws Exception {
    when(accounts.findAllByLedgerId(any(), anyBoolean())).thenReturn(List.of());
    when(categories.findAllByLedgerId(any())).thenReturn(List.of());
    when(transactions.search(any(), any(TransactionFilter.class), anyInt(), anyInt()))
        .thenReturn(
            new TransactionSearchPage(
                List.of(), 0, new BigDecimal("0.00"), new BigDecimal("0.00")));

    mockMvc
        .perform(get(PATH, ledgerId).queryParam("keyword", "字".repeat(200)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));

    // 恰好 200 个字放行：应用服务走到了仓储，恰好一次
    verify(transactions).search(any(), any(TransactionFilter.class), anyInt(), anyInt());
  }
}
