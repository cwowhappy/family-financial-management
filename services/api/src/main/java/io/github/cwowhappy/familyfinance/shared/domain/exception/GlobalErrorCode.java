package io.github.cwowhappy.familyfinance.shared.domain.exception;

/** 全局通用的错误码。状态码的对应关系见 standards/接口设计.md 5.2 节，实现在 {@code HttpStatusOf}。 */
public enum GlobalErrorCode implements ErrorCode {
  BAD_REQUEST("BAD_REQUEST"),
  UNAUTHORIZED("UNAUTHORIZED"),
  FORBIDDEN("FORBIDDEN"),
  NOT_FOUND("NOT_FOUND"),
  METHOD_NOT_ALLOWED("METHOD_NOT_ALLOWED"),
  UNSUPPORTED_MEDIA_TYPE("UNSUPPORTED_MEDIA_TYPE"),
  VERSION_CONFLICT("VERSION_CONFLICT"),
  IDEMPOTENCY_KEY_REUSED("IDEMPOTENCY_KEY_REUSED"),
  CONFLICT("CONFLICT"),
  VALIDATION_FAILED("VALIDATION_FAILED"),
  RATE_LIMITED("RATE_LIMITED"),
  INTERNAL_ERROR("INTERNAL_ERROR");

  private final String code;

  GlobalErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
