package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountTotals;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateAccountRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateAccountRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.LedgerDates;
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
import io.github.cwowhappy.familyfinance.currency.application.ResolvedRate;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 资金账户的应用服务（FS-ACT-01 到 04，设计 2.1 节）：新建、编辑、详情、列表、归档和取消归档。
 *
 * <p>每个接口都先过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）， 读的用 {@code READ}，写的用 {@code
 * MANAGE_ACCOUNT}。事务的边界在公开方法上（代码规范 3.8）： 更新、归档、取消归档之前先 {@code findByIdForUpdate} 锁住账户的行（设计 1.5 节，决策
 * 04）， 锁和检查在同一个事务里。
 *
 * <p>账本内不重名靠 {@code ux_accounts_ledger_id_name} 兜底：应用服务先查一遍， 再捕获唯一约束的违例翻成 {@code
 * ACT_NAME_DUPLICATE}（照 AuthService 处理用户名重复的写法，ACC-I58 的先例）。
 */
@Service
public class AccountService {

  /** 期初检查的明细里最多列出的受影响交易（设计 2.3 节：最多 5 条，ACT-I33a）。 */
  private static final int AFFECTED_TRANSACTIONS_LIMIT = 5;

  private final AccountRepository accounts;

  private final TransactionRepository transactions;

  private final CategoryRepository categories;

  private final LedgerAccessService ledgerAccess;

  private final LedgerService ledgerService;

  /** 币种小数位的只读查询（决策 12）：明细里金额按它显示（设计 2.3 节的例子是 “12.50”）。 */
  private final CurrencyQueryService currencies;

  /** 按日期取汇率的查询（总体架构 3.4 节的客户与供应商行）：余额与合计折算到本位币经它取数（设计 1.4.4 节）。 */
  private final ExchangeRateQueryService exchangeRates;

