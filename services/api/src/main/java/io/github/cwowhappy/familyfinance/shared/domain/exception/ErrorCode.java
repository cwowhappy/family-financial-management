package io.github.cwowhappy.familyfinance.shared.domain.exception;

/**
 * 错误码。
 *
 * <p>全局的取值见 {@link GlobalErrorCode}。业务规则的错误码由各模块在自己的领域层定义，格式是“模块码加情形”，例如 {@code
 * TXN_DATE_AFTER_TODAY}。规则见 standards/接口设计.md 第 5 章。
 */
public interface ErrorCode {

  /** 错误码的值。 */
  String code();
}
