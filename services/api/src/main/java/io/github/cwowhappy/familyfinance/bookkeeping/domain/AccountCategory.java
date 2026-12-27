package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 资金账户的类别（FS-ACT-01 处理逻辑第 2 步）：由类型算出，不落库（设计 1.2 节）。
 *
 * <p>现金账户算余额（BR-06），信用账户算欠款和额度（BR-07），余额的计算在 {@code AccountBalanceDomainService}（计划 Task 3）。
 */
public enum AccountCategory {
  /** 现金账户：现金、储蓄卡、第三方支付、储值账户。 */
  CASH,
  /** 信用账户：信用卡。 */
  CREDIT
}
