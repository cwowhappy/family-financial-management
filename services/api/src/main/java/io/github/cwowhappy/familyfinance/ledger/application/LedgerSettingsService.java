package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.account.application.AuditLogService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateRefreshService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.ChangeLedgerSettingsRequest;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrencyUsage;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerSettingsException;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.SetErrorCode;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账本设置的应用服务（F-005 设计 1.3 节的四步编排）：判权限 → 核字典与本位币、核在用 → 事务里锁行、改聚合、保存、审计 →
 * 事务提交后补拉新启用的币种对本位币的汇率（尽力而为，失败只记日志）。 改启用的币种的规则本体在 {@link Ledger#changeSettings}（本位币必须在清单里由聚合兜底）。
 *
 * <p><strong>不标 {@code @Transactional}，事务的边界用 {@link TransactionTemplate} 划</strong>（更正 2）： 编排的第 4
 * 步“补拉汇率”要在事务提交之后出网（出网不在事务里， 代码规范 3.8 第 4 条）， {@code @Transactional} 的公开方法把出网也圈进了事务； {@code
 * TransactionSynchronization.afterCommit} 的回调里跑的数据库操作会“参与”已经提交的事务、 写进去的不提交，所以也不用它。
 * 在用的检查在锁外做是可以接受的（设计 1.6 节写明的竞争窗口），但改前的清单用于审计时必须取锁住之后的—— 同一账本的两次设置改动被账本行的排它锁串行化，锁住之后重读到的 {@code
 * before} 才是审计的“改前”。
 */
@Service
public class LedgerSettingsService {

  private static final Logger log = LoggerFactory.getLogger(LedgerSettingsService.class);

  /** 补拉的区间长度：今天 − 3 天到今天，和每日任务一样（更正 8；决策 02）。 */
  static final int LOOK_BACK_DAYS = 3;

  private final LedgerAccessService ledgerAccess;

  private final LedgerRepository ledgers;

  private final CurrencyQueryService currencies;

  private final CurrencyUsageQuery currencyUsages;

  private final ExchangeRateRefreshService rates;

  private final AuditLogService auditLogs;

  private final TransactionTemplate transactions;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public LedgerSettingsService(
      LedgerAccessService ledgerAccess,
      LedgerRepository ledgers,
      CurrencyQueryService currencies,
      CurrencyUsageQuery currencyUsages,
      ExchangeRateRefreshService rates,
      AuditLogService auditLogs,
      TransactionTemplate transactions,
      Clock clock) {
    this.ledgerAccess = ledgerAccess;
    this.ledgers = ledgers;
    this.currencies = currencies;
    this.currencyUsages = currencyUsages;
    this.rates = rates;
    this.auditLogs = auditLogs;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * 改账本设置（设计 1.3 节的编排，次序即更正 4 定的检查次序）：请求里没有本位币（M1 固定人民币，需求第 46 条）。
   *
   * <ol>
   *   <li>判权限（个人账本所有者、家庭账本管理员，{@code MANAGE_LEDGER_SETTINGS}）；
   *   <li>核字典（字典里没有的 {@code SET_CURRENCY_NOT_FOUND}）、核本位币在清单里（缺了 {@code
   *       SET_BASE_CURRENCY_NOT_ENABLED}， 先于在用的检查——聚合的那一道照旧留着兜底）、核要停用的币种没有账户在用（在用的 {@code
   *       SET_CURRENCY_IN_USE}、明细带账户名）；
   *   <li>事务里 {@code findForUpdate} 锁账本的行、聚合 {@code changeSettings}、保存、审计 {@code
   *       LEDGER_SETTINGS_CHANGED}；
   *   <li>事务提交后对每个新启用的币种补拉它对本位币的汇率，失败只记 WARN 继续（设计 5.5 节），方法不向调用方抛。
   * </ol>
   *
   * @param userId 当前的用户
   * @param ledgerId 账本的标识
   * @param request 请求（只有启用的币种，整体替换）
   * @param client 客户端的信息（审计的地址）
   * @return 保存后的账本
   */
  public LedgerResponse changeSettings(
      UUID userId, UUID ledgerId, ChangeLedgerSettingsRequest request, ClientInfo client) {
    // 第 1 步：权限（它自己是只读事务）
    ledgerAccess.requireManageLedgerSettings(userId, ledgerId);
    // 请求里的清单规范化：重复的代码去重、次序不限（响应的输出排序在 LedgerResponse.of 钉）
    Set<String> requested = new LinkedHashSet<>(request.enabledCurrencies());
    checkCodeFormat(requested);
    Instant now = Instant.now(clock);
    // 只是为了读本位币和改前的清单（锁之前读到的 before 只用于算“要停用的”，审计的 before 在锁里重取）
    Ledger ledger = ledgers.findById(ledgerId).orElseThrow(() -> ledgerMissing(ledgerId));
    // 第 2 步的三道检查，次序：字典 → 本位币在清单里 → 没有账户在用（更正 4）
    checkInDictionary(requested);
    checkBaseCurrencyEnabled(ledger.getBaseCurrency(), requested);
    checkNotInUse(ledgerId, toDisable(ledger.getEnabledCurrencies(), requested));
    // 第 3 步：事务里锁行、改聚合、保存、审计
    Set<String> newlyEnabled = new LinkedHashSet<>();
    Ledger saved =
        transactions.execute(status -> {
          Ledger locked =
              ledgers.findForUpdate(ledgerId).orElseThrow(() -> ledgerMissing(ledgerId));
          Set<String> before = locked.getEnabledCurrencies();
          locked.changeSettings(requested, now);
          Ledger result = ledgers.save(locked);
          auditLogs.recordLedgerSettingsChanged(userId, ledgerId, before, requested, client, now);
          // 新启用的 = 请求里有而改前没有的（锁里算，事务提交后为它补拉）
          requested.stream().filter(code -> !before.contains(code)).forEach(newlyEnabled::add);
          return result;
        });
    // 第 4 步：事务提交后补拉（出网不在事务里），尽力而为
    refreshRates(ledgerId, ledger.getBaseCurrency(), newlyEnabled);
    return LedgerResponse.of(saved);
  }

  /**
   * 币种代码的格式（SET-I04 第二行）：每个代码都是 3 位大写的 ISO 4217 代码。 这道检查在应用服务里而不在请求对象上——容器元素的 Bean Validation 约束被
   * Spring 报成带下标的字段（{@code enabledCurrencies[1]}）， 而明细的落位要的是不带下标的 {@code
   * enabledCurrencies}（统一错误响应的映射在 {@code shared}，这次不动，见 {@code ChangeLedgerSettingsRequest} 的说明）。
   */
  private static void checkCodeFormat(Set<String> requested) {
    List<String> malformed = requested.stream().filter(code -> !code.matches("[A-Z]{3}")).toList();
    if (!malformed.isEmpty()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "币种必须是 3 位大写的 ISO 4217 代码",
          List.of(
              new ErrorDetail("enabledCurrencies", "INVALID_FORMAT", "币种必须是 3 位大写的 ISO 4217 代码")));
    }
  }

  /** 字典里核不到的币种（更正 3）：用 {@code listAll()} 核，不在其中的抛 {@code SET_CURRENCY_NOT_FOUND}。 */
  private void checkInDictionary(Set<String> requested) {
    Set<String> known =
        currencies.listAll().stream().map(currency -> currency.code()).collect(Collectors.toSet());
    for (String code : requested) {
      if (!known.contains(code)) {
        throw new LedgerSettingsException(SetErrorCode.SET_CURRENCY_NOT_FOUND, "启用的币种必须是系统预置清单里的");
      }
    }
  }

  /** 本位币必须在启用的币种里（先于在用的检查，更正 4；聚合的 {@code changeSettings} 里同一道照旧留着兜底）。 */
  private static void checkBaseCurrencyEnabled(String baseCurrency, Set<String> requested) {
    if (!requested.contains(baseCurrency)) {
      throw new LedgerSettingsException(SetErrorCode.SET_BASE_CURRENCY_NOT_ENABLED, "本位币必须在启用的币种里");
    }
  }

  /** 要停用的币种不能有账户在用（含已归档的，需求第 10 条）：在用的每个币种一条明细，带在用的账户名。 */
  private void checkNotInUse(UUID ledgerId, Set<String> toDisable) {
    if (toDisable.isEmpty()) {
      return;
    }
    List<CurrencyUsage> usages = currencyUsages.usagesBy(ledgerId, toDisable);
    if (usages.isEmpty()) {
      return;
    }
    List<ErrorDetail> details =
        usages.stream()
            .map(usage ->
                new ErrorDetail(
                    "enabledCurrencies",
                    "IN_USE",
                    usage.currencyCode() + " 被这些账户在用：" + String.join("、", usage.accountNames())))
            .toList();
    throw new LedgerSettingsException(SetErrorCode.SET_CURRENCY_IN_USE, "有账户在用的币种不能停用", details);
  }

  /** 改前有而请求里没有的：要停用的币种。 */
  private static Set<String> toDisable(Set<String> before, Set<String> requested) {
    return before.stream()
        .filter(code -> !requested.contains(code))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /**
   * 事务提交后的补拉（设计 1.3 节第 4 步、5.5 节）：对每个新启用的币种 X 调 {@code refresh(今天 − 3, 今天, X, [本位币])}，
   * 和每日任务一样的区间、“今天”按 {@code Asia/Shanghai} 算。一个币种失败只记 WARN（带账本、币种对和异常对象）继续下一个，
   * 方法不向调用方抛；没有新启用的币种时不发任何请求（连调都不调）。
   */
  private void refreshRates(UUID ledgerId, String baseCurrency, Set<String> newlyEnabled) {
    if (newlyEnabled.isEmpty()) {
      return;
    }
    LocalDate today = BusinessDates.today(clock);
    for (String code : newlyEnabled) {
      try {
        rates.refresh(today.minusDays(LOOK_BACK_DAYS), today, code, List.of(baseCurrency));
      } catch (RuntimeException e) {
        // 带账本、币种对和异常对象记 WARN（设计 5.5 节）：取不到的走表单的手动汇率路径，每日任务下一轮补上
        log.warn("账本 {} 启用币种 {} 后补拉它对 {} 的汇率失败", ledgerId, code, baseCurrency, e);
      }
    }
  }

  /** 账本不存在按预料之外的错误处理：权限判定刚过、账本一定在，取不到是数据出了问题。 */
  private static IllegalStateException ledgerMissing(UUID ledgerId) {
    return new IllegalStateException("账本不存在：" + ledgerId);
  }
}
