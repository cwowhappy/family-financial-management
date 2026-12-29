package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountSnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategorySnapshot;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 交易的跨聚合检查（设计 1.3 节的规则表）：账户和分类的快照是否可用、币种和小数位、日期对“今天”和期初日期。 纯函数，不依赖 Spring，由 config/DomainConfig 装配成
 * bean（全局约束的分层一节）。
 *
 * <p>两个入口（设计 1.3 节）：新建用 {@link #checkForRecord}，所有引用都要能用；编辑用 {@link #checkForChange}，
 * 只有和改动前比改动了的账户或分类才查“能不能用”（状态、账户的类型、分类的类型和标记）， 没改动的引用只查账本归属和期初日期——交易记下之后账户被归档、分类被隐藏，
 * 这一笔的金额、日期、备注仍然可以改（FS-TXN-06 处理逻辑第 1 步）。 收入支出时转入账户传 {@code null}、分类非空，转账时相反。
 *
 * <p>币种的小数位由应用服务从 currency 模块取了传入（决策 12），领域服务自己不查库；“今天”由调用方按账本的时区算好传入（GR-26， {@code
 * LedgerDates.today}）。
 */
public class TransactionPolicyDomainService {

  /**
   * 新建的检查（FS-TXN-01 第 1 步、异常第 3 条；FS-TXN-03 异常第 3 条；TXN-R01、TXN-R02）： 所有引用都要能用，规则的清单见类的注释。
   *
   * @param transaction 组装好的交易
   * @param account 引用的资金账户（转账是转出账户）的快照
   * @param toAccount 转入账户的快照，收入支出传 {@code null}
   * @param category 引用的分类的快照，转账传 {@code null}
   * @param transactionCurrencyDecimals 交易币种允许的小数位（决策 12；收入支出按它核金额）
   * @param accountCurrencyDecimals 资金账户（转账是转出账户）币种允许的小数位（实扣金额按它核）
   * @param toAccountCurrencyDecimals 转入账户币种允许的小数位（转账的转入金额按它核；没有转入账户的行调用方传和 {@code
   *     accountCurrencyDecimals} 一样的值，方法里不看它）
   * @param today 账本时区的“今天”（GR-26）
   */
  public void checkForRecord(
      Transaction transaction,
      AccountSnapshot account,
      AccountSnapshot toAccount,
      CategorySnapshot category,
      int transactionCurrencyDecimals,
      int accountCurrencyDecimals,
      int toAccountCurrencyDecimals,
      LocalDate today) {
    Objects.requireNonNull(transaction, "交易不能为空");
    Objects.requireNonNull(account, "资金账户的快照不能为空");
    Objects.requireNonNull(today, "今天的日期不能为空");
    checkReferences(
        transaction,
        account,
        toAccount,
        category,
        transactionCurrencyDecimals,
        accountCurrencyDecimals,
        toAccountCurrencyDecimals,
        today,
        true,
        true,
        true);
  }

  /**
   * 编辑的检查（FS-TXN-06 处理逻辑第 1 步；TXN-I46a）：只有和 {@code before} 比改动了的账户或分类才查“能不能用”， 没改动的引用只查账本归属和期初日期。
   *
   * @param transaction 改动后的交易
   * @param before 改动前的交易
   * @param account 改动后引用的资金账户（转账是转出账户）的快照
   * @param toAccount 改动后引用的转入账户的快照，收入支出传 {@code null}
   * @param category 改动后引用的分类的快照，转账传 {@code null}
   * @param transactionCurrencyDecimals 交易币种允许的小数位（决策 12；收入支出按它核金额）
   * @param accountCurrencyDecimals 资金账户（转账是转出账户）币种允许的小数位（实扣金额按它核）
   * @param toAccountCurrencyDecimals 转入账户币种允许的小数位（没有转入账户的行调用方传和 {@code accountCurrencyDecimals}
   *     一样的值）
   * @param today 账本时区的“今天”（GR-26）
   */
  public void checkForChange(
      Transaction transaction,
      Transaction before,
      AccountSnapshot account,
      AccountSnapshot toAccount,
      CategorySnapshot category,
      int transactionCurrencyDecimals,
      int accountCurrencyDecimals,
      int toAccountCurrencyDecimals,
      LocalDate today) {
    Objects.requireNonNull(transaction, "交易不能为空");
    Objects.requireNonNull(before, "改动前的交易不能为空");
    Objects.requireNonNull(account, "资金账户的快照不能为空");
    Objects.requireNonNull(today, "今天的日期不能为空");
    checkReferences(
        transaction,
        account,
        toAccount,
        category,
        transactionCurrencyDecimals,
        accountCurrencyDecimals,
        toAccountCurrencyDecimals,
        today,
        !transaction.getAccountId().equals(before.getAccountId()),
        !Objects.equals(
            transaction.getToAccountId().orElse(null), before.getToAccountId().orElse(null)),
        !Objects.equals(
            transaction.getCategoryId().orElse(null), before.getCategoryId().orElse(null)));
  }

  /** 规则的清单（设计 1.3 节的表）：账户、转入账户、分类、金额的小数位按币种、日期对“今天”、日期对期初日期。 */
  private static void checkReferences(
      Transaction transaction,
      AccountSnapshot account,
      AccountSnapshot toAccount,
      CategorySnapshot category,
      int transactionCurrencyDecimals,
      int accountCurrencyDecimals,
      int toAccountCurrencyDecimals,
      LocalDate today,
      boolean checkAccountUsable,
      boolean checkToAccountUsable,
      boolean checkCategoryUsable) {
    checkSnapshotsMatchReferences(transaction, toAccount, category);
    checkExchangeRate(transaction);
    checkAccount(transaction, account, checkAccountUsable);
    if (toAccount != null) {
      checkAccount(transaction, toAccount, checkToAccountUsable);
    }
    if (category != null) {
      checkCategory(transaction, category, checkCategoryUsable);
    }
    checkAmountScale(
        transaction,
        toAccount,
        transactionCurrencyDecimals,
        accountCurrencyDecimals,
        toAccountCurrencyDecimals);
    checkDate(transaction, today);
    checkOpeningDate(transaction, account, toAccount);
  }

  /**
   * 快照和交易的引用要对得上（评审后的修复）：交易带着转入账户而快照是 null、带着分类而快照是 null， 这个引用的检查会被静默跳过；反过来快照传多了，检查对象也不是交易所引用的。
   * 两种都是调用方的程序错误（应用服务按交易的类型取快照），抛 {@code NullPointerException}， 不静默放行——checkForRecord 和
   * checkForChange 都经过这里。
   */
  private static void checkSnapshotsMatchReferences(
      Transaction transaction, AccountSnapshot toAccount, CategorySnapshot category) {
    if (transaction.getToAccountId().isPresent() && toAccount == null) {
      throw new NullPointerException("转入账户的快照不能为空");
    }
    if (!transaction.getToAccountId().isPresent() && toAccount != null) {
      throw new NullPointerException("交易没有转入账户，转入账户的快照必须是空");
    }
    if (transaction.getCategoryId().isPresent() && category == null) {
      throw new NullPointerException("分类的快照不能为空");
    }
    if (!transaction.getCategoryId().isPresent() && category != null) {
      throw new NullPointerException("交易没有分类，分类的快照必须是空");
    }
  }

  /**
   * 汇率的领域兜底（需求 40；F-005 设计 2.4 节）：手动汇率必须是正数、削掉尾零后最多 6 位小数， 超了抛 {@code TXN_EXCHANGE_RATE_INVALID}——
   * 接口层的 {@code @Digits(fraction = 6)} 先拦 7 位小数的，0 和负数走到这里（FX-I07 的前两行）。 转账行的 {@code
   * conversionRate}、{@code toExchangeRate} 同样核（它们由聚合保证非空）。 收入支出行的 {@code exchangeRate} 非空（列 NOT
   * NULL）。
   */
  private static void checkExchangeRate(Transaction transaction) {
    checkRate(transaction.getExchangeRate());
    if (transaction.getType() == TransactionType.TRANSFER) {
      checkRate(transaction.getConversionRate().orElseThrow());
      checkRate(transaction.getToExchangeRate().orElseThrow());
    }
  }

  /** 一条汇率：大于 0、削掉尾零后最多 6 位小数（需求 40）；错因不区分，都是同一个码。 */
  private static void checkRate(BigDecimal rate) {
    if (rate.signum() <= 0 || rate.stripTrailingZeros().scale() > 6) {
      throw new TransactionException(
          TransactionErrorCode.TXN_EXCHANGE_RATE_INVALID, "汇率必须是正数，最多 6 位小数");
    }
  }

  /** 资金账户必须是本账本里状态正常的现金账户（FS-TXN-01 第 1 步、异常第 3 条）；错因不区分，都是同一个码。 */
  private static void checkAccount(
      Transaction transaction, AccountSnapshot account, boolean checkUsable) {
    if (!account.ledgerId().equals(transaction.getLedgerId())) {
      throw new TransactionException(
          TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE, "要选本账本里状态正常的现金账户");
    }
    if (checkUsable
        && (account.status() != AccountStatus.ACTIVE
            || account.type() == AccountType.CREDIT_CARD)) {
      throw new TransactionException(
          TransactionErrorCode.TXN_ACCOUNT_NOT_USABLE, "要选本账本里状态正常的现金账户");
    }
  }

  /** 分类必须是本账本的、没有隐藏的，类型和交易的类型一致（TXN-R02；FS-TXN-01 输入字段“分类”）； 错因不区分，都是同一个码。 */
  private static void checkCategory(
      Transaction transaction, CategorySnapshot category, boolean checkUsable) {
    if (!category.ledgerId().equals(transaction.getLedgerId())) {
      throw new TransactionException(
          TransactionErrorCode.TXN_CATEGORY_NOT_USABLE, "分类和交易的类型对不上，或者已经隐藏了");
    }
    CategoryType expectedType =
        transaction.getType() == TransactionType.INCOME
            ? CategoryType.INCOME
            : CategoryType.EXPENSE;
    if (checkUsable
        && (category.status() != CategoryStatus.ACTIVE || category.type() != expectedType)) {
      throw new TransactionException(
          TransactionErrorCode.TXN_CATEGORY_NOT_USABLE, "分类和交易的类型对不上，或者已经隐藏了");
    }
  }

  /**
   * 金额的小数位按币种核（FS-TXN-01 输入字段“金额”；F-005 的设计 1.4.3 节，FX-U03）： 收入支出行按交易币种核 {@code amount}、
   * 实扣金额非空时再按账户币种核它；转账行按转出账户的币种核 {@code amount}、 按转入账户的币种核 {@code
   * toAmount}。“交易币种必须等于账户币种”的旧限制随外币消费合法（F-005）删掉， 同币种的行走原来的路径、行为不变。
   */
  private static void checkAmountScale(
      Transaction transaction,
      AccountSnapshot toAccount,
      int transactionCurrencyDecimals,
      int accountCurrencyDecimals,
      int toAccountCurrencyDecimals) {
    if (transaction.getType() == TransactionType.TRANSFER) {
      boolean overScale =
          transaction.getAmount().amount().scale() > accountCurrencyDecimals
              || transaction
                  .getToAmount()
                  .map(amount -> amount.scale() > toAccountCurrencyDecimals)
                  .orElse(false);
      if (overScale) {
        throw new TransactionException(
            TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED, "金额的小数位超过了币种的规定");
      }
      return;
    }
    if (transaction.getAmount().amount().scale() > transactionCurrencyDecimals) {
      throw new TransactionException(
          TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED, "金额的小数位超过了币种的规定");
    }
    if (transaction
        .getSettledAmount()
        .map(settled -> settled.scale() > accountCurrencyDecimals)
        .orElse(false)) {
      throw new TransactionException(
          TransactionErrorCode.TXN_AMOUNT_SCALE_EXCEEDED, "金额的小数位超过了币种的规定");
    }
  }

  /** 交易日期不晚于今天（TXN-R01；账本时区的“今天”由调用方算好传入）。 */
  private static void checkDate(Transaction transaction, LocalDate today) {
    if (transaction.getTransactionDate().isAfter(today)) {
      throw new TransactionException(TransactionErrorCode.TXN_DATE_AFTER_TODAY, "交易日期不能晚于今天");
    }
  }

  /** 交易日期不早于资金账户的期初日期，转账是两个账户都查（TXN-R01；FS-ACT-02 第 3 步）。 */
  private static void checkOpeningDate(
      Transaction transaction, AccountSnapshot account, AccountSnapshot toAccount) {
    if (transaction.getTransactionDate().isBefore(account.openingDate())) {
      throw new TransactionException(
          TransactionErrorCode.TXN_DATE_BEFORE_OPENING, "交易日期不能早于账户的期初日期");
    }
    if (toAccount != null && transaction.getTransactionDate().isBefore(toAccount.openingDate())) {
      throw new TransactionException(
          TransactionErrorCode.TXN_DATE_BEFORE_OPENING, "交易日期不能早于账户的期初日期");
    }
  }
}
