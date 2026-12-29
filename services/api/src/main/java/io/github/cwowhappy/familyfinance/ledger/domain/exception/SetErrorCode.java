package io.github.cwowhappy.familyfinance.ledger.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * ledger 模块账本设置业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值用 {@code SET_} 开头（F-005 的决策 12：账本设置在功能规格的模块 13，模块码照接口设计 5.3 节的清单， 不新造 {@code
 * LED_}）。“字典里核不到”“还有账户在用” 两个取值由账本设置的编排抛（F-005 的账本设置任务）， “本位币必须在启用的币种里”由 {@code
 * Ledger.changeSettings} 拦（本任务先落聚合）。
 */
public enum SetErrorCode implements ErrorCode {
  /** 要启用的币种不在币种字典里（需求 8；账本设置的编排核对）。 */
  SET_CURRENCY_NOT_FOUND("SET_CURRENCY_NOT_FOUND"),

  /** 要停用的币种还有账户在用，提示是哪些账户（含已归档的，需求 10；账本设置的编排核对）。 */
  SET_CURRENCY_IN_USE("SET_CURRENCY_IN_USE"),

  /** 本位币必须在启用的币种里（需求 3、13；{@code Ledger.changeSettings} 拦）。 */
  SET_BASE_CURRENCY_NOT_ENABLED("SET_BASE_CURRENCY_NOT_ENABLED");

  private final String code;

  SetErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
