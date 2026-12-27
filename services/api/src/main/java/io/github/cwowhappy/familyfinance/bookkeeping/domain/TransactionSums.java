package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * 一个资金账户上四类交易的合计（决策 02，设计 1.3 节）：收入、支出、转出、转入，由 {@code TransactionRepository.summarizeByAccount}
 * 一次查询算出， 余额再由 AccountBalanceDomainService 照 BR-06、BR-07 拼。
 *
 * <p>合计的是原币金额 {@code amount}，不是本位币金额——余额按账户的币种各自计算（BR-06）。没有交易的四项都是 0。
 */
public record TransactionSums(
    UUID accountId,
    BigDecimal income,
    BigDecimal expense,
    BigDecimal transferOut,
    BigDecimal transferIn) {

  public TransactionSums {
    Objects.requireNonNull(accountId, "账户的标识不能为空");
    Objects.requireNonNull(income, "收入的合计不能为空");
    Objects.requireNonNull(expense, "支出的合计不能为空");
    Objects.requireNonNull(transferOut, "转出的合计不能为空");
    Objects.requireNonNull(transferIn, "转入的合计不能为空");
  }
}
