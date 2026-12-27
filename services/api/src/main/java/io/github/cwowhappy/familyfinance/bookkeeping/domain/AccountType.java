package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 资金账户的类型（FS-ACT-01 输入字段）。接口上的值用大写加下划线，和枚举名一致（设计 1.2 节）。
 *
 * <p>类型决定账户的类别（{@link AccountCategory}）：信用卡是信用账户，其余都是现金账户。
 */
public enum AccountType {
  /** 现金。 */
  CASH,
  /** 储蓄卡。 */
  DEBIT_CARD,
  /** 第三方支付。 */
  THIRD_PARTY,
  /** 储值账户。 */
  STORED_VALUE,
  /** 信用卡。 */
  CREDIT_CARD
}
