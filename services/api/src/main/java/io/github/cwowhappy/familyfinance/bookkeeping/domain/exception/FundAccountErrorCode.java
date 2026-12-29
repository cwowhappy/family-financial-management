package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * bookkeeping 模块资金账户业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.3 节，每条对应规格里的一处“异常与边界”。 叫 {@code FundAccountErrorCode} 是为了和 account 模块已有的
 * {@code AccountErrorCode}（登录的账号）区分（决策 11）。交易的错误码在 {@code TransactionErrorCode}。
 */
public enum FundAccountErrorCode implements ErrorCode {
  /** 这个名称已经有账户在用了（FS-ACT-01 异常第 1 条）。 */
  ACT_NAME_DUPLICATE("ACT_NAME_DUPLICATE"),

  /** 账本还没有启用这个币种（FS-ACT-01 输入字段“币种”）。 */
  ACT_CURRENCY_NOT_ENABLED("ACT_CURRENCY_NOT_ENABLED"),

  /** 这个账户已经有交易，不能再改币种，也不能改成或改出信用卡（ACT-R01、ACT-R02）。 */
  ACT_TYPE_OR_CURRENCY_LOCKED("ACT_TYPE_OR_CURRENCY_LOCKED"),

  /** 期初日期不能晚于今天（FS-ACT-02 输入字段“期初日期”）。 */
  ACT_OPENING_DATE_IN_FUTURE("ACT_OPENING_DATE_IN_FUTURE"),

  /** 期初日期不能晚于已有的交易（FS-ACT-02 异常第 1 条）。 */
  ACT_OPENING_DATE_AFTER_TRANSACTIONS("ACT_OPENING_DATE_AFTER_TRANSACTIONS"),

  /** 金额的小数位超过了账户币种的规定（期初余额、信用额度；F-005 的设计 1.4.3 节，BAL-I05）。 */
  ACT_AMOUNT_SCALE_EXCEEDED("ACT_AMOUNT_SCALE_EXCEEDED"),

  /** 账户已归档，先取消归档再改期初（FS-ACT-02 的前置条件）。 */
  ACT_ARCHIVED("ACT_ARCHIVED"),

  /** 这张信用卡还有欠款，结清之后才能归档（FS-ACT-04 处理逻辑第 2 步）。 */
  ACT_CREDIT_OUTSTANDING("ACT_CREDIT_OUTSTANDING");

  private final String code;

  FundAccountErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
