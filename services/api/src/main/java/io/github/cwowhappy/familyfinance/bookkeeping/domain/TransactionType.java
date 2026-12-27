package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/** 交易的类型（规格 02 §2.1：收入、支出、转账；信用消费和信用消费退款随 M2 加取值，决策 01）。 接口上的值用大写，和枚举名一致。 */
public enum TransactionType {

  /** 收入。 */
  INCOME,

  /** 支出。 */
  EXPENSE,

  /** 现金账户之间的转账（FS-TXN-03），不计收支。 */
  TRANSFER
}
