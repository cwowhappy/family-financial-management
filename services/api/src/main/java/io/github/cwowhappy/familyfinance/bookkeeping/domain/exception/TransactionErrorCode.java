package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * bookkeeping 模块交易业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.3 节，每条对应规格里的一处“异常与边界”。 {@code TXN_SAME_ACCOUNT}、{@code TXN_TYPE_IMMUTABLE} 由
 * Transaction 聚合抛出， {@code TXN_MEMBER_PROFILE_NOT_USABLE} 由 TransactionService 抛出（成员档案的规则，F-004 设计
 * 1.5 节）， {@code TXN_EXCHANGE_RATE_REQUIRED} 由 TransactionService 抛出（取不到自动汇率、用户也没给手动，F-005 设计 1.4.2
 * 节）， 其余由 TransactionPolicyDomainService 抛出（跨聚合的检查，设计 1.3 节；F-005 起跨币种合法， “转账的两个账户币种不一样”的
 * TXN_CURRENCY_MISMATCH 随之删除）。
 */
public enum TransactionErrorCode implements ErrorCode {
  /** 要选本账本里状态正常的现金账户（FS-TXN-01 第 1 步、异常第 3 条；FS-TXN-03 异常第 3 条）。 */
  TXN_ACCOUNT_NOT_USABLE("TXN_ACCOUNT_NOT_USABLE"),

  /** 分类和交易的类型对不上，或者已经隐藏了（TXN-R02；FS-TXN-01 输入字段“分类”）。 */
  TXN_CATEGORY_NOT_USABLE("TXN_CATEGORY_NOT_USABLE"),

  /** 要选本家庭的、状态正常的成员档案（BR-08；F-004 设计 2.4 节；编辑带原来的已归档档案放行）。 */
  TXN_MEMBER_PROFILE_NOT_USABLE("TXN_MEMBER_PROFILE_NOT_USABLE"),

  /** 转出和转入不能是同一个账户（FS-TXN-03 异常第 1 条）。 */
  TXN_SAME_ACCOUNT("TXN_SAME_ACCOUNT"),

  /** 金额的小数位超过了币种的规定（FS-TXN-01 输入字段“金额”；F-005 起按行的币种各自核）。 */
  TXN_AMOUNT_SCALE_EXCEEDED("TXN_AMOUNT_SCALE_EXCEEDED"),

  /** 取不到这个日期的汇率、用户也没给手动（需求 19、37；F-005 设计 1.4.2、1.4.5 节）。 */
  TXN_EXCHANGE_RATE_REQUIRED("TXN_EXCHANGE_RATE_REQUIRED"),

  /** 手动汇率不是正数或超过 6 位小数（需求 40；F-005 设计 2.4 节——接口层 {@code @Digits} 先拦 7 位小数的，这里兜 0 和负数）。 */
  TXN_EXCHANGE_RATE_INVALID("TXN_EXCHANGE_RATE_INVALID"),

  /** 汇兑损益行不能单独修改或删除（需求 34；F-005 设计 1.4.5 节，随跨币种转账的任务启用）。 */
  TXN_FX_NOT_EDITABLE("TXN_FX_NOT_EDITABLE"),

  /** 交易日期不能晚于今天（TXN-R01）。 */
  TXN_DATE_AFTER_TODAY("TXN_DATE_AFTER_TODAY"),

  /** 交易日期不能早于账户的期初日期（TXN-R01；FS-ACT-02 第 3 步）。 */
  TXN_DATE_BEFORE_OPENING("TXN_DATE_BEFORE_OPENING"),

  /** 交易的类型不能修改（TXN-R03）。 */
  TXN_TYPE_IMMUTABLE("TXN_TYPE_IMMUTABLE");

  private final String code;

  TransactionErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
