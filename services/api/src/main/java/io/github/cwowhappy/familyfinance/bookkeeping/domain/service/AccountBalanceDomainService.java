package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * 余额和信用卡额度的计算（BR-06、BR-07；FS-ACT-03 处理逻辑第 1、2、4 步）。纯函数，不依赖 Spring， 由 config/DomainConfig 装配成
 * bean（全局约束的分层一节）。
 *
 * <p>余额不落库（决策 02）：交易的合计由 {@code TransactionRepository.summarizeByAccount} 一次查询算出传入，
 * 这里只做加法。合计的是原币金额，余额按账户的币种各自计算 （BR-06）；本位币的折算由应用层做（GR-16），不在这里。 余额可以为负（FS-ACT-03
 * 异常与边界：标红提示，不阻止），可用额度可以为负（超限），都不抛异常。
 */
public final class AccountBalanceDomainService {

  /**
   * 现金账户的余额（BR-06；FS-ACT-03 处理逻辑第 1 步）：期初余额 + 收入 − 支出 − 转出 + 转入。 余额调整（规格里的项）到对应功能进来时再加。
   *
   * @param account 要算的账户，期初余额从它取
   * @param sums 这个账户上四类交易的合计（不含已删除的）
   * @return 余额，可以为负
   */
  public BigDecimal cashBalance(Account account, TransactionSums sums) {
    Objects.requireNonNull(account, "账户不能为空");
    Objects.requireNonNull(sums, "交易的合计不能为空");
    return account
        .getOpeningBalance()
        .amount()
        .add(sums.income())
        .subtract(sums.expense())
        .subtract(sums.transferOut())
        .add(sums.transferIn());
  }

  /**
   * 信用账户的欠款（BR-07；FS-ACT-03 处理逻辑第 2 步）：期初欠款。信用消费、退款、还款让欠款变化的项到 M2 才有，所以 {@code sums} 暂时用不上——参数留着，M2
   * 加项时不再改签名。
   *
   * @param account 要算的账户，期初欠款就是它的期初余额
   * @param sums 这个账户上四类交易的合计，本 feature 里不影响欠款
   * @return 欠款，多缴时为负
   */
  public BigDecimal outstanding(Account account, TransactionSums sums) {
    Objects.requireNonNull(account, "账户不能为空");
    Objects.requireNonNull(sums, "交易的合计不能为空");
    return account.getOpeningBalance().amount();
  }

  /**
   * 已用额度（FS-ACT-03 处理逻辑第 4 步）：等于欠款，最低为 0——多缴（欠款为负）不算已用。
   *
   * @param terms 信用卡的条款（这里只用来表明是哪张卡；已用额度本身不依赖条款）
   * @param outstanding 欠款，多缴时为负
   * @return 已用额度，不小于 0
   */
  public BigDecimal usedCredit(CreditTerms terms, BigDecimal outstanding) {
    Objects.requireNonNull(terms, "信用卡的条款不能为空");
    Objects.requireNonNull(outstanding, "欠款不能为空");
    return outstanding.max(BigDecimal.ZERO);
  }

  /**
   * 可用额度（FS-ACT-03 处理逻辑第 4 步）：额度 − 欠款。负数表示超限（异常与边界：提示已超限）。
   *
   * @param terms 信用卡的条款，额度从它取
   * @param outstanding 欠款，多缴时为负
   * @return 可用额度，超限时为负
   */
  public BigDecimal availableCredit(CreditTerms terms, BigDecimal outstanding) {
    Objects.requireNonNull(terms, "信用卡的条款不能为空");
    Objects.requireNonNull(outstanding, "欠款不能为空");
    return terms.creditLimit().subtract(outstanding);
  }
}