  private final AccountBalanceDomainService balances;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public AccountService(
      AccountRepository accounts,
      TransactionRepository transactions,
      CategoryRepository categories,
      LedgerAccessService ledgerAccess,
      LedgerService ledgerService,
      CurrencyQueryService currencies,
      ExchangeRateQueryService exchangeRates,
      AccountBalanceDomainService balances,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.accounts = accounts;
    this.transactions = transactions;
    this.categories = categories;
    this.ledgerAccess = ledgerAccess;
    this.ledgerService = ledgerService;
    this.currencies = currencies;
    this.exchangeRates = exchangeRates;
    this.balances = balances;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 新建账户（FS-ACT-01，ACT-I11 到 I20）：缺省值在这里补——类型储蓄卡、币种本位币、期初余额 0、
   * 期初日期今天、图标按类型的默认键（图标和条款的规则由聚合收口）；排序取账本里现有账户 （含已归档）的最大值加 1，没有账户时是 0（新建的排在最后）。
   *
   * <p>造好账户之后紧接着用请求里的期初调一次 {@link Account#changeOpening}（ACT-I18）：
   * 新建也要过“期初日期不晚于今天”这条规则，不在应用服务里另写一份日期比较。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 归属的账本，从路径里取
   * @param request 请求
   * @return 建好的账户
   */
  @Transactional
  public AccountResponse create(UUID userId, UUID ledgerId, CreateAccountRequest request) {
    ledgerAccess.requireManageAccount(userId, ledgerId);
    Instant now = Instant.now(clock);
    LedgerResponse ledger = ledgerService.getLedger(ledgerId);
    AccountType type = request.type() != null ? request.type() : AccountType.DEBIT_CARD;
    String currency = request.currency() != null ? request.currency() : ledger.baseCurrency();
    if (!ledger.enabledCurrencies().contains(currency)) {
      throw currencyNotEnabled();
    }
    // 排序和重名共用一次查询：全部账户（含已归档），名称重名也含已归档的（FS-ACT-01 异常第 1 条）
    List<Account> existing = accounts.findAllByLedgerId(ledgerId, true);
    if (existing.stream().anyMatch(account -> account.getName().equals(request.name()))) {
      throw duplicateName();
    }
    int sortOrder = existing.stream().mapToInt(Account::getSortOrder).max().orElse(-1) + 1;
    LocalDate today = LedgerDates.today(clock);
    LocalDate openingDate = request.openingDate() != null ? request.openingDate() : today;
    Money openingBalance =
        new Money(
            request.openingBalance() != null ? request.openingBalance() : BigDecimal.ZERO,
            currency);
    // 期初余额和信用额度的小数位按账户币种核（F-005 的设计 1.4.3 节，BAL-I05 的 422 分支）：DTO 的 @Digits 是列精度的兜底，币种的规则更严、先触发
    checkAmountScaleAgainstCurrency(currency, openingBalance.amount(), request.creditLimit());
    Account account =
        Account.create(
            idGenerator.next(),
            ledgerId,
            request.name(),
            type,
            currency,
            request.icon(),
            sortOrder,
            openingBalance,
            openingDate,
            termsFor(
                type,
                request.creditLimit(),
                request.statementDay(),
                request.dueDay(),
                request.minPaymentRatio()),
            userId,
            now);
    // 新建的账户没有交易： earliest 为空，changeOpening 只再拦“期初日期晚于今天”（FS-ACT-02 输入字段）
    account.changeOpening(openingBalance, openingDate, today, Optional.empty(), now);
    Account saved;
    try {
      saved = accounts.save(account);
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发新建同一个名称，恰好一个成功，另一个走到这里（照 AuthService 的写法）
      throw duplicateName();
    }
    // 刚建的账户不可能有交易：合计四项全 0，不用再查一次
    return responseOf(saved, false, zeroSums(saved.getId()), ledger);
  }

  /**
   * 编辑账户（FS-ACT-01 处理逻辑第 3 到 5 步，ACT-I29 到 I38）：先锁账户的行， 名称和图标、排序随时可以改（已归档的也行，ACT-I37）； 类型和币种与原来不同才走
   * {@code changeTypeAndCurrency}（有没有交易由仓储查了传入，ACT-R01、ACT-R02）； 期初余额或期初日期与原来不同才走期初检查
   * （FS-ACT-02），所以已归档的账户只改名称和图标能通过。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @param request 请求
   * @return 改后的账户
   */
  @Transactional
  public AccountResponse update(
      UUID userId, UUID ledgerId, UUID accountId, UpdateAccountRequest request) {
    ledgerAccess.requireManageAccount(userId, ledgerId);
    Instant now = Instant.now(clock);
    // 本位币和启用的清单从账本取（折算的响应要用；币种要改时的核对也用它，同一次查询）
    LedgerResponse ledger = ledgerService.getLedger(ledgerId);
    Account account =
        accounts.findByIdForUpdate(ledgerId, accountId).orElseThrow(() -> notFound(accountId));
    // 重名的预查：同一账本里别的账户（含已归档的）有没有这个名称（ACT-I36）
    boolean duplicateName =
        accounts.findAllByLedgerId(ledgerId, true).stream()
            .anyMatch(other ->
                !other.getId().equals(accountId) && other.getName().equals(request.name()));
    if (duplicateName) {
      throw duplicateName();
    }
    boolean hasTransactions = transactions.existsByAccount(ledgerId, accountId);
    boolean currencyChanged = !request.currency().equals(account.getCurrencyCode());
    // 期初余额和信用额度的小数位按（改后的）账户币种核（F-005 的设计 1.4.3 节，BAL-I05）：含期初改成 0 和额度清空的情形，放在任何一行改动之前
    checkAmountScaleAgainstCurrency(
        request.currency(), request.openingBalance(), request.creditLimit());
    if (request.type() != account.getType() || currencyChanged) {
      // 币种要改时核对它是账本启用的币种（FS-ACT-01 输入字段，设计 2.1 节 PUT 的错误码“同上”）；币种没变不查。
      // 有交易时改币种本身就过不去（ACT-R01），让聚合的 ACT_TYPE_OR_CURRENCY_LOCKED 说话（ACT-I31 的口径）
      if (currencyChanged
          && !hasTransactions
          && !ledger.enabledCurrencies().contains(request.currency())) {
        throw currencyNotEnabled();
      }
      account.changeTypeAndCurrency(
          request.type(),
          request.currency(),
          hasTransactions,
          termsFor(
              request.type(),
              request.creditLimit(),
              request.statementDay(),
              request.dueDay(),
              request.minPaymentRatio()),
          now);
    }
    account.updateDetails(
        request.name(),
        request.icon(),
        request.sortOrder(),
        termsFor(
            account.getType(),
            request.creditLimit(),
            request.statementDay(),
            request.dueDay(),
            request.minPaymentRatio()),
        now);
    if (request.openingBalance().compareTo(account.getOpeningBalance().amount()) != 0
        || !request.openingDate().equals(account.getOpeningDate())) {
      changeOpeningChecked(
          account, ledgerId, accountId, request.openingBalance(), request.openingDate(), now);
    }
    try {
      accounts.save(account);
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发把名称改成另一个账户的名称，翻成 ACT_NAME_DUPLICATE（照 create 的写法）
      throw duplicateName();
    }
    return responseOf(
        account,
        hasTransactions,
        transactions.summarizeByAccount(ledgerId, List.of(accountId)).get(accountId),
        ledger);
  }

  /**
   * 账户的详情（ACT-I24、I25）：不在这一账本里的（另一个账本的、不存在的）都是 404，响应里没有数据（设计 2.5 节）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @return 账户
   */
  @Transactional(readOnly = true)
  public AccountResponse get(UUID userId, UUID ledgerId, UUID accountId) {
    ledgerAccess.requireRead(userId, ledgerId);
    Account account = accounts.findById(ledgerId, accountId).orElseThrow(() -> notFound(accountId));
    return responseOf(
        account,
        transactions.existsByAccount(ledgerId, accountId),
        transactions.summarizeByAccount(ledgerId, List.of(accountId)).get(accountId),
        ledgerService.getLedger(ledgerId));
  }

  /**
   * 账户的列表（FS-ACT-03，ACT-I05 到 I07）：{@code totals} 的两项是账本里全部账户（含已归档）的合计， 本位币口径（需求第 44、45
   * 条）——各账户的余额或欠款先折算到本位币 （按本位币的小数位舍入）再相加； 折算不出来的账户不计入合计、名称进 {@code
   * unconvertedAccountNames}（次序照账户列表）。 items 按 {@code includeArchived} 决定含不含已归档的。
   * 顺序是仓储排好的：sortOrder 升序、创建时间升序。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param includeArchived 列表里含不含已归档的账户
   * @return 账户的列表和两项合计
   */
  @Transactional(readOnly = true)
  public AccountListResponse list(UUID userId, UUID ledgerId, boolean includeArchived) {
    ledgerAccess.requireRead(userId, ledgerId);
    LedgerResponse ledger = ledgerService.getLedger(ledgerId);
    Map<String, Integer> decimals = decimalsLookup();
    int baseDecimals = decimalsOf(decimals, ledger.baseCurrency());
    List<Account> all = accounts.findAllByLedgerId(ledgerId, true);
    if (all.isEmpty()) {
      // 空账本的合计是 0.00、未折算名单是空数组
      return new AccountListResponse(
          List.of(), new AccountTotals(zeroOf(baseDecimals), zeroOf(baseDecimals), List.of()));
    }
    List<UUID> allIds = all.stream().map(Account::getId).toList();
    Map<UUID, TransactionSums> sums = transactions.summarizeByAccount(ledgerId, allIds);
    LocalDate today = LedgerDates.today(clock);
    // 同币种的账户共享一次汇率查询（一个列表里同币种只查一次，更正 7）
    Map<String, Optional<ResolvedRate>> rateCache = new HashMap<>();
    List<AccountResponse> items = new ArrayList<>(all.size());
    List<String> unconverted = new ArrayList<>();
    BigDecimal cashTotal = BigDecimal.ZERO;
    BigDecimal creditTotal = BigDecimal.ZERO;
    for (Account account : all) {
      TransactionSums accountSums = sums.get(account.getId());
      BaseConversion conversion =
          convert(
              account,
              convertedAmount(account, accountSums),
              ledger.baseCurrency(),
              baseDecimals,
              today,
              rateCache);
      AccountResponse response =
          AccountResponse.of(
              account,
              transactions.existsByAccount(ledgerId, account.getId()),
              accountSums,
              balances,
              decimals::get,
              baseDecimals,
              conversion == null ? null : conversion.baseBalance(),
              conversion == null ? null : conversion.asOfDate());
      if (conversion == null) {
        // 折不出来的账户不计入合计，名称进未折算名单（次序照账户列表）
        unconverted.add(account.getName());
      } else if (account.isCash()) {
        cashTotal = cashTotal.add(conversion.baseBalance());
      } else {
        creditTotal = creditTotal.add(conversion.baseBalance());
      }
      if (includeArchived || account.isActive()) {
        items.add(response);
      }
    }
    return new AccountListResponse(
        List.copyOf(items),
        new AccountTotals(
            cashTotal.setScale(baseDecimals, RoundingMode.HALF_UP),
            creditTotal.setScale(baseDecimals, RoundingMode.HALF_UP),
            List.copyOf(unconverted)));
  }

  /**
   * 归档（FS-ACT-04，ACT-I42 到 I45）：先锁账户的行再检查（设计 1.5 节）。信用卡的期初欠款不为 0 时聚合抛 {@code
   * ACT_CREDIT_OUTSTANDING}。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param accountId 账户的标识，从路径里取
   */
  @Transactional
  public void archive(UUID userId, UUID ledgerId, UUID accountId) {
    ledgerAccess.requireManageAccount(userId, ledgerId);
    Account account =
        accounts.findByIdForUpdate(ledgerId, accountId).orElseThrow(() -> notFound(accountId));
    account.archive(Instant.now(clock));
    accounts.save(account);
  }

  /**
   * 取消归档（FS-ACT-04 第 5 步，ACT-I46 到 I47）：先锁账户的行。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param accountId 账户的标识，从路径里取
   */
  @Transactional
  public void unarchive(UUID userId, UUID ledgerId, UUID accountId) {
    ledgerAccess.requireManageAccount(userId, ledgerId);
    Account account =
        accounts.findByIdForUpdate(ledgerId, accountId).orElseThrow(() -> notFound(accountId));
    account.unarchive(Instant.now(clock));
    accounts.save(account);
  }

  /**
   * 改期初前的检查（FS-ACT-02 异常第 1 条，ACT-I33、I33a）：聚合的 {@code changeOpening} 抛的异常不带明细，
   * 所以应用服务先自己判断“新的期初日期晚于最早的一笔”—— 是，就查受影响的交易、直接抛带明细的异常； 不是，再调 {@code
   * changeOpening}（它还会拦已归档的账户和晚于今天的日期）。
   */
  private void changeOpeningChecked(
      Account account,
      UUID ledgerId,
      UUID accountId,
      BigDecimal openingBalance,
      LocalDate openingDate,
      Instant now) {
    Optional<LocalDate> earliest = transactions.findEarliestTransactionDate(ledgerId, accountId);
    if (earliest.isPresent() && openingDate.isAfter(earliest.get())) {
      throw openingAfterTransactions(ledgerId, accountId, openingDate);
    }
    account.changeOpening(
        new Money(openingBalance, account.getCurrencyCode()),
        openingDate,
        LedgerDates.today(clock),
        earliest,
        now);
  }

  /**
   * 期初日期晚于已有的交易：明细里每笔受影响的交易一项（日期、金额、分类名，转账写转入账户的名称）， 总 message 写明一共多少笔（ACT-I33、I33a 的形状）。 受影响的 =
   * 交易日期早于新的期初日期的那几笔（挪过去之后它们违反“交易日期不能早于期初日期”）。
   */
  private FundAccountException openingAfterTransactions(
      UUID ledgerId, UUID accountId, LocalDate openingDate) {
    TransactionPage affected =
        transactions.findAffectedByOpeningDate(
            ledgerId, accountId, openingDate, AFFECTED_TRANSACTIONS_LIMIT);
    List<ErrorDetail> details =
        affected.items().stream()
            .map(transaction ->
                new ErrorDetail(
                    "openingDate", "TRANSACTION_AFTER_OPENING", describe(transaction, ledgerId)))
            .toList();
    String message = "期初日期不能晚于已有的交易，一共 " + affected.total() + " 笔";
    if (affected.total() > AFFECTED_TRANSACTIONS_LIMIT) {
      message += "，列出最早的 " + AFFECTED_TRANSACTIONS_LIMIT + " 笔";
    }
    return new FundAccountException(
        FundAccountErrorCode.ACT_OPENING_DATE_AFTER_TRANSACTIONS, message, details);
  }

  /** 一笔受影响的交易的说明：“日期 类型 金额 分类名”，转账的分类名位置写转入账户的名称。 金额按账户币种的小数位显示（设计 2.3 节的例子：“12.50”，决策 12）。 */
  private String describe(Transaction transaction, UUID ledgerId) {
    String subject;
    if (transaction.getType() == TransactionType.TRANSFER) {
      subject =
          transaction
              .getToAccountId()
              .flatMap(toAccountId -> accounts.findById(ledgerId, toAccountId))
              .map(Account::getName)
              .orElse("");
    } else {
      subject =
          transaction
              .getCategoryId()
              .flatMap(categoryId -> categories.findByLedgerIdAndId(ledgerId, categoryId))
              .map(Category::getName)
              .orElse("");
    }
    // 金额的小数位不在 bookkeeping 里写死，按币种字典的规矩显示（决策 12）。记账时小数位已经核过，正常不会舍入；
    // 这里是在拼 422 的错误响应，库里有超位的数据也不能抛异常，所以显式给舍入模式而不是依赖“不需要舍入”
    return transaction.getTransactionDate()
        + " "
        + typeName(transaction.getType())
        + " "
        + transaction
            .getAmount()
            .amount()
            .setScale(
                currencies.decimalsOf(transaction.getAmount().currency()), RoundingMode.HALF_UP)
            .toPlainString()
        + " "
        + subject;
  }

  /** 交易类型的中文（明细的 message 给人看，设计 2.3 节的例子：“支出”）。 */
  private static String typeName(TransactionType type) {
    return switch (type) {
      case INCOME -> "收入";
      case EXPENSE -> "支出";
      case TRANSFER -> "转账";
    };
  }

  /**
   * 从请求的条款字段组成信用卡的条款：类型是信用卡时必填（缺项抛 {@code VALIDATION_FAILED}，明细每个缺的字段一项 REQUIRED， {@code
   * CreditTerms.of} 负责）；其余类型只在带了条款字段时才组成（聚合的 {@code checkTerms} 会按 {@code UNEXPECTED} 拦下）。
   */
  private static CreditTerms termsFor(
      AccountType type,
      BigDecimal creditLimit,
      Integer statementDay,
      Integer dueDay,
      BigDecimal minPaymentRatio) {
    boolean termsPresent =
        creditLimit != null || statementDay != null || dueDay != null || minPaymentRatio != null;
    if (type != AccountType.CREDIT_CARD && !termsPresent) {
      return null;
    }
    return CreditTerms.of(creditLimit, statementDay, dueDay, minPaymentRatio);
  }

  /**
   * 期初余额和信用额度的小数位不超过账户币种的规定（F-005 的设计 1.4.3 节，BAL-I05 的 422 分支）： 额度为空时只核期初。小数位不在 bookkeeping
   * 里写死，按币种字典的规矩（决策 12）。
   */
  private void checkAmountScaleAgainstCurrency(
      String currencyCode, BigDecimal openingBalance, BigDecimal creditLimit) {
    int decimals = currencies.decimalsOf(currencyCode);
    if (openingBalance.scale() > decimals
        || (creditLimit != null && creditLimit.scale() > decimals)) {
      throw amountScaleExceeded();
    }
  }

  /**
   * 带折算的账户响应（F-005 设计 1.4.4 节）：{@code baseBalance} 是余额或欠款折算的本位币金额、 {@code baseBalanceAsOf}
   * 是折算用的日期；折不出来的账户两个字段都是空。 {@code get}、{@code create}、{@code update} 的单账户响应走这里（多一两次查询可以接受）。
   */
  private AccountResponse responseOf(
      Account account, boolean hasTransactions, TransactionSums sums, LedgerResponse ledger) {
    Map<String, Integer> decimals = decimalsLookup();
    int baseDecimals = decimalsOf(decimals, ledger.baseCurrency());
    BaseConversion conversion =
        convert(
            account,
            convertedAmount(account, sums),
            ledger.baseCurrency(),
            baseDecimals,
            LedgerDates.today(clock),
            new HashMap<>());
    return AccountResponse.of(
        account,
        hasTransactions,
        sums,
        balances,
        decimals::get,
        baseDecimals,
        conversion == null ? null : conversion.baseBalance(),
        conversion == null ? null : conversion.asOfDate());
  }

  /** 折算的金额：现金账户是余额（BR-06），信用卡是欠款（BR-07——页面上它旁边显示的“余额”就是欠款）。 */
  private BigDecimal convertedAmount(Account account, TransactionSums sums) {
    return account.isCash()
        ? balances.cashBalance(account, sums)
        : balances.outstanding(account, sums);
  }

  /**
   * 单个金额折算到本位币（更正 7；GR-16）：按账户币种缓存一次查到的汇率（同币种等于本位币时 {@code rateToBase} 自己返回 1 不查表）； 折算 = amount ×
   * rate，按本位币的小数位 {@code HALF_UP}（{@code Money.multiply} 的口径，决策 09）。 折不出（这个币种到本位币一条汇率都没有）返回 {@code
   * null}。
   */
  private BaseConversion convert(
      Account account,
      BigDecimal amount,
      String baseCurrency,
      int baseCurrencyDecimals,
      LocalDate today,
      Map<String, Optional<ResolvedRate>> rateCache) {
    Optional<ResolvedRate> resolved =
        rateCache.computeIfAbsent(
            account.getCurrencyCode(), code -> exchangeRates.rateToBase(code, baseCurrency, today));
    return resolved
        .map(rate ->
            new BaseConversion(
                new Money(amount, account.getCurrencyCode())
                    .multiply(rate.rate(), baseCurrencyDecimals, RoundingMode.HALF_UP)
                    .amount(),
                rate.asOfDate()))
        .orElse(null);
  }

  /** 折算的结果（更正 7）：本位币金额和折算用的日期。 */
  private record BaseConversion(BigDecimal baseBalance, LocalDate asOfDate) {}

  /** 币种字典一次读出、拼成小数位的表（更正 7）：{@code decimalsOf} 每调一次查一次库，列表里用它省查询。 */
  private Map<String, Integer> decimalsLookup() {
    return currencies.listAll().stream()
        .collect(Collectors.toMap(CurrencyResponse::code, CurrencyResponse::decimals));
  }

  /** 小数位的表里取一个币种：字典由迁移预置，查不到是装配或数据的问题（照 {@code CurrencyQueryService.decimalsOf} 的口径）。 */
  private static int decimalsOf(Map<String, Integer> decimals, String code) {
    Integer value = decimals.get(code);
    if (value == null) {
      throw new IllegalStateException("币种不在字典里：" + code);
    }
    return value;
  }

  /** 合计的零值：按本位币的小数位（空账本的合计是 0.00）。 */
  private static BigDecimal zeroOf(int scale) {
    return BigDecimal.ZERO.setScale(scale);
  }

  /** 名称重复的异常（FS-ACT-01 异常第 1 条）。 */
  private static FundAccountException duplicateName() {
    return new FundAccountException(FundAccountErrorCode.ACT_NAME_DUPLICATE, "这个名称已经有账户在用了");
  }

  /** 金额的小数位超过了币种的规定（F-005 的设计 1.4.3 节）。 */
  private static FundAccountException amountScaleExceeded() {
    return new FundAccountException(
        FundAccountErrorCode.ACT_AMOUNT_SCALE_EXCEEDED, "金额的小数位超过了币种的规定");
  }

  /** 币种不在账本启用的列表里（FS-ACT-01 输入字段“币种”）。 */
  private static FundAccountException currencyNotEnabled() {
    return new FundAccountException(FundAccountErrorCode.ACT_CURRENCY_NOT_ENABLED, "账本还没有启用这个币种");
  }

  /** 账户不在路径里的账本：404，响应里没有任何数据（设计 2.5 节）。 */
  private static DomainException notFound(UUID accountId) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, "账户不存在：" + accountId);
  }

  /** 没有交易的账户的合计（刚建好的账户用，省一次查询）。 */
  private static TransactionSums zeroSums(UUID accountId) {
    return new TransactionSums(
        accountId, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
  }
}
