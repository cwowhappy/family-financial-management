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
import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.LedgerDates;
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
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 记账的应用服务（FS-TXN-01、03、06，设计 2.2 节）：记一笔（收入、支出、转账）、流水列表、详情、编辑和删除。
 *
 * <p>每个接口都先过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）： 读的用 {@code READ}，记账用 {@code
 * RECORD_TRANSACTION}，改和删用 {@code MODIFY_TRANSACTION}。 事务的边界在公开方法上（代码规范 3.8）：记一笔、编辑、删除之前先 {@code
 * findAllForUpdate} 锁涉及的账户的行（设计 1.5 节，决策 04），记账和编辑再锁引用的分类的行（次序固定为先账户、后分类， F-003 决策 04），锁和检查在同一个事务里。
 * 请求体按类型有字段集（设计 2.2 节的接口表）：缺该有的引用字段和带类型用不到的引用字段 都归 {@code VALIDATION_FAILED}（明细码 {@code
 * REQUIRED}、{@code UNEXPECTED}，见 {@code checkConditionalRequired}）。
 *
 * <p>记一笔要求幂等键（接口设计第 6 章）：键的行和业务在同一个事务里提交或回滚（设计 1.4 节）， 业务失败时键一起回滚，客户端可以重试；提交了的键带着第一次的结果，
 * 重复请求内容一样时原样返回。金额的币种取自资金账户，小数位从 currency 模块取了传给领域服务（决策 12）； “今天”按账本的时区算（GR-26，{@code
 * LedgerDates.today}）。余额不落库，这里不碰账户的余额（决策 02）。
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

  private final LedgerAccessService ledgerAccess;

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
      LedgerAccessService ledgerAccess,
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
    this.ledgerAccess = ledgerAccess;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 记一笔（FS-TXN-01、FS-TXN-03，TXN-I15 到 I37）：顺序是判权限 → 核幂等键 → 占键 → 条件必填 → 锁账户 → 锁分类 → 取快照 → 组装交易 →
   * 领域服务的检查 → 保存 → 存第一次的结果。所有步骤在同一个事务里，业务失败时键的行一起回滚（TXN-I28）。
   *
   * <p>幂等（设计 1.4 节）：键已占用时比指纹（方法、路径、正文），相同返回存下的结果（不再做任何业务）， 不同抛 {@code
   * IDEMPOTENCY_KEY_REUSED}。指纹的三个输入由 Controller 传来——方法、带账本标识的路径、原始的请求正文（{@code RequestBodyAdvice}
   * 缓存下来的），应用层不感知 HTTP。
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
    CategorySnapshot categorySnapshot = null;
    if (!transfer) {
      // 锁引用的分类的行（设计 1.5 节；F-003 决策 04）：次序固定为先账户、后分类，都放在改任何一行之前；
      // 合并进行时这里会等到合并结束，再读到已隐藏的分类，按原来的规则拒绝
      categorySnapshot = snapshotOf(lockedCategory(ledgerId, request.categoryId()));
    }
    int decimals = currencies.decimalsOf(account.getCurrencyCode());
    // 汇率这个 feature 里恒为 1（币种取自账户，等于本位币）；金额的币种取自账户
    Money amount = new Money(request.amount(), account.getCurrencyCode());
    Transaction transaction =
        transfer
            ? Transaction.transfer(
                idGenerator.next(),
                ledgerId,
                amount,
                BigDecimal.ONE,
                request.transactionDate(),
                request.fromAccountId(),
                request.toAccountId(),
                // 成员档案的规则在 Task 9（决策 07：按账本的类型判、引用由 family 核对），这一步先传空
                null,
                request.note(),
                userId,
                now)
            : Transaction.record(
                idGenerator.next(),
                ledgerId,
                request.type(),
                amount,
                BigDecimal.ONE,
                request.transactionDate(),
                request.accountId(),
                request.categoryId(),
                categorySnapshot.isPrincipalFlow(),
                // 成员档案的规则在 Task 9（决策 07：按账本的类型判、引用由 family 核对），这一步先传空
                null,
                request.note(),
                userId,
                now);
    policy.checkForRecord(
        transaction,
        accountSnapshot,
        toAccountSnapshot,
        categorySnapshot,
        decimals,
        LedgerDates.today(clock));
    transactions.save(transaction);
    TransactionResponse response =
        TransactionResponse.of(transaction, accountsByName(ledgerId), categoriesByName(ledgerId));
    idempotency.storeResponse(userId, idempotencyKey, 201, response);
    return RecordTransactionResult.created(response);
  }

  /**
   * 编辑流水（FS-TXN-06 处理逻辑第 1、2 步，TXN-I43 到 I47）：类型不能改（TXN-R03，条件必填之前判—— 改成转账的请求本来就缺转入账户，错误得是类型不能改）；
   * 改前和改后涉及的账户合起来一次锁住，非转账再锁这一笔的分类的行（改没改都锁，F-003 决策 04）； 只有改动了的引用才查“能不能用”（设计 1.3 节），
   * 所以账户归档后只改金额和备注能通过（TXN-I46a）。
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
    checkConditionalRequired(request);
    Instant now = Instant.now(clock);
    boolean transfer = request.type() == TransactionType.TRANSFER;
    UUID accountId = transfer ? request.fromAccountId() : request.accountId();
    UUID toAccountId = transfer ? request.toAccountId() : null;
    // change 改的是同一个实例，改动前的引用要先记下来：before 是改动前那笔的只读副本（工厂方法重建，引用和金额都是原值）
    Transaction before = copyOfBefore(transaction);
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
    CategorySnapshot categorySnapshot = null;
    if (!transfer) {
      // 锁这一笔的分类的行（设计 1.5 节；F-003 决策 04）：改没改都锁——不锁的话，和“改分类的本金往来标记后
      // 批量重算”交错时，change 会带着旧的标记保存，把批量更新刚算好的 principal_amount 又写回旧值；
      // 次序固定为先账户、后分类。能不能用的检查仍只针对改动的引用（checkForChange 的规则不变）
      categorySnapshot = snapshotOf(lockedCategory(ledgerId, request.categoryId()));
    }
    // 金额的币种取改后账户的币种；分类的本金往来标记按新分类（FS-TXN-04 第 5 步在聚合的 change 里）
    int decimals = currencies.decimalsOf(account.getCurrencyCode());
    transaction.change(
        request.type(),
        new Money(request.amount(), account.getCurrencyCode()),
        BigDecimal.ONE,
        request.transactionDate(),
        accountId,
        toAccountId,
        request.categoryId(),
        categorySnapshot != null && categorySnapshot.isPrincipalFlow(),
        // 成员档案的规则在 Task 9（决策 07：按账本的类型判、引用由 family 核对），这一步先传空
        null,
        request.note(),
        now);
    policy.checkForChange(
        transaction,
        before,
        accountSnapshot,
        toAccountSnapshot,
        categorySnapshot,
        decimals,
        LedgerDates.today(clock));
    transactions.save(transaction);
    return TransactionResponse.of(
        transaction, accountsByName(ledgerId), categoriesByName(ledgerId));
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
        transaction, accountsByName(ledgerId), categoriesByName(ledgerId));
  }

  /**
   * 流水的列表（FS-TXN-05，TXN-I05 到 I09、SRCH-I04 到 I28）：排序在仓储里定死，接口的页码从 1 起、仓储从 0 起； 已删除的不在内；两个合计是全部符合
   * 条件的结果（不是当前页）的本位币金额（决策 02），转账不计。
   *
   * <p>分类含下级的展开在这里做（决策 03）：账本的分类本来就要一次读出来给响应填名称， {@code withDescendants} 就在这份列表上展开，展开后的集合替换进
   * 条件再查仓储—— 选了别的账本的分类标识时展开后只有它自己，查不出东西，不报错。日期和金额的区间前后颠倒也是在这里拦（设计 2.3 节）。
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
            filter.principal());
    TransactionSearchPage result = transactions.search(ledgerId, expanded, page - 1, pageSize);
    Map<UUID, Account> accountsById = accountsByName(ledgerId);
    Map<UUID, Category> categoriesById =
        ledgerCategories.stream()
            .collect(
                Collectors.toMap(
                    Category::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    List<TransactionResponse> items =
        result.items().stream()
            .map(transaction -> TransactionResponse.of(transaction, accountsById, categoriesById))
            .toList();
    return new TransactionListResponse(
        items, page, pageSize, result.total(), result.incomeTotal(), result.expenseTotal());
  }

  /**
   * 删除流水（FS-TXN-06 处理逻辑第 4 步；GR-18）：逻辑删除。先锁涉及的账户（转账两个）， 已删除的和不存在的是 404（第二次删除是 404，TXN-I50）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param transactionId 交易的标识，从路径里取
   */
  @Transactional
  public void delete(UUID userId, UUID ledgerId, UUID transactionId) {
    ledgerAccess.requireModifyTransaction(userId, ledgerId);
    Transaction transaction = findActiveOrThrow(ledgerId, transactionId);
    LinkedHashSet<UUID> referenced = new LinkedHashSet<>();
    referenced.add(transaction.getAccountId());
    transaction.getToAccountId().ifPresent(referenced::add);
    accounts.findAllForUpdate(ledgerId, referenced);
    transaction.delete(Instant.now(clock), userId);
    transactions.save(transaction);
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
   * <p>新建和编辑共用；在预留幂等键之后、锁账户之前判（缺、多的标识都没法锁，业务失败时键随事务回滚）。 聚合里 {@code Transaction.change} 自己的 {@code
   * checkUnexpected} 是同一规则的兜底，从应用服务走不到了，规则仍留在那里。
   */
  private static void checkConditionalRequired(RecordTransactionRequest request) {
    if (request.type() == TransactionType.TRANSFER) {
      require(request.fromAccountId(), "fromAccountId", "转出账户必须提供");
      require(request.toAccountId(), "toAccountId", "转入账户必须提供");
      rejectUnexpected(request.accountId(), "accountId", "转账不带 accountId，转出账户写 fromAccountId");
      rejectUnexpected(request.categoryId(), "categoryId", "转账没有分类");
    } else {
      require(request.accountId(), "accountId", "资金账户必须提供");
      require(request.categoryId(), "categoryId", "分类必须提供");
      rejectUnexpected(request.fromAccountId(), "fromAccountId", "只有转账有转出账户");
      rejectUnexpected(request.toAccountId(), "toAccountId", "只有转账有转入账户");
    }
  }

  private static void require(UUID value, String field, String message) {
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
  private static void rejectUnexpected(UUID value, String field, String message) {
    if (value != null) {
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
    return categories.findAllForUpdate(ledgerId, List.of(categoryId)).stream()
        .filter(category -> category.getId().equals(categoryId))
        .findFirst()
        .orElseThrow(TransactionService::categoryNotUsable);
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

  /** 改动前那笔的只读副本（checkForChange 要拿它比对引用有没有变；change 改的是同一个实例）。成员档案不参与比对，副本里先留空（规则在 Task 9）。 */
  private static Transaction copyOfBefore(Transaction transaction) {
    if (transaction.getType() == TransactionType.TRANSFER) {
      return Transaction.transfer(
          transaction.getId(),
          transaction.getLedgerId(),
          transaction.getAmount(),
          transaction.getExchangeRate(),
          transaction.getTransactionDate(),
          transaction.getAccountId(),
          transaction.getToAccountId().orElseThrow(),
          null,
          transaction.getNote().orElse(null),
          transaction.getCreatedBy().orElse(null),
          transaction.getCreatedAt());
    }
    return Transaction.record(
        transaction.getId(),
        transaction.getLedgerId(),
        transaction.getType(),
        transaction.getAmount(),
        transaction.getExchangeRate(),
        transaction.getTransactionDate(),
        transaction.getAccountId(),
        transaction.getCategoryId().orElseThrow(),
        transaction.getPrincipalAmount().isPresent(),
        null,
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
