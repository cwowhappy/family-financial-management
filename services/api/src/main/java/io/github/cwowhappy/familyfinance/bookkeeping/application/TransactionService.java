package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionResult;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountSnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategorySnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.LedgerDates;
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
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.FeeDifference;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.FxSettlementDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.TransactionPolicyDomainService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ResolvedRate;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.family.application.MemberProfileAccess;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 记账的应用服务（FS-TXN-01、03、06，设计 2.2 节；F-005 设计 1.4.2、1.4.6、2.4 节）：记一笔（收入、支出、转账）、流水列表、详情、编辑和删除。
 *
 * <p>每个接口都先过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）： 读的用 {@code READ}，记账用 {@code
 * RECORD_TRANSACTION}，改和删用 {@code MODIFY_TRANSACTION}。 事务的边界在公开方法上（代码规范 3.8）：记一笔、编辑、删除之前先 {@code
 * findAllForUpdate} 锁涉及的账户的行（设计 1.5 节，决策 04），记账和编辑再锁引用的分类的行（次序固定为先账户、后分类， F-003 决策 04），锁和检查在同一个事务里。
 * 请求体按类型有字段集（设计 2.2 节的接口表）：缺该有的引用字段和带类型用不到的引用字段 都归 {@code VALIDATION_FAILED}（明细码 {@code
 * REQUIRED}、{@code UNEXPECTED}，见 {@code checkConditionalRequired}）； F-005
 * 起按“新建还是编辑”“交易的币种和账户是否相同”分别判五个新字段的 字段集（设计 2.4 节）。
 *
 * <p>记一笔要求幂等键（接口设计第 6 章）：键的行和业务在同一个事务里提交或回滚（设计 1.4 节）， 业务失败时键一起回滚，客户端可以重试；提交了的键带着第一次的结果，
 * 重复请求内容一样时原样返回。金额的币种缺省账户币种，小数位从 currency 模块取了传给领域服务（决策 12）； “今天”按账本的时区算（GR-26，{@code
 * LedgerDates.today}）。余额不落库，这里不碰账户的余额（决策 02）。
 *
 * <p>外币消费（交易的币种 ≠ 账户的币种，F-005 设计 1.4.2 节）：汇率按交易日期取“原币→账户币种”（两币种都不是本位币时查询服务自己走交叉）， 取不到且用户没给手动是
 * {@code TXN_EXCHANGE_RATE_REQUIRED}；实扣金额落库，{@code base_amount = 实扣 × 账户币种→本位币}；
 * 实扣大于折算（先按账户币种的小数位舍入再比，决策 17）且 {@code recordFee} 为真时，同一个事务里代建一笔手续费—— 分类“手续费”经 {@link
 * PresetCategoryLocator} 找（先按 {@code template_id}、再按 (type, name)、都没有就补建）， 手续费分类的行锁和用户选的分类放在同一次
 * {@code findAllForUpdate} 里（照 {@code CategoryService.merge} 的死锁分析，决策 04 的锁次序）。 编辑的汇率语义照设计 1.4.6
 * 节：带 {@code exchangeRate} 按手动、带 {@code restoreAutoRate} 换回交易日期的自动汇率并实扣回默认、什么都不带保持原来源——
 * “保持原来源、沿用原值”只在汇率所属的币种对没变时适用（交易的币种或账户的币种和原来不同就不沿用旧值，按新建的规则重新解析）。
 *
 * <p>跨币种转账与汇兑损益（F-005 设计 1.4.5 节，决策 06）：两个账户的币种不同时，{@code conversionRate}（转出→转入） 和 {@code toAmount}
 * 至少给一个——都给以转入金额为准、汇率反算（6 位 {@code HALF_UP}、来源 {@code MANUAL}）； 都不给用当日自动交叉汇率（来源 {@code
 * AUTO}），取不到且没给是 {@code TXN_EXCHANGE_RATE_REQUIRED}； 同币种的转账带了这些字段是 {@code
 * UNEXPECTED}。两腿的本位币金额各按自己币种到本位币的汇率算、 各按本位币的小数位舍入，差额经 {@link FxSettlementDomainService} 算出来、 由
 * {@link FxGainLossLinker} 在同一个事务里落损益行（保存转账行之前先锁目标分类， 之后建、改、删旧建新或删）；删除转账把损益行一起逻辑删（GR-20）。 {@code
 * source = FX_GAIN_LOSS} 的行随转账增删改，不能单独修改或删除（{@code TXN_FX_NOT_EDITABLE}）。转账的请求不认 {@code
 * exchangeRate}——那条汇率是“转出币种→本位币”，表单上那条在 {@code conversionRate}。
 *
 * <p>家庭账本里的流水带成员档案（F-004 设计 1.5 节，决策 07）：必填与否按账本的类型判—— 家庭账本里没带用本人绑定的档案（本人没有绑定是 {@code
 * REQUIRED}），个人账本里带了是 {@code UNEXPECTED}； 带了的引用经 {@code family} 的 {@link MemberProfileAccess}
 * 核对归属和状态（不能用是 {@code TXN_MEMBER_PROFILE_NOT_USABLE}，编辑带原来的已归档档案放行）。 转账固定记本人绑定的档案，请求里带了成员是 {@code
 * UNEXPECTED}。账本的类型和启用的币种从 {@link LedgerService#getLedger} 来（权限判定已经通过，账本一定在）。
 */
@Service
public class TransactionService {

  /** 幂等键的请求头名（接口设计第 6 章）。 */
  private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

  /**
   * 严格写法的 UUID：36 个字符、连字符在固定位置、五段都是十六进制（大小写都算）。 {@code UUID.fromString} 在这个 JDK 上接受段长不足的写法，不用它判断。
   */
  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

  private final AccountRepository accounts;

  private final TransactionRepository transactions;

  private final CategoryRepository categories;

  private final IdempotencyGateway idempotency;

  private final RequestFingerprint fingerprints;

  private final TransactionPolicyDomainService policy;

  private final CategoryPolicyDomainService categoryPolicy;

  private final CurrencyQueryService currencies;

  /** 按日期取汇率和交叉汇率的查询（F-005：currency 是汇率的唯一供应商，总体架构 3.4 节）。 */
  private final ExchangeRateQueryService rates;

  /** 系统代建的行按预置行找分类（F-005 决策 18）：手续费那笔在用户勾选时经它找。 */
  private final PresetCategoryLocator presetCategories;

  /** 汇兑损益行的联动（F-005 决策 06；设计 1.4.5 节）：跨币种转账的增删改经它落损益行，三个入口只调用它（补充说明第 10 条）。 */
  private final FxGainLossLinker fxLinker;

  private final LedgerAccessService ledgerAccess;

  private final LedgerService ledgers;

  /** 家庭模块的成员档案查询（F-004 设计 1.5 节）：核对引用、取本人绑定的档案、取姓名。 */
  private final MemberProfileAccess memberProfiles;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public TransactionService(
      AccountRepository accounts,
      TransactionRepository transactions,
      CategoryRepository categories,
      IdempotencyGateway idempotency,
      RequestFingerprint fingerprints,
      TransactionPolicyDomainService policy,
      CategoryPolicyDomainService categoryPolicy,
      CurrencyQueryService currencies,
      ExchangeRateQueryService rates,
      PresetCategoryLocator presetCategories,
      FxGainLossLinker fxLinker,
      LedgerAccessService ledgerAccess,
      LedgerService ledgers,
      MemberProfileAccess memberProfiles,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.accounts = accounts;
    this.transactions = transactions;
    this.categories = categories;
    this.idempotency = idempotency;
    this.fingerprints = fingerprints;
    this.policy = policy;
    this.categoryPolicy = categoryPolicy;
    this.currencies = currencies;
    this.rates = rates;
    this.presetCategories = presetCategories;
    this.fxLinker = fxLinker;
    this.ledgerAccess = ledgerAccess;
    this.ledgers = ledgers;
    this.memberProfiles = memberProfiles;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 记一笔（FS-TXN-01、FS-TXN-03，TXN-I15 到 I37；F-005 的 FX-I01 到 I16）：顺序是判权限 → 核幂等键 → 占键 → 条件必填 → 锁账户 →
   * 币种和字段集 → 取汇率和实扣 → 锁分类（手续费分类和用户的分类同一次锁）→ 组装交易 → 领域服务的检查 → 保存 → 代建手续费 → 存第一次的结果。所有步骤在同一个事务里，
   * 业务失败时键的行一起回滚（TXN-I28）。
   *
   * <p>幂等（设计 1.4 节）：键已占用时比指纹（方法、路径、正文），相同返回存下的结果（不再做任何业务）， 不同抛 {@code
   * IDEMPOTENCY_KEY_REUSED}。指纹的三个输入由 Controller 传来——方法、带账本标识的路径、原始的请求正文（{@code RequestBodyAdvice}
   * 缓存下来的），应用层不感知 HTTP。存进幂等键的正文带着 {@code feeTransactionId}：同一个键重放时两行的标识都不变（FX-I15）。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 归属的账本，从路径里取
   * @param request 请求
   * @param idempotencyKey 幂等键，请求头 {@code Idempotency-Key}，必填的 UUID
   * @param method 请求的方法（指纹的输入之一，这个接口恒为 POST）
   * @param path 请求的路径，带账本的标识（指纹盖住它：同一个键不能跨接口、跨账本拿到第一次的结果）
   * @param rawBody 原始的请求正文文本（指纹的输入之一）
   * @return 新建的结果，或存下的第一次的结果
   */
  @Transactional
  public RecordTransactionResult record(
      UUID userId,
      UUID ledgerId,
      RecordTransactionRequest request,
      String idempotencyKey,
      String method,
      String path,
      String rawBody) {
    ledgerAccess.requireRecordTransaction(userId, ledgerId);
    checkIdempotencyKey(idempotencyKey);
    if (rawBody == null) {
      // 正常路径下 RawBodyCachingAdvice 一定把原始正文留在请求属性里；缺了就是装配或链路的程序错误。
      // 绝不能静默降级：指纹会被当空正文算成只和方法、路径有关，同一个键的不同请求会拿到第一次的结果（幂等合同里最要紧的一条）
      throw new IllegalStateException("原始的请求正文没有留下来，是程序错误：请求 " + method + " " + path);
    }
    String fingerprint = fingerprints.of(method, path, rawBody);
    if (!idempotency.tryReserve(userId, idempotencyKey, fingerprint)) {
      return storedResultOrThrow(userId, idempotencyKey, fingerprint);
    }
    // 条件必填在锁账户之前判（缺了标识就没法锁，TXN-I19 的最后一行、TXN-I23）；业务失败时键随事务回滚，改正后能重试
    checkConditionalRequired(request);
    // 成员档案的规则也在锁账户之前判（F-004 设计 1.5 节）：按账本的类型取值并核对引用，业务失败时键随事务回滚
    UUID memberProfileId = resolveMemberProfileIdForRecord(userId, ledgerId, request);
    Instant now = Instant.now(clock);
    boolean transfer = request.type() == TransactionType.TRANSFER;
    // 锁涉及的账户：收入支出一个，转账两个（仓储按标识从小到大锁，两个事务按同一个顺序拿锁）
    List<Account> locked =
        accounts.findAllForUpdate(
            ledgerId,
            referencedAccountIds(
                request.accountId(), request.fromAccountId(), request.toAccountId()));
    UUID accountId = transfer ? request.fromAccountId() : request.accountId();
    Account account = lockedById(locked, accountId);
    AccountSnapshot accountSnapshot = snapshotOf(account);
    AccountSnapshot toAccountSnapshot = null;
    if (transfer) {
      toAccountSnapshot = snapshotOf(lockedById(locked, request.toAccountId()));
    }
    LedgerResponse ledger = ledgers.getLedger(ledgerId);
    // 折算的小数位按账本本位币（决策 09）
    int baseCurrencyDecimals = currencies.decimalsOf(ledger.baseCurrency());
    // 币种和字段集在锁账户之后、锁分类之前判（F-005 设计 2.4 节）：cur 缺省账户币种
    String accountCurrency = account.getCurrencyCode();
    String currency = request.currency() != null ? request.currency() : accountCurrency;
    Money amount = new Money(request.amount(), currency);
    ResolvedExchange resolved = null;
    ResolvedTransfer resolvedTransfer = null;
    if (transfer) {
      // 转账不认交易的币种和汇率三件套；两个账户币种相同时也不认跨币种的 toAmount、conversionRate
      // （补充说明第 3 条：同币种的这两条在 currency 之后、其余四条之前，先命中的先报）
      String toCurrency = toAccountSnapshot.currency();
      boolean sameCurrency = accountCurrency.equals(toCurrency);
      rejectUnexpectedFxFields(request, true, sameCurrency, false);
      resolvedTransfer =
          sameCurrency
              ? sameCurrencyTransfer(
                  amount,
                  accountCurrency,
                  toCurrency,
                  ledger.baseCurrency(),
                  request.transactionDate())
              : resolveTransferForRecord(
                  request,
                  amount,
                  accountCurrency,
                  toCurrency,
                  ledger.baseCurrency(),
                  request.transactionDate());
    } else {
      checkCurrencyAllowed(currency, accountCurrency, ledger.enabledCurrencies());
      // 同币种的行不认汇率三件套（补充说明第五节的表：新建和编辑同口径，先命中的先报）
      rejectUnexpectedFxFields(request, false, currency.equals(accountCurrency), false);
      resolved =
          resolveExchangeForRecord(
              request,
              currency,
              accountCurrency,
              ledger.baseCurrency(),
              currencies.decimalsOf(accountCurrency));
    }
    // 手续费的差额先算再比（决策 17）：差额 ≤ 0 时带了 recordFee 在锁分类之前拦，不在锁里浪费
    BigDecimal feeDifference = null;
    boolean feeRequested = Boolean.TRUE.equals(request.recordFee());
    if (feeRequested) {
      feeDifference =
          FeeDifference.of(
              amount,
              resolved.exchangeRate(),
              resolved.settledAmount(),
              currencies.decimalsOf(accountCurrency));
      if (feeDifference.signum() <= 0) {
        throw feeDifferenceNotPositive();
      }
    }
    CategorySnapshot categorySnapshot = null;
    Category feeCategory = null;
    if (!transfer) {
      // 锁引用的分类的行（设计 1.5 节；F-003 决策 04）：次序固定为先账户、后分类，都放在改任何一行之前；
      // 合并进行时这里会等到合并结束，再读到已隐藏的分类，按原来的规则拒绝。
      // 手续费的分类先只查不建，和用户的分类放进同一次 findAllForUpdate（补充说明第 11 条：
      // 分两次锁的话，和“手续费分类的标识比较小、用户分类比较大”的一次合并会互相等）；
      // 查不到（被合并或删除了）时在锁之后按预置行补建，新行不用锁
      LinkedHashSet<UUID> categoryIds = new LinkedHashSet<>();
      categoryIds.add(request.categoryId());
      if (feeRequested) {
        feeCategory =
            presetCategories
                .find(ledgerId, PresetCategoryLocator.FEE_TEMPLATE_ID, CategoryType.EXPENSE, "手续费")
                .orElse(null);
        if (feeCategory != null) {
          categoryIds.add(feeCategory.getId());
        }
      }
      List<Category> lockedCategories = categories.findAllForUpdate(ledgerId, categoryIds);
      categorySnapshot = snapshotOf(categoryIn(lockedCategories, request.categoryId()));
      feeCategory =
          feeCategory == null ? null : categoryInOrNull(lockedCategories, feeCategory.getId());
    }
    int currencyDecimals = currencies.decimalsOf(currency);
    int accountDecimals = currencies.decimalsOf(accountCurrency);
    int toAccountDecimals =
        toAccountSnapshot != null
            ? currencies.decimalsOf(toAccountSnapshot.currency())
            : accountDecimals;
    Transaction transaction =
        transfer
            ? Transaction.transfer(
                idGenerator.next(),
                ledgerId,
                amount,
                // 转出腿的 exchange_rate 是“转出币种→本位币”（本行金额的币种→本位币）；表单上那条转出→转入在 conversionRate
                resolvedTransfer.exchangeRate(),
                resolvedTransfer.conversionRate(),
                resolvedTransfer.source(),
                resolvedTransfer.toCurrency(),
                resolvedTransfer.toAmount(),
                resolvedTransfer.toExchangeRate(),
                baseCurrencyDecimals,
                request.transactionDate(),
                request.fromAccountId(),
                request.toAccountId(),
                memberProfileId,
                request.note(),
                userId,
                now)
            : Transaction.record(
                idGenerator.next(),
                ledgerId,
                request.type(),
                amount,
                resolved.exchangeRate(),
                resolved.source(),
                resolved.settledAmount(),
                resolved.settledToBaseRate(),
                baseCurrencyDecimals,
                request.transactionDate(),
                request.accountId(),
                request.categoryId(),
                categorySnapshot.isPrincipalFlow(),
                memberProfileId,
                request.note(),
                userId,
                now);
    Optional<Category> fxTargetCategory = Optional.empty();
    Money fromLegBase = null;
    Money toLegBase = null;
    if (transfer) {
      // 跨币种转账的损益行：保存转账行之前先把差额和目标方向算好、目标分类锁住（补充说明第四节；
      // 转账没有用户选的分类，这一次 findAllForUpdate 只有它一个标识，次序照旧先账户、后分类）。
      // 两腿的本位币金额从聚合上读——transfer 工厂算的和落库的同一算法（各按本位币的小数位舍入）
      fromLegBase = new Money(transaction.getBaseAmount(), ledger.baseCurrency());
      toLegBase = new Money(transaction.getToBaseAmount().orElseThrow(), ledger.baseCurrency());
      fxTargetCategory = fxLinker.lockTargetCategory(ledgerId, toLegBase, fromLegBase);
    }
    policy.checkForRecord(
        transaction,
        accountSnapshot,
        toAccountSnapshot,
        categorySnapshot,
        currencyDecimals,
        accountDecimals,
        toAccountDecimals,
        LedgerDates.today(clock));
    transactions.save(transaction);
    if (transfer) {
      // 保存转账行之后同一个事务里落损益行（F-005 设计 1.4.5 节；补充说明第四节的表）：
      // 没有而差额不是 0 就建、有且同向就改、方向变了删旧建新、差额变 0 就逻辑删
      fxLinker.apply(
          ledgerId,
          transaction.getId(),
          toLegBase,
          fromLegBase,
          fxTargetCategory,
          request.toAccountId(),
          memberProfileId,
          request.transactionDate(),
          baseCurrencyDecimals,
          userId,
          now);
    }
    UUID feeTransactionId = null;
    if (feeRequested) {
      // 手续费：保存原交易之后同一个事务里再建一笔（F-005 设计 1.4.2 节；决策 17）
      Category fee =
          feeCategory != null
              ? feeCategory
              : presetCategories.createFromTemplate(
                  ledgerId, PresetCategoryLocator.FEE_TEMPLATE_ID, now);
      Transaction feeTransaction =
          Transaction.record(
              idGenerator.next(),
              ledgerId,
              TransactionType.EXPENSE,
              new Money(feeDifference, accountCurrency),
              // 手续费行的汇率是“账户币种→本位币”（本行金额的币种→本位币），原交易的那个；账户币种就是本位币时是 1
              resolved.settledToBaseRate(),
              ExchangeRateSource.AUTO,
              null,
              null,
              baseCurrencyDecimals,
              request.transactionDate(),
              request.accountId(),
              fee.getId(),
              fee.isPrincipalFlow(),
              memberProfileId,
              null,
              userId,
              now);
      // 这一行不过 policy.checkForRecord：分类可能是隐藏的——系统代建的行不受“分类要状态正常”那条限制
      // （F-005 设计 1.4.2 节，TransactionPolicy 对用户选的分类照旧拦）；日期不晚于今天、金额的小数位由编排保证
      // （差额按账户币种的小数位舍出），该核的都核过了
      transactions.save(feeTransaction);
      feeTransactionId = feeTransaction.getId();
    }
    TransactionResponse response =
        TransactionResponse.of(
                transaction,
                accountsByName(ledgerId),
                categoriesByName(ledgerId),
                memberProfileNamesOf(transaction),
                currencies::decimalsOf,
                baseCurrencyDecimals)
            .withFeeTransactionId(feeTransactionId);
    idempotency.storeResponse(userId, idempotencyKey, 201, response);
    return RecordTransactionResult.created(response);
  }

  /**
   * 编辑流水（FS-TXN-06 处理逻辑第 1、2 步，TXN-I43 到 I47；F-005 设计 1.4.6 节）：类型不能改（TXN-R03，条件必填之前判——
   * 改成转账的请求本来就缺转入账户，错误得是类型不能改）； 改前和改后涉及的账户合起来一次锁住，非转账再锁这一笔的分类的行（改没改都锁，F-003 决策 04）；
   * 只有改动了的引用才查“能不能用”（设计 1.3 节）， 所以账户归档后只改金额和备注能通过（TXN-I46a）。
   *
   * <p>编辑不代建手续费（需求 25：手续费是独立的一笔，可以单独修改和删除）——新建和编辑共用一个请求对象， 字段集按“新建还是编辑”分别判（设计 2.4 节）。汇率的语义： 请求带
   * {@code exchangeRate} 按手动（来源 {@code MANUAL}）；带 {@code restoreAutoRate = true} 换回交易日期的自动汇率并实扣回默认；
   * 什么都不带时币种对没变才保持原来源——自动的按新日期重取并实扣回默认，手动的只重算折算、实扣沿用原值； 币种对变了（交易的币种或账户的币种和原来不同）不沿用旧值，按新建的规则重新解析。
   * 原来的汇率、来源和实扣从受管的聚合上直接读（{@code change} 改的是同一个实例），{@code copyOfBefore} 的副本只用来比引用。
   *
   * <p>跨币种转账的编辑（F-005 设计 1.4.5、1.4.6 节）：带 {@code conversionRate}、{@code toAmount}
   * 中的任何一个按手动（都给以转入金额为准）， 两个都没带时币种对没变才保持原来源——自动的按新日期重取交叉汇率、转入金额回默认值；手动的沿用库里的两条值、只重算两腿的本位币金额；
   * 币种对变了（转出或转入账户换成不同币种的账户）不沿用旧值，按新建的规则重新解析（重取交叉汇率、转入金额回默认、来源自动）。 整行重算之后损益行跟着联动（同一个事务里，见 {@link
   * #record}）。 {@code restoreAutoRate} 对转账是 {@code UNEXPECTED}（恢复自动汇率是编辑外币消费的；补充说明第 9 条）； {@code
   * source = FX_GAIN_LOSS} 的行在这里被 {@code TXN_FX_NOT_EDITABLE} 拦下（类型不能改的检查之后、加锁之前）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param transactionId 交易的标识，从路径里取
   * @param request 请求（同新建；类型必须和原来一样）
   * @return 改后的交易
   */
  @Transactional
  public TransactionResponse update(
      UUID userId, UUID ledgerId, UUID transactionId, RecordTransactionRequest request) {
    ledgerAccess.requireModifyTransaction(userId, ledgerId);
    Transaction transaction =
        transactions
            .findByLedgerIdAndId(ledgerId, transactionId)
            .orElseThrow(() -> notFound(transactionId));
    if (transaction.isDeleted()) {
      throw notFound(transactionId);
    }
    if (request.type() != transaction.getType()) {
      throw new TransactionException(TransactionErrorCode.TXN_TYPE_IMMUTABLE, "交易的类型不能修改");
    }
    // 汇兑损益随转账增删改，不能单独修改（需求 34；TRF-I08）：查到交易、确认没删除之后，做任何别的检查和加锁之前拦
    if (transaction.getSource() == TransactionSource.FX_GAIN_LOSS) {
      throw new TransactionException(
          TransactionErrorCode.TXN_FX_NOT_EDITABLE, "汇兑损益随转账增删改，不能单独修改或删除");
    }
    checkConditionalRequired(request);
    // 成员档案的规则在锁账户之前判（F-004 设计 1.5 节）：家庭账本里必须带（整体替换），带的是不是“原来的那一份已归档档案”按库里这一笔判
    UUID memberProfileId = resolveMemberProfileIdForUpdate(userId, ledgerId, request, transaction);
    Instant now = Instant.now(clock);
    boolean transfer = request.type() == TransactionType.TRANSFER;
    UUID accountId = transfer ? request.fromAccountId() : request.accountId();
    UUID toAccountId = transfer ? request.toAccountId() : null;
    // 折算的小数位按账本本位币（决策 09）：before 副本和 change 都要用
    LedgerResponse ledger = ledgers.getLedger(ledgerId);
    int baseCurrencyDecimals = currencies.decimalsOf(ledger.baseCurrency());
    // change 改的是同一个实例，改动前的引用要先记下来：before 是改动前那笔的只读副本（工厂方法重建，引用和金额都是原值）
    LinkedHashSet<UUID> referenced = new LinkedHashSet<>();
    referenced.add(transaction.getAccountId());
    transaction.getToAccountId().ifPresent(referenced::add);
    referenced.add(accountId);
    if (toAccountId != null) {
      referenced.add(toAccountId);
    }
    List<Account> locked = accounts.findAllForUpdate(ledgerId, referenced);
    Account account = lockedById(locked, accountId);
    AccountSnapshot accountSnapshot = snapshotOf(account);
    AccountSnapshot toAccountSnapshot =
        toAccountId != null ? snapshotOf(lockedById(locked, toAccountId)) : null;
    // 币种和字段集在锁账户之后、锁分类之前判（F-005 设计 2.4 节）：编辑不带 currency 时沿用这一笔原来的币种，
    // 不是账户的币种——账本停用了这个币种之后，表单不再渲染币种的下拉、也不带 currency，缺省取账户币种会把
    // 外币的行静默改成账户币种（需求第 11 条：停用一个币种不影响已有的交易）。转账除外：它的请求永远不带
    // currency（带了是 UNEXPECTED），币种就是转出账户的币种——编辑换了转出账户时跟着新账户走（BR-06），
    // 不能沿用原来的币种
    String accountCurrency = account.getCurrencyCode();
    String originalCurrency = transaction.getAmount().currency();
    String currency =
        transfer
            ? accountCurrency
            : request.currency() != null ? request.currency() : originalCurrency;
    ResolvedTransfer resolvedTransfer = null;
    if (transfer) {
      // 转账不认交易的币种和汇率三件套；两个账户币种相同时也不认跨币种的 toAmount、conversionRate
      // （编辑换了账户、两边变成同币种时走同币种分支，带了这些字段同样拦）
      String toCurrency = toAccountSnapshot.currency();
      boolean sameCurrency = accountCurrency.equals(toCurrency);
      rejectUnexpectedFxFields(request, true, sameCurrency, true);
      resolvedTransfer =
          sameCurrency
              ? sameCurrencyTransfer(
                  new Money(request.amount(), currency),
                  accountCurrency,
                  toCurrency,
                  ledger.baseCurrency(),
                  request.transactionDate())
              : resolveTransferForUpdate(
                  request,
                  transaction,
                  new Money(request.amount(), currency),
                  accountCurrency,
                  toCurrency,
                  ledger.baseCurrency(),
                  request.transactionDate(),
                  transferPairChanged(transaction, locked, accountCurrency, toCurrency));
    } else {
      // 没改币种时原来的币种放行，即使账本已经停用了它（需求第 11 条，停用一个币种不影响已有的交易）
      checkCurrencyAllowed(currency, accountCurrency, ledger.enabledCurrencies(), originalCurrency);
      // 收入支出编辑不代建手续费（需求 25）；同币种的行也不认汇率三件套（照新建的字段集）
      rejectUnexpectedFxFields(request, false, currency.equals(accountCurrency), true);
    }
    // 原来的汇率、来源和实扣在 change 之前从受管的聚合上读（change 改的是同一个实例）；
    // 币种对变没变（交易的币种或账户的币种和原来不同，设计 1.4.6 节）由原来账户的币种算出来，copyOfBefore 也用它。
    // 这个值只给收入支出的 resolveExchangeForUpdate 用；转账的币种对看两个账户（transferPairChanged），另行判
    String originalAccountCurrency =
        lockedById(locked, transaction.getAccountId()).getCurrencyCode();
    boolean pairChanged =
        !currency.equals(transaction.getAmount().currency())
            || !originalAccountCurrency.equals(accountCurrency);
    ResolvedExchange resolved =
        transfer
            ? null
            : resolveExchangeForUpdate(
                request,
                transaction,
                new Money(request.amount(), currency),
                currency,
                accountCurrency,
                ledger.baseCurrency(),
                currencies.decimalsOf(accountCurrency),
                pairChanged);
    CategorySnapshot categorySnapshot = null;
    if (!transfer) {
      // 锁这一笔的分类的行（设计 1.5 节；F-003 决策 04）：改没改都锁——不锁的话，和“改分类的本金往来标记后
      // 批量重算”交错时，change 会带着旧的标记保存，把批量更新刚算好的 principal_amount 又写回旧值；
      // 次序固定为先账户、后分类。能不能用的检查仍只针对改动的引用（checkForChange 的规则不变）
      categorySnapshot = snapshotOf(lockedCategory(ledgerId, request.categoryId()));
    }
    Transaction before = copyOfBefore(transaction, baseCurrencyDecimals, originalAccountCurrency);
    int currencyDecimals = currencies.decimalsOf(currency);
    int accountDecimals = currencies.decimalsOf(accountCurrency);
    int toAccountDecimals =
        toAccountSnapshot != null
            ? currencies.decimalsOf(toAccountSnapshot.currency())
            : accountDecimals;
    transaction.change(
        request.type(),
        new Money(request.amount(), currency),
        transfer ? resolvedTransfer.exchangeRate() : resolved.exchangeRate(),
        transfer ? resolvedTransfer.source() : resolved.source(),
        transfer ? null : resolved.settledAmount(),
        transfer ? null : resolved.settledToBaseRate(),
        baseCurrencyDecimals,
        request.transactionDate(),
        accountId,
        toAccountId,
        transfer ? resolvedTransfer.toCurrency() : null,
        transfer ? resolvedTransfer.toAmount() : null,
        transfer ? resolvedTransfer.toExchangeRate() : null,
        transfer ? resolvedTransfer.conversionRate() : null,
        request.categoryId(),
        categorySnapshot != null && categorySnapshot.isPrincipalFlow(),
        memberProfileId,
        request.note(),
        now);
    Optional<Category> fxTargetCategory = Optional.empty();
    Money fromLegBase = null;
    Money toLegBase = null;
    if (transfer) {
      // 跨币种转账的损益行：整行重算之后差额跟着变，保存之前先把目标方向算好、目标分类锁住
      // （补充说明第四节；次序照旧先账户、后分类；两腿的本位币金额从改完的聚合上读，和落库的同一算法）
      fromLegBase = new Money(transaction.getBaseAmount(), ledger.baseCurrency());
      toLegBase = new Money(transaction.getToBaseAmount().orElseThrow(), ledger.baseCurrency());
      fxTargetCategory = fxLinker.lockTargetCategory(ledgerId, toLegBase, fromLegBase);
    }
    policy.checkForChange(
        transaction,
        before,
        accountSnapshot,
        toAccountSnapshot,
        categorySnapshot,
        currencyDecimals,
        accountDecimals,
        toAccountDecimals,
        LedgerDates.today(clock));
    transactions.save(transaction);
    if (transfer) {
      // 保存改后的转账行之后同一个事务里落损益行（F-005 设计 1.4.5 节；编辑跨币种转账整行重算、损益联动）
      fxLinker.apply(
          ledgerId,
          transaction.getId(),
          toLegBase,
          fromLegBase,
          fxTargetCategory,
          toAccountId,
          memberProfileId,
          request.transactionDate(),
          baseCurrencyDecimals,
          userId,
          now);
    }
    return TransactionResponse.of(
        transaction,
        accountsByName(ledgerId),
        categoriesByName(ledgerId),
        memberProfileNamesOf(transaction),
        currencies::decimalsOf,
        baseCurrencyDecimals);
  }

  /**
   * 流水的详情（TXN-I41、I42）：不在这一账本里的、不存在的和已删除的都是 404（设计 2.2 节），响应里没有数据。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param transactionId 交易的标识，从路径里取
   * @return 交易
   */
  @Transactional(readOnly = true)
  public TransactionResponse get(UUID userId, UUID ledgerId, UUID transactionId) {
    ledgerAccess.requireRead(userId, ledgerId);
    Transaction transaction = findActiveOrThrow(ledgerId, transactionId);
    return TransactionResponse.of(
        transaction,
        accountsByName(ledgerId),
        categoriesByName(ledgerId),
        memberProfileNamesOf(transaction),
        currencies::decimalsOf,
        currencies.decimalsOf(ledgers.getLedger(ledgerId).baseCurrency()));
  }

  /**
   * 流水的列表（FS-TXN-05，TXN-I05 到 I09、SRCH-I04 到 I28）：排序在仓储里定死，接口的页码从 1 起、仓储从 0 起； 已删除的不在内；两个合计是全部符合
   * 条件的结果（不是当前页）的本位币金额（决策 02），转账不计。
   *
   * <p>分类含下级的展开在这里做（决策 03）：账本的分类本来就要一次读出来给响应填名称， {@code withDescendants} 就在这份列表上展开，展开后的集合替换进
   * 条件再查仓储—— 选了别的账本的分类标识时展开后只有它自己，查不出东西，不报错。日期和金额的区间前后颠倒也是在这里拦（设计 2.3 节）。 金额按币种位输出的小数位先一次读出字典拼成映射
   * （{@code decimalsOf} 每调一次查一次库，每页几十条不能每条调两三次）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param filter 查找的条件（Controller 已按 {@code TransactionFilter.of} 规范化）
   * @param page 第几页，从 1 起（约束在 Controller 上）
   * @param pageSize 每页几条（约束在 Controller 上）
   * @return 一页交易、总数和两个合计
   */
  @Transactional(readOnly = true)
  public TransactionListResponse list(
      UUID userId, UUID ledgerId, TransactionFilter filter, int page, int pageSize) {
    ledgerAccess.requireRead(userId, ledgerId);
    checkRange(filter);
    List<Category> ledgerCategories = categories.findAllByLedgerId(ledgerId);
    TransactionFilter expanded =
        new TransactionFilter(
            filter.accountIds(),
            categoryPolicy.withDescendants(filter.categoryIds(), ledgerCategories),
            filter.types(),
            filter.keyword(),
            filter.dateFrom(),
            filter.dateTo(),
            filter.amountMin(),
            filter.amountMax(),
            filter.principal(),
            filter.memberProfileIds());
    TransactionSearchPage result = transactions.search(ledgerId, expanded, page - 1, pageSize);
    Map<UUID, Account> accountsById = accountsByName(ledgerId);
    Map<UUID, Category> categoriesById =
        ledgerCategories.stream()
            .collect(
                Collectors.toMap(
                    Category::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    // 这一页引用的成员档案的姓名一次取齐（个人账本的流水没有成员，空集合不发查询）
    Map<UUID, String> memberProfileNames =
        memberProfiles.namesOf(
            result.items().stream()
                .flatMap(transaction -> transaction.getMemberProfileId().stream())
                .collect(Collectors.toCollection(LinkedHashSet::new)));
    // 小数位一次读出字典拼成映射（decimalsOf 每调一次查一次库；字典外的币种取不到，金额的输出只能按这些币种）
    Map<String, Integer> decimalsByCode =
        currencies.listAll().stream()
            .collect(Collectors.toMap(CurrencyResponse::code, CurrencyResponse::decimals));
    int baseCurrencyDecimals = currencies.decimalsOf(ledgers.getLedger(ledgerId).baseCurrency());
    List<TransactionResponse> items =
        result.items().stream()
            .map(transaction ->
                TransactionResponse.of(
                    transaction,
                    accountsById,
                    categoriesById,
                    memberProfileNames,
                    decimalsByCode::get,
                    baseCurrencyDecimals))
            .toList();
    return new TransactionListResponse(
        items, page, pageSize, result.total(), result.incomeTotal(), result.expenseTotal());
  }

  /**
   * 删除流水（FS-TXN-06 处理逻辑第 4 步；GR-18）：逻辑删除。先锁涉及的账户（转账两个）， 已删除的和不存在的是 404（第二次删除是 404，TXN-I50）。
   * 手续费是独立的一笔（不写 related_transaction_id），删除原交易不带动它（决策 17），所以这里不用管。
   *
   * <p>转账的删除把名下还没删除的汇兑损益行一起逻辑删（F-005 设计 1.4.5 节；GR-20，TRF-I10）， 同一个事务里经 {@link
   * FxGainLossLinker#deleteLinked}； 损益行本身不能单独删除（需求 34，TRF-I08）：查到交易之后、加锁之前就拦。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param transactionId 交易的标识，从路径里取
   */
  @Transactional
  public void delete(UUID userId, UUID ledgerId, UUID transactionId) {
    ledgerAccess.requireModifyTransaction(userId, ledgerId);
    Transaction transaction = findActiveOrThrow(ledgerId, transactionId);
    // 汇兑损益随转账增删改，不能单独删除（需求 34；TRF-I08）：做任何别的检查和加锁之前拦
    if (transaction.getSource() == TransactionSource.FX_GAIN_LOSS) {
      throw new TransactionException(
          TransactionErrorCode.TXN_FX_NOT_EDITABLE, "汇兑损益随转账增删改，不能单独修改或删除");
    }
    LinkedHashSet<UUID> referenced = new LinkedHashSet<>();
    referenced.add(transaction.getAccountId());
    transaction.getToAccountId().ifPresent(referenced::add);
    accounts.findAllForUpdate(ledgerId, referenced);
    Instant now = Instant.now(clock);
    transaction.delete(now, userId);
    transactions.save(transaction);
    if (transaction.getType() == TransactionType.TRANSFER) {
      // GR-20：删除转账同一事务里逻辑删损益行（差额为 0 的转账没有损益行，什么都不做）
      fxLinker.deleteLinked(ledgerId, transaction.getId(), userId, now);
    }
  }

  // ---------------------------------------------------------------- 幂等和校验

  /**
   * 幂等键必填且是严格写法的 UUID（接口设计第 6 章；TXN-I14、I14a）：缺了 REQUIRED，不是 UUID 是 INVALID_FORMAT。
   *
   * <p>用正则按“36 个字符、连字符在固定位置、五段都是十六进制”判断，不用 {@code UUID.fromString}——这个 JDK （Corretto 21.0.13.1.2）的
   * {@code UUID.fromString} 只要求恰好 4 个连字符、每段是十六进制、总长不超过 36， {@code "1-1-1-1-1"} 和 35
   * 个字符的写法都被接受（2026-12-27 实测，样本见任务报告）。键仍然是不透明的字符串，不把它规范化——大小写不同的两个写法就是两个键， 客户端重试时带的是同一个字符串。
   */
  private static void checkIdempotencyKey(String idempotencyKey) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "幂等键必须提供",
          List.of(new ErrorDetail(IDEMPOTENCY_KEY_HEADER, "REQUIRED", "幂等键必须提供")));
    }
    if (!UUID_PATTERN.matcher(idempotencyKey).matches()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "幂等键必须是 UUID",
          List.of(new ErrorDetail(IDEMPOTENCY_KEY_HEADER, "INVALID_FORMAT", "幂等键必须是 UUID")));
    }
  }

  /**
   * 条件必填和“集外字段”（设计 2.2 节的接口表给每种类型定了字段集；TXN-I19 的最后一行、TXN-I23、TXN-I61、I62）：
   * 先核缺字段（REQUIRED）：转账要两个账户，收入支出要账户和分类；再核多字段（UNEXPECTED）： 类型用不到的引用字段带了也是错，每条一个明细、先命中的先抛——转账不带
   * {@code accountId} 和分类，收入支出不带转出、转入账户。
   *
   * <p>新建和编辑共用；在预留幂等键之后、锁账户之前判（缺、多的标识都没法锁，业务失败时键随事务回滚）。 F-005
   * 的五个新字段的字段集在锁账户之后、锁分类之前按“新建还是编辑”“币种和账户是否相同”判。 聚合里 {@code Transaction.change} 自己的 {@code
   * checkUnexpected} 是同一规则的兜底，从应用服务走不到了，规则仍留在那里。
   */
  private static void checkConditionalRequired(RecordTransactionRequest request) {
    if (request.type() == TransactionType.TRANSFER) {
      require(request.fromAccountId(), "fromAccountId", "转出账户必须提供");
      require(request.toAccountId(), "toAccountId", "转入账户必须提供");
      rejectUnexpected(request.accountId(), "accountId", "转账不带 accountId，转出账户写 fromAccountId");
      rejectUnexpected(request.categoryId(), "categoryId", "转账没有分类");
      // 转账的成员由服务端定（家庭账本里是本人绑定的档案），请求带了也是错（TXM-I06；F-004 设计 2.4 节）
      rejectUnexpected(request.memberProfileId(), "memberProfileId", "转账不记成员档案");
    } else {
      require(request.accountId(), "accountId", "资金账户必须提供");
      require(request.categoryId(), "categoryId", "分类必须提供");
      rejectUnexpected(request.fromAccountId(), "fromAccountId", "只有转账有转出账户");
      rejectUnexpected(request.toAccountId(), "toAccountId", "只有转账有转入账户");
      // 收入支出不认跨币种转账的两个字段（FX-I14；F-005 设计 2.4 节的字段集）：
      // 和 fromAccountId、toAccountId 同一类——按类型判、不依赖账户的币种，在锁账户之前拦
      rejectUnexpected(request.toAmount(), "toAmount", "只有转账有转入金额");
      rejectUnexpected(request.conversionRate(), "conversionRate", "只有转账有转出→转入的汇率");
    }
  }

  private static void require(Object value, String field, String message) {
    if (value == null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail(field, "REQUIRED", message)));
    }
  }

  /**
   * 日期和金额的区间前后颠倒（SRCH-I18、I20；设计 2.3 节）归 {@code VALIDATION_FAILED} 的 {@code RANGE}： 前后颠倒时后半头的参数是错的
   * （{@code dateTo}、{@code amountMax}）；金额的比较用 {@code compareTo}（代码规范 2.2）。 只传一头的区间没有前后可言，不校验。
   */
  private static void checkRange(TransactionFilter filter) {
    if (filter.dateFrom() != null
        && filter.dateTo() != null
        && filter.dateFrom().isAfter(filter.dateTo())) {
      String message = "dateFrom 不能晚于 dateTo";
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail("dateTo", "RANGE", message)));
    }
    if (filter.amountMin() != null
        && filter.amountMax() != null
        && filter.amountMin().compareTo(filter.amountMax()) > 0) {
      String message = "amountMin 不能大于 amountMax";
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail("amountMax", "RANGE", message)));
    }
  }

  /** 不该传的字段传了也按 VALIDATION_FAILED 拦下（UNEXPECTED，照 Transaction.change 的写法）。 */
  private static void rejectUnexpected(Object value, String field, String message) {
    if (value != null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    }
  }

  /**
   * 布尔开关的集外字段：显式传 {@code false} 算没带、不算带了（补充说明第五节： “Boolean.TRUE.equals(x) 算‘带了’，false 算没带”）——
   * 前端把整个表单对象序列化时会把无操作的 {@code false} 一并带上，这类请求应当放行； 实现自己的行为开关也是这个口径（{@code feeRequested} 用 {@code
   * Boolean.TRUE.equals}、 {@code restoreAutoRate} 的分支）。只收 {@code Boolean} 的实参：别的字段照上一个重载判空。
   */
  private static void rejectUnexpected(Boolean value, String field, String message) {
    if (Boolean.TRUE.equals(value)) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    }
  }

  /**
   * 键已占用时的分支（设计 1.4 节第 2 步）：指纹相同返回存下的结果，不同抛 {@code IDEMPOTENCY_KEY_REUSED}（409）。
   * 存下的行读不到、或状态码和正文是空的（同一个事务里提交的键不会这样）都是程序错误，抛 {@code IllegalStateException}，不静默。
   */
  private RecordTransactionResult storedResultOrThrow(UUID userId, String key, String fingerprint) {
    StoredResponse stored =
        idempotency
            .findStored(userId, key)
            .orElseThrow(() -> new IllegalStateException("键被占用却读不到它的行（并发提交的键一定在同一事务里可见）：" + key));
    if (stored.status() == null || stored.body() == null) {
      throw new IllegalStateException("已提交的幂等键必须带着第一次的结果：" + key);
    }
    if (!fingerprint.equals(stored.fingerprint())) {
      throw new DomainException(GlobalErrorCode.IDEMPOTENCY_KEY_REUSED, "这个请求之前提交过，内容不一样");
    }
    return RecordTransactionResult.stored(stored.status(), stored.body());
  }

  // ---------------------------------------------------------------- 币种、汇率和实扣（F-005 设计
  // 1.4.2、1.4.6、2.4 节）

  /**
   * 一笔收入支出落库要用的汇率三件套：汇率（传给聚合的，外币消费是“原币→账户币种”，其余是“本行金额的币种→本位币”）、 来源和实扣金额（账户的币种，可空——同币种的行没有实扣）、
   * 实扣→本位币的汇率（实扣非空时必填）。每种情形的取值照补充说明第五节的表（设计 1.4.2、1.4.6 节）。
   *
   * @param exchangeRate 汇率
   * @param source 汇率的来源
   * @param settledAmount 实扣金额（账户的币种），同币种的行传空
   * @param settledToBaseRate 账户币种→本位币的汇率，没有实扣时传空
   */
  private record ResolvedExchange(
      BigDecimal exchangeRate,
      ExchangeRateSource source,
      Money settledAmount,
      BigDecimal settledToBaseRate) {}

  /**
   * 新建时汇率和实扣的取值（设计 1.4.2 节）：同币种没有实扣、汇率是“账户币种→本位币”（本位币就是 1、不查表）； 外币消费的实扣必填（缺了 REQUIRED，编辑的口径见 {@link
   * #resolveExchangeForUpdate}）， 汇率带了手动按手动，没带按交易日期自动取（两币种都不是本位币时查询服务自己走交叉）， 取不到且没给手动是 {@code
   * TXN_EXCHANGE_RATE_REQUIRED}。
   */
  private ResolvedExchange resolveExchangeForRecord(
      RecordTransactionRequest request,
      String currency,
      String accountCurrency,
      String baseCurrency,
      int accountCurrencyDecimals) {
    if (currency.equals(accountCurrency)) {
      return new ResolvedExchange(
          rateToBaseOrThrow(accountCurrency, baseCurrency, request.transactionDate()),
          ExchangeRateSource.AUTO,
          null,
          null);
    }
    require(request.settledAmount(), "settledAmount", "实际扣款金额必须提供");
    BigDecimal settledToBaseRate =
        rateToBaseOrThrow(accountCurrency, baseCurrency, request.transactionDate());
    if (request.exchangeRate() != null) {
      return new ResolvedExchange(
          request.exchangeRate(),
          ExchangeRateSource.MANUAL,
          new Money(request.settledAmount(), accountCurrency),
          settledToBaseRate);
    }
    return new ResolvedExchange(
        crossRateOrThrow(currency, accountCurrency, baseCurrency, request.transactionDate()),
        ExchangeRateSource.AUTO,
        new Money(request.settledAmount(), accountCurrency),
        settledToBaseRate);
  }

  /**
   * 编辑时汇率和实扣的取值（设计 1.4.6 节；补充说明第五节的表）：带 {@code restoreAutoRate = true} 换回交易日期的自动汇率、 来源改自动、实扣回默认；带
   * {@code exchangeRate} 按手动；什么都不带时——币种对没变才保持原来源： 自动（原来源）的按新日期重取并实扣回默认，手动的只重算折算、实扣沿用原值。
   * 币种对变了（交易的币种或账户的币种和原来不同）时旧值属于旧的币种对、不沿用——带 {@code exchangeRate} 照带的手动处理，
   * 两个都没带就按交易日期重取“原币→新账户币种”的自动汇率、实扣回默认值、来源改 {@code AUTO}。
   * 实扣没带且沿用不到原值（原来是同币种的行、这次改成了外币消费）时按默认值落——外币消费的行必须有实扣（设计 2.4 节的口径）。
   *
   * @param pairChanged 交易的币种或账户的币种和原来的是否不同（设计 1.4.6 节：变了不沿用旧的手动汇率和实扣）
   */
  private ResolvedExchange resolveExchangeForUpdate(
      RecordTransactionRequest request,
      Transaction existing,
      Money amount,
      String currency,
      String accountCurrency,
      String baseCurrency,
      int accountCurrencyDecimals,
      boolean pairChanged) {
    if (currency.equals(accountCurrency)) {
      // 编辑后币种变成和账户一样的行（原来是外币消费、这次 cur 等于账户）走同币种的那一行：来源回到 AUTO、没有实扣
      return new ResolvedExchange(
          rateToBaseOrThrow(accountCurrency, baseCurrency, request.transactionDate()),
          ExchangeRateSource.AUTO,
          null,
          null);
    }
    BigDecimal settledToBaseRate =
        rateToBaseOrThrow(accountCurrency, baseCurrency, request.transactionDate());
    BigDecimal rate;
    ExchangeRateSource source;
    if (Boolean.TRUE.equals(request.restoreAutoRate())) {
      rate = crossRateOrThrow(currency, accountCurrency, baseCurrency, request.transactionDate());
      source = ExchangeRateSource.AUTO;
    } else if (request.exchangeRate() != null) {
      rate = request.exchangeRate();
      source = ExchangeRateSource.MANUAL;
    } else if (!pairChanged && existing.getExchangeRateSource() == ExchangeRateSource.MANUAL) {
      // 手动的按新日期不重取（需求 28）：汇率保持原值、只重算折算；
      // 只在币种对没变时适用——变了旧值就没有意义（设计 1.4.6 节），落到下面按日期重取的那条
      rate = existing.getExchangeRate();
      source = ExchangeRateSource.MANUAL;
    } else {
      rate = crossRateOrThrow(currency, accountCurrency, baseCurrency, request.transactionDate());
      source = ExchangeRateSource.AUTO;
    }
    Money settled;
    if (request.settledAmount() != null) {
      settled = new Money(request.settledAmount(), accountCurrency);
    } else if (source == ExchangeRateSource.AUTO || pairChanged) {
      // 币种对变了不沿用旧实扣（它属于旧的币种对），落新汇率的默认值
      settled = defaultSettled(amount, rate, accountCurrencyDecimals);
    } else {
      settled =
          existing
              .getSettledAmount()
              .map(value -> new Money(normalized(value), accountCurrency))
              .orElseGet(() -> defaultSettled(amount, rate, accountCurrencyDecimals));
    }
    return new ResolvedExchange(rate, source, settled, settledToBaseRate);
  }

  /** 实扣的默认值：原币金额 × 汇率，按账户币种的小数位 {@code HALF_UP} 舍入（设计 1.4.6 节）。 */
  private static Money defaultSettled(Money amount, BigDecimal rate, int accountCurrencyDecimals) {
    return amount.multiply(rate, accountCurrencyDecimals, RoundingMode.HALF_UP);
  }

  // ---------------------------------------------------------------- 跨币种转账的解析（F-005 设计 1.4.5
  // 节；补充说明第三节）

  /**
   * 一笔转账落库要用的两条腿的值：转出腿的汇率（转出币种→本位币）、表单上那条转出→转入的汇率、来源、 转入腿的币种、转入金额和转入腿的汇率（转入币种→本位币）。 记一笔和编辑共用（补充说明第
   * 10 条：解析做成独立的方法，返回一个私有的记录类型）。
   *
   * @param exchangeRate 转出币种→本位币的汇率（转出腿的本位币金额用它算）
   * @param conversionRate 转出币种→转入币种的汇率（表单上那条，需求 31）
   * @param source 汇率的来源：两个账户币种相同、或请求什么都没给时是自动，带了 {@code conversionRate} 或 {@code toAmount} 是手动
   * @param toCurrency 转入腿的币种（转入账户的币种）
   * @param toAmount 转入金额（转入账户的币种）
   * @param toExchangeRate 转入币种→本位币的汇率（转入腿的本位币金额用它算）
   */
  private record ResolvedTransfer(
      BigDecimal exchangeRate,
      BigDecimal conversionRate,
      ExchangeRateSource source,
      String toCurrency,
      Money toAmount,
      BigDecimal toExchangeRate) {}

  /**
   * 同币种转账的两腿补全（TRF-I01、TRF-I11；设计 1.4.1 节）：两腿相等、差额 0，不生成损益行。 {@code exchangeRate} 是转出币种→本位币（本位币时 1
   * 不查表，否则按日期取、取不到是 {@code TXN_EXCHANGE_RATE_REQUIRED}）， {@code toExchangeRate} 等于它；{@code
   * conversionRate} 1、{@code toAmount} 等于金额、来源自动。
   */
  private ResolvedTransfer sameCurrencyTransfer(
      Money amount, String fromCurrency, String toCurrency, String baseCurrency, LocalDate date) {
    BigDecimal legRate = rateToBaseOrThrow(fromCurrency, baseCurrency, date);
    return new ResolvedTransfer(
        legRate, BigDecimal.ONE, ExchangeRateSource.AUTO, toCurrency, amount, legRate);
  }

  /**
   * 新建跨币种转账时两条腿和转出→转入汇率的取值（补充说明第三节的表）： {@code conversionRate} 和 {@code toAmount}
   * 至少给一个——只给汇率按它算转入金额、 只给转入金额反算汇率、 两个都给以转入金额为准（请求里的汇率被反算覆盖），来源手动； 两个都没给用当日自动交叉汇率（来源自动），取不到是 {@code
   * TXN_EXCHANGE_RATE_REQUIRED}。 两腿到本位币的汇率先取（同币种的腿是 1 不查表），空都是 {@code TXN_EXCHANGE_RATE_REQUIRED}。
   */
  private ResolvedTransfer resolveTransferForRecord(
      RecordTransactionRequest request,
      Money amount,
      String fromCurrency,
      String toCurrency,
      String baseCurrency,
      LocalDate date) {
    BigDecimal exchangeRate = rateToBaseOrThrow(fromCurrency, baseCurrency, date);
    BigDecimal toExchangeRate = rateToBaseOrThrow(toCurrency, baseCurrency, date);
    int toCurrencyDecimals = currencies.decimalsOf(toCurrency);
    if (request.conversionRate() == null && request.toAmount() == null) {
      BigDecimal conversionRate = crossRateOrThrow(fromCurrency, toCurrency, baseCurrency, date);
      return new ResolvedTransfer(
          exchangeRate,
          conversionRate,
          ExchangeRateSource.AUTO,
          toCurrency,
          FxSettlementDomainService.toAmountOf(amount, conversionRate, toCurrencyDecimals),
          toExchangeRate);
    }
    if (request.toAmount() == null) {
      // 只给汇率：转入金额按它算默认值（TRF-I04）
      BigDecimal conversionRate = request.conversionRate();
      return new ResolvedTransfer(
          exchangeRate,
          conversionRate,
          ExchangeRateSource.MANUAL,
          toCurrency,
          FxSettlementDomainService.toAmountOf(amount, conversionRate, toCurrencyDecimals),
          toExchangeRate);
    }
    // 只给转入金额、或两个都给：以转入金额为准，反算覆盖请求里的汇率（TRF-I03、TRF-I05）
    Money toAmount = new Money(request.toAmount(), toCurrency);
    return new ResolvedTransfer(
        exchangeRate,
        FxSettlementDomainService.conversionRateOf(amount, toAmount),
        ExchangeRateSource.MANUAL,
        toCurrency,
        toAmount,
        toExchangeRate);
  }

  /** 转账的两个账户的币种对改了没有（设计 1.4.6 节）：转出或转入任一账户换成不同币种的账户就是变了—— 旧的手动汇率和转入金额属于旧的币种对，变了就不沿用、按新建的规则重新解析。 */
  private boolean transferPairChanged(
      Transaction existing, List<Account> locked, String newFromCurrency, String newToCurrency) {
    String fromCurrency = lockedById(locked, existing.getAccountId()).getCurrencyCode();
    String toCurrency =
        existing.getToAccountId().map(id -> lockedById(locked, id).getCurrencyCode()).orElseThrow();
    return !fromCurrency.equals(newFromCurrency) || !toCurrency.equals(newToCurrency);
  }

  /**
   * 编辑跨币种转账时两条腿和转出→转入汇率的取值（补充说明第三节；设计 1.4.6 节的“币种对变了按新建的规则重新解析”）： 请求带了 {@code
   * conversionRate}、{@code toAmount} 中的任何一个，照新建的后三行按手动处理（带了就按带的，币种对变没变不影响）；
   * 两个都没带时——币种对没变才保持原来源：原来是自动的按（可能改过的）日期重取交叉汇率、转入金额回默认值； 原来是手动的沿用库里的 {@code conversionRate} 和
   * {@code toAmount}（削掉列补的尾零再沿用，防 {@code checkAmountScale} 把补齐 4 位的列值误判超限），只重算两腿的本位币金额。
   * 币种对变了（转出或转入账户换成不同币种的账户）时旧值属于旧的币种对、不沿用，落到按日期重取的那条——按新币种对重取交叉汇率、 转入金额回默认值、来源改自动。两腿到本位币的汇率都按新日期重取。
   *
   * @param pairChanged 转出、转入两个账户的币种对和原来的是否不同（设计 1.4.6 节：变了不沿用旧值）
   */
  private ResolvedTransfer resolveTransferForUpdate(
      RecordTransactionRequest request,
      Transaction existing,
      Money amount,
      String fromCurrency,
      String toCurrency,
      String baseCurrency,
      LocalDate date,
      boolean pairChanged) {
    BigDecimal exchangeRate = rateToBaseOrThrow(fromCurrency, baseCurrency, date);
    BigDecimal toExchangeRate = rateToBaseOrThrow(toCurrency, baseCurrency, date);
    int toCurrencyDecimals = currencies.decimalsOf(toCurrency);
    if (request.conversionRate() == null
        && request.toAmount() == null
        && !pairChanged
        && existing.getExchangeRateSource() == ExchangeRateSource.MANUAL) {
      // 手动的按新日期不重取（需求 28 的转账版）：沿用库里的两条值、只重算两腿的本位币金额；
      // 只在币种对没变时适用——变了旧值就没有意义（设计 1.4.6 节），落到下面按日期重取的那条
      return new ResolvedTransfer(
          exchangeRate,
          normalized(existing.getConversionRate().orElseThrow()),
          ExchangeRateSource.MANUAL,
          toCurrency,
          new Money(normalized(existing.getToAmount().orElseThrow()), toCurrency),
          toExchangeRate);
    }
    if (request.conversionRate() == null && request.toAmount() == null) {
      // 自动的按新日期重取（需求 28 的转账版）：交叉汇率按新日期取、转入金额回默认值
      BigDecimal conversionRate = crossRateOrThrow(fromCurrency, toCurrency, baseCurrency, date);
      return new ResolvedTransfer(
          exchangeRate,
          conversionRate,
          ExchangeRateSource.AUTO,
          toCurrency,
          FxSettlementDomainService.toAmountOf(amount, conversionRate, toCurrencyDecimals),
          toExchangeRate);
    }
    if (request.toAmount() == null) {
      BigDecimal conversionRate = request.conversionRate();
      return new ResolvedTransfer(
          exchangeRate,
          conversionRate,
          ExchangeRateSource.MANUAL,
          toCurrency,
          FxSettlementDomainService.toAmountOf(amount, conversionRate, toCurrencyDecimals),
          toExchangeRate);
    }
    Money toAmount = new Money(request.toAmount(), toCurrency);
    return new ResolvedTransfer(
        exchangeRate,
        FxSettlementDomainService.conversionRateOf(amount, toAmount),
        ExchangeRateSource.MANUAL,
        toCurrency,
        toAmount,
        toExchangeRate);
  }

  /**
   * 列读出来的值削掉补的尾零（{@code numeric(19,4)} 一律补到 4 位）：沿用原实扣、原汇率之前先还原到 写入时的小数位——金额按币种位核的小数位（{@code
   * checkAmountScale}）才对得上； 削完标度小于 0 就回到 0 位，防 {@code stripTrailingZeros} 的科学记法（照 {@code
   * TransactionResponse#plainRate} 的写法）。
   */
  private static BigDecimal normalized(BigDecimal value) {
    BigDecimal stripped = value.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }

  /**
   * 币种→本位币的汇率：账户币种就是本位币时是 1、不查表（同币种的分支）；否则按日期取，取不到抛 {@code TXN_EXCHANGE_RATE_REQUIRED}。
   * 同币种的行和外币消费的“实扣→本位币”共用（补充说明第五节的表）。
   */
  private BigDecimal rateToBaseOrThrow(String currency, String baseCurrency, LocalDate date) {
    if (currency.equals(baseCurrency)) {
      return BigDecimal.ONE;
    }
    return rates
        .rateToBase(currency, baseCurrency, date)
        .map(ResolvedRate::rate)
        .orElseThrow(TransactionService::exchangeRateRequired);
  }

  /** 任意两币种的汇率（两币种都不是本位币时查询服务自己走交叉），取不到抛 {@code TXN_EXCHANGE_RATE_REQUIRED}。 */
  private BigDecimal crossRateOrThrow(
      String source, String target, String baseCurrency, LocalDate date) {
    return rates
        .rate(source, target, baseCurrency, date)
        .map(ResolvedRate::rate)
        .orElseThrow(TransactionService::exchangeRateRequired);
  }

  /** 取不到这个日期的汇率（需求 19、37；F-005 设计 1.4.2 节）：不能保存。 */
  private static TransactionException exchangeRateRequired() {
    return new TransactionException(
        TransactionErrorCode.TXN_EXCHANGE_RATE_REQUIRED, "取不到这个日期的汇率，请手动填写汇率或者稍后重试");
  }

  /**
   * F-005 七个新字段的字段集（补充说明第三节的表；新建和编辑共用一处，两份重复会分叉）：转账不认 {@code currency}、{@code exchangeRate}、 {@code
   * settledAmount}、{@code recordFee}、{@code restoreAutoRate}（更正 9：恢复自动汇率是编辑外币消费的，转账的编辑保持原来源），
   * 两个账户币种相同时也不认跨币种的 {@code toAmount}、{@code conversionRate}（TRF-I01、FX-I14）；
   * 同币种的收入支出不认汇率三件套和手续费；外币消费的编辑只拒手续费 （需求 25：手续费是独立的一笔，可以单独修改和删除， 新建和编辑共用一个请求对象，消息按 {@code edit}
   * 取）。两个布尔显式传 {@code false} 算没带（见 {@link #rejectUnexpected(Boolean, String, String)} 的说明）。 调用处先核
   * {@code currency}（转账不核它——币种本身就在拒绝之列），这里的次序固定、先命中的先报： 转账是 {@code currency} → 同币种时的 {@code
   * toAmount}、{@code conversionRate} → {@code exchangeRate} → {@code settledAmount} → {@code
   * recordFee} → {@code restoreAutoRate}； 同币种的收入支出是 {@code exchangeRate} → {@code settledAmount} →
   * {@code recordFee} → {@code restoreAutoRate}。
   *
   * @param request 请求
   * @param transfer 是否转账
   * @param sameCurrency 两个账户（或交易与账户）的币种是否相同
   * @param edit 是否编辑（recordFee 的消息按它取）
   */
  private static void rejectUnexpectedFxFields(
      RecordTransactionRequest request, boolean transfer, boolean sameCurrency, boolean edit) {
    if (transfer) {
      rejectUnexpected(request.currency(), "currency", "转账不认交易的币种");
      if (sameCurrency) {
        rejectUnexpected(request.toAmount(), "toAmount", "同币种的转账不认转入金额");
        rejectUnexpected(request.conversionRate(), "conversionRate", "同币种的转账不认转出→转入的汇率");
      }
      rejectUnexpected(request.exchangeRate(), "exchangeRate", "转账不认手动汇率");
      rejectUnexpected(request.settledAmount(), "settledAmount", "转账不认实际扣款金额");
      rejectUnexpected(request.recordFee(), "recordFee", "转账不记手续费");
      rejectUnexpected(request.restoreAutoRate(), "restoreAutoRate", "转账不认恢复自动汇率");
      return;
    }
    if (sameCurrency) {
      rejectUnexpected(request.exchangeRate(), "exchangeRate", "同币种的交易不认手动汇率");
      rejectUnexpected(request.settledAmount(), "settledAmount", "同币种的交易没有实际扣款金额");
      rejectUnexpected(request.recordFee(), "recordFee", edit ? "编辑不记手续费" : "同币种的交易没有手续费可记");
      rejectUnexpected(request.restoreAutoRate(), "restoreAutoRate", "同币种的交易不认恢复自动汇率");
    } else if (edit) {
      rejectUnexpected(request.recordFee(), "recordFee", "编辑不记手续费");
    }
  }

  /** 新建时的 {@link #checkCurrencyAllowed(String, String, List, String)}：没有“原来的币种”可以放行。 */
  private static void checkCurrencyAllowed(
      String currency, String accountCurrency, List<String> enabledCurrencies) {
    checkCurrencyAllowed(currency, accountCurrency, enabledCurrencies, null);
  }

  /**
   * 交易的币种必须等于账户的币种，或者是本账本启用的币种（需求 21；F-005 设计 2.4 节）： 都不是时 {@code VALIDATION_FAILED}，明细恰好一条 {@code
   * currency}/{@code UNEXPECTED}。编辑时 {@code existingCurrency} 是这一笔原来的币种：没改币种就放行，即使账本已经停用了它（需求第 11
   * 条，停用一个币种不影响已有的交易）；新建传 {@code null}。
   */
  private static void checkCurrencyAllowed(
      String currency,
      String accountCurrency,
      List<String> enabledCurrencies,
      String existingCurrency) {
    if (!currency.equals(existingCurrency)
        && !currency.equals(accountCurrency)
        && !enabledCurrencies.contains(currency)) {
      String message = "币种必须是账户的币种，或者是本账本启用的币种";
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail("currency", "UNEXPECTED", message)));
    }
  }

  /** 差额不大于 0 时带了 recordFee（需求 25；F-005 设计 1.4.2 节；FX-I05）：没有手续费可记。 */
  private static DomainException feeDifferenceNotPositive() {
    String message = "实际扣款金额不大于折算金额，没有手续费可记";
    return new DomainException(
        GlobalErrorCode.VALIDATION_FAILED,
        message,
        List.of(new ErrorDetail("recordFee", "UNEXPECTED", message)));
  }

  // ---------------------------------------------------------------- 成员档案的规则（F-004 设计 1.5 节，决策 07）

  /**
   * 记一笔时成员档案的取值：个人账本里带了是 {@code UNEXPECTED}、不带就是空；家庭账本里带了就用它（核 {@code isUsable}）， 没带用本人绑定的档案，
   * 本人也没有绑定是 {@code REQUIRED}（加入家庭时一定绑定了档案，没有只可能是数据出了问题，照“缺必填项”处理）。 转账的成员已经在 {@code
   * checkConditionalRequired} 里拦下，这里固定是本人绑定的档案。
   */
  private UUID resolveMemberProfileIdForRecord(
      UUID userId, UUID ledgerId, RecordTransactionRequest request) {
    if (!isFamilyLedger(ledgerId)) {
      rejectUnexpected(request.memberProfileId(), "memberProfileId", "个人账本不记成员档案");
      return null;
    }
    if (request.type() == TransactionType.TRANSFER) {
      return boundProfileIdOrRequired(userId, ledgerId);
    }
    UUID requested =
        request.memberProfileId() != null
            ? request.memberProfileId()
            : boundProfileIdOrRequired(userId, ledgerId);
    if (!memberProfiles.isUsable(ledgerId, requested, false)) {
      throw memberProfileNotUsable();
    }
    return requested;
  }

  /**
   * 编辑时成员档案的取值（整体替换）：家庭账本里必须带，没带是 {@code REQUIRED}； 带的还是这一笔原来的档案时已归档的也算能用（需求 36，TXM-I09），
   * 改成别的档案按正常的标准核（{@code isUsable}）。 个人账本里带了是 {@code UNEXPECTED}、不带是空。 转账的成员请求里带不了（已在 {@code
   * checkConditionalRequired} 拦下），和记账一样固定是本人绑定的档案。
   */
  private UUID resolveMemberProfileIdForUpdate(
      UUID userId, UUID ledgerId, RecordTransactionRequest request, Transaction transaction) {
    if (!isFamilyLedger(ledgerId)) {
      rejectUnexpected(request.memberProfileId(), "memberProfileId", "个人账本不记成员档案");
      return null;
    }
    if (request.type() == TransactionType.TRANSFER) {
      return boundProfileIdOrRequired(userId, ledgerId);
    }
    UUID requested = request.memberProfileId();
    if (requested == null) {
      throw requiredMemberProfile("家庭账本的流水必须带成员档案");
    }
    boolean allowArchived = transaction.getMemberProfileId().map(requested::equals).orElse(false);
    if (!memberProfiles.isUsable(ledgerId, requested, allowArchived)) {
      throw memberProfileNotUsable();
    }
    return requested;
  }

  /** 本人在这个账本所属的家庭里绑定的档案；没有绑定是 {@code VALIDATION_FAILED} 的 {@code REQUIRED}（TXM-I07）。 */
  private UUID boundProfileIdOrRequired(UUID userId, UUID ledgerId) {
    return memberProfiles
        .boundProfileId(ledgerId, userId)
        .orElseThrow(() -> requiredMemberProfile("本人没有绑定的成员档案，家庭账本的流水要记成员"));
  }

  /**
   * 这个账本是不是家庭账本（F-004 设计 1.5 节）：权限判定已经通过、账本一定在，多查一次库可以接受。 按账本有没有归属的家庭判——家庭账本带 {@code
   * familyId}，个人账本（和示例账本）没有； 不用 {@code ledger.domain} 的 {@code LedgerType}（bookkeeping 引用不了 ledger
   * 的领域层）。
   */
  private boolean isFamilyLedger(UUID ledgerId) {
    return ledgers.getLedger(ledgerId).familyId() != null;
  }

  /** 缺成员档案的明细（照 {@code checkConditionalRequired} 抛明细的写法）。 */
  private static DomainException requiredMemberProfile(String message) {
    return new DomainException(
        GlobalErrorCode.VALIDATION_FAILED,
        message,
        List.of(new ErrorDetail("memberProfileId", "REQUIRED", message)));
  }

  /** 引用的成员档案不可用（BR-08；TXM-I03、I09）：和别的引用同一个码的写法。 */
  private static TransactionException memberProfileNotUsable() {
    return new TransactionException(
        TransactionErrorCode.TXN_MEMBER_PROFILE_NOT_USABLE, "要选本家庭里状态正常的成员档案");
  }

  // ---------------------------------------------------------------- 引用、快照和响应的组装

  /** 一笔交易所涉及的账户标识：转账两个，收入支出一个。 */
  private static Collection<UUID> referencedAccountIds(
      UUID accountId, UUID fromAccountId, UUID toAccountId) {
    LinkedHashSet<UUID> referenced = new LinkedHashSet<>();
    if (accountId != null) {
      referenced.add(accountId);
    }
    if (fromAccountId != null) {
      referenced.add(fromAccountId);
    }
    if (toAccountId != null) {
      referenced.add(toAccountId);
    }
    return referenced;
  }

  /** 锁到的账户里找标识对应的那一个：不在这一账本里时和领域服务同一个码、同一句说明（TXN-I18：四种原因不区分）。 */
  private static Account lockedById(List<Account> locked, UUID accountId) {
    return locked.stream()
        .filter(account -> account.getId().equals(accountId))
        .findFirst()
        .orElseThrow(TransactionService::accountNotUsable);
  }

  /**
   * 锁住并取回引用的分类（设计 1.5 节；F-003 决策 04）：{@code findAllForUpdate} 悲观写锁这一行（先例：账户的同名方法），
   * 在锁账户之后调用，锁到事务结束才放开。从锁到的列表里按标识取，取不到（不在这一账本里）时和领域服务同一个码、 同一句说明（TXN-I19）。
   */
  private Category lockedCategory(UUID ledgerId, UUID categoryId) {
    return categoryIn(categories.findAllForUpdate(ledgerId, Set.of(categoryId)), categoryId);
  }

  /** 锁到的分类里按标识取，取不到（不在这一账本里）时和领域服务同一个码、同一句说明（TXN-I19）。 */
  private static Category categoryIn(List<Category> locked, UUID categoryId) {
    return locked.stream()
        .filter(category -> category.getId().equals(categoryId))
        .findFirst()
        .orElseThrow(TransactionService::categoryNotUsable);
  }

  /** 锁到的分类里按标识取，取不到是空（手续费分类先查后锁、锁不到再补建时用）。 */
  private static Category categoryInOrNull(List<Category> locked, UUID categoryId) {
    return locked.stream()
        .filter(category -> category.getId().equals(categoryId))
        .findFirst()
        .orElse(null);
  }

  /** 账户的快照（设计 1.3 节）：跨聚合的检查需要的字段，从聚合抄出来。 */
  private static AccountSnapshot snapshotOf(Account account) {
    return new AccountSnapshot(
        account.getId(),
        account.getLedgerId(),
        account.getType(),
        account.getStatus(),
        account.getCurrencyCode(),
        account.getOpeningDate());
  }

  /** 分类的快照。 */
  private static CategorySnapshot snapshotOf(Category category) {
    return new CategorySnapshot(
        category.getId(),
        category.getLedgerId(),
        category.getType(),
        category.isPrincipalFlow(),
        category.getStatus());
  }

  /**
   * 改动前那笔的只读副本（checkForChange 要拿它比对引用有没有变；change 改的是同一个实例）。 成员档案不参与比对（它的核对在应用服务的 {@code isUsable}
   * 里，F-004 设计 1.5 节），但副本是改动前的完整快照， 原来的 {@code memberProfileId} 也带上。
   *
   * <p>实扣的折算没有单独的列（库里只有折算结果 base_amount）：实扣行按“实扣 × 汇率 = 本位币金额”把汇率反推出来（{@code MathContext.DECIMAL64}
   * 的精度足够重建同一个 base_amount）； 副本只用于比对引用，实扣行的本位币金额本来就不再等于金额 × 汇率。 实扣的币种是这一笔原来引用的账户的币种（实扣的列语义，需求
   * 23；账户改了的话从锁到的行里取原来的那个）。
   */
  private static Transaction copyOfBefore(
      Transaction transaction, int baseCurrencyDecimals, String originalAccountCurrency) {
    if (transaction.getType() == TransactionType.TRANSFER) {
      return Transaction.transfer(
          transaction.getId(),
          transaction.getLedgerId(),
          transaction.getAmount(),
          transaction.getExchangeRate(),
          transaction.getConversionRate().orElseThrow(),
          transaction.getExchangeRateSource(),
          transaction.getToCurrency().orElseThrow(),
          transaction
              .getToAmount()
              .map(toAmount -> new Money(toAmount, transaction.getToCurrency().orElseThrow()))
              .orElseThrow(),
          transaction.getToExchangeRate().orElseThrow(),
          baseCurrencyDecimals,
          transaction.getTransactionDate(),
          transaction.getAccountId(),
          transaction.getToAccountId().orElseThrow(),
          transaction.getMemberProfileId().orElse(null),
          transaction.getNote().orElse(null),
          transaction.getCreatedBy().orElse(null),
          transaction.getCreatedAt());
    }
    BigDecimal settled = transaction.getSettledAmount().orElse(null);
    Money settledAmount = settled == null ? null : new Money(settled, originalAccountCurrency);
    BigDecimal settledToBaseRate =
        settled == null ? null : transaction.getBaseAmount().divide(settled, MathContext.DECIMAL64);
    return Transaction.record(
        transaction.getId(),
        transaction.getLedgerId(),
        transaction.getType(),
        transaction.getAmount(),
        transaction.getExchangeRate(),
        transaction.getExchangeRateSource(),
        settledAmount,
        settledToBaseRate,
        baseCurrencyDecimals,
        transaction.getTransactionDate(),
        transaction.getAccountId(),
        transaction.getCategoryId().orElseThrow(),
        transaction.getPrincipalAmount().isPresent(),
        transaction.getMemberProfileId().orElse(null),
        transaction.getNote().orElse(null),
        transaction.getCreatedBy().orElse(null),
        transaction.getCreatedAt());
  }

  /** 账本里全部账户（含已归档的）按标识索引：响应里的账户名一次查出来（设计 2.2 节）。 */
  private Map<UUID, Account> accountsByName(UUID ledgerId) {
    return accounts.findAllByLedgerId(ledgerId, true).stream()
        .collect(
            Collectors.toMap(Account::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
  }

  /** 账本里全部分类按标识索引：响应里的分类名一次查出来。 */
  private Map<UUID, Category> categoriesByName(UUID ledgerId) {
    return categories.findAllByLedgerId(ledgerId).stream()
        .collect(
            Collectors.toMap(
                Category::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
  }

  /** 一笔交易的成员档案的姓名（响应里的 {@code memberProfileName}）：个人账本的流水没有成员，空集合不发查询。 */
  private Map<UUID, String> memberProfileNamesOf(Transaction transaction) {
    return memberProfiles.namesOf(
        transaction.getMemberProfileId().stream().collect(Collectors.toUnmodifiableSet()));
  }

  /** 取一笔还能改的交易（不存在或已删除都是 404，设计 2.2 节）。 */
  private Transaction findActiveOrThrow(UUID ledgerId, UUID transactionId) {
    Transaction transaction =
        transactions
            .findByLedgerIdAndId(ledgerId, transactionId)
            .orElseThrow(() -> notFound(transactionId));
    if (transaction.isDeleted()) {
      throw notFound(transactionId);
    }
    return transaction;
  }

  /** 引用的账户不可用（FS-TXN-01 异常第 3 条；TXN-I18）：和领域服务同一个码、同一句说明。 */
  private static TransactionException accountNotUsable() {
    return new TransactionException(TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE, "要选本账本里状态正常的现金账户");
  }

  /** 引用的分类不可用（TXN-R02；TXN-I19）：和领域服务同一个码、同一句说明。 */
  private static TransactionException categoryNotUsable() {
    return new TransactionException(
        TransactionErrorCode.TXN_CATEGORY_NOT_USABLE, "分类和交易的类型对不上，或者已经隐藏了");
  }

  /** 交易不在路径里的账本（别的账本的、不存在的、已删除的）：404，响应里没有任何数据（设计 2.5 节）。 */
  private static DomainException notFound(UUID transactionId) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, "交易不存在：" + transactionId);
  }
}
