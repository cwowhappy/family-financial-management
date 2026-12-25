package io.github.cwowhappy.familyfinance.shared.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import java.util.List;

/**
 * 错误的响应。格式见 standards/接口设计.md 第 5 章。
 *
 * @param code 错误码，程序判断用
 * @param message 给人看的说明，可以直接展示给用户
 * @param details 字段级的错误，没有时是空数组
 * @param requestId 请求标识，和服务端日志里的一致
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
    String code, String message, List<ErrorDetail> details, String requestId) {

  public static ErrorResponse of(String code, String message, List<ErrorDetail> details) {
    return new ErrorResponse(code, message, details, RequestIdFilter.currentRequestId());
  }
}
