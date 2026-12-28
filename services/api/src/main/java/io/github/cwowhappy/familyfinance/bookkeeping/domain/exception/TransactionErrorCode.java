package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * bookkeeping 模块交易业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.3 节，每条对应规格里的一处“异常与边界”。 {@code TXN_SAME_ACCOUNT}、{@code TXN_TYPE_IMMUTABLE} 由
 * Transaction 聚合抛出， {@code TXN_MEMBER_PROFILE_NOT_USABLE} 由 TransactionService 抛出（成员档案的规则，F-004 设计
 * 1.5 节）， 其余六个由 TransactionPolicyDomainService 抛出（跨聚合的检查，设计 1.3 节）。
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

  /** 转账的两个账户币种不一样（FS-TXN-03；跨币种随 F-005）。 */
  TXN_CURRENCY_MISMATCH("TXN_CURRENCY_MISMATCH"),

  /** 金额的小数位超过了币种的规定（FS-TXN-01 输入字段“金额”）。 */
  TXN_AMOUNT_SCALE_EXCEEDED("TXN_AMOUNT_SCALE_EXCEEDED"),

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
