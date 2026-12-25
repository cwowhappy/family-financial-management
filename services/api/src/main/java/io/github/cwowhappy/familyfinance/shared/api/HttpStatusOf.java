package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** 错误码到状态码的对应，见 standards/接口设计.md 5.2 节。 */
final class HttpStatusOf {

  /**
   * 422。字段校验不通过和业务规则的错误码用它（接口设计 5.2、5.3 节）。Spring 7 按 RFC 9110 弃用了 {@code
   * HttpStatus.UNPROCESSABLE_ENTITY} 这个常量，所以这里自己定义一个同样状态码的常量。
   */
  static final HttpStatusCode UNPROCESSABLE_ENTITY = HttpStatusCode.valueOf(422);

  private HttpStatusOf() {}

  static HttpStatusCode from(ErrorCode errorCode) {
    if (errorCode instanceof GlobalErrorCode global) {
      return switch (global) {
        case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
        case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
        case FORBIDDEN -> HttpStatus.FORBIDDEN;
        case NOT_FOUND -> HttpStatus.NOT_FOUND;
        case METHOD_NOT_ALLOWED -> HttpStatus.METHOD_NOT_ALLOWED;
        case UNSUPPORTED_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
        case VERSION_CONFLICT, IDEMPOTENCY_KEY_REUSED, CONFLICT -> HttpStatus.CONFLICT;
        case VALIDATION_FAILED -> UNPROCESSABLE_ENTITY;
        case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
        case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
      };
    }
    // 业务规则的错误码一律是 422（接口设计 5.3 节）
    return UNPROCESSABLE_ENTITY;
  }
}
