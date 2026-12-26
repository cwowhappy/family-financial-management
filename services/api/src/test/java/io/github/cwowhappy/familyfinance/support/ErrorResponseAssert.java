package io.github.cwowhappy.familyfinance.support;

import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 统一错误响应的断言辅助（接口设计的格式，见 standards/接口设计.md 第 5 章）：解析正文，读出错误码、 说明、明细的原始内容和明细里每一项的字段名、校验码。
 *
 * <p>认证相关的接口测试都断言同一套响应结构，用例各取所需。
 */
public final class ErrorResponseAssert {

  private final String code;

  private final String message;

  /** 明细的原始内容，逐字比对两条响应用。 */
  private final String details;

  private final List<String> codes;

  private final List<String> fields;

  public ErrorResponseAssert(HttpResponse<String> response, ObjectMapper objectMapper) {
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    Object codeValue = body.get("code");
    this.code = codeValue == null ? null : codeValue.toString();
    Object messageValue = body.get("message");
    this.message = messageValue == null ? null : messageValue.toString();
    Object detailsValue = body.get("details");
    this.details = detailsValue == null ? null : detailsValue.toString();
    List<String> detailCodes = new ArrayList<>();
    List<String> detailFields = new ArrayList<>();
    if (detailsValue instanceof List<?> detailList) {
      for (Object detail : detailList) {
        if (detail instanceof Map<?, ?> item) {
          Object itemCode = item.get("code");
          if (itemCode != null) {
            detailCodes.add(itemCode.toString());
          }
          Object itemField = item.get("field");
          if (itemField != null) {
            detailFields.add(itemField.toString());
          }
        }
      }
    }
    this.codes = List.copyOf(detailCodes);
    this.fields = List.copyOf(detailFields);
  }

  /** 错误码。 */
  public String code() {
    return code;
  }

  /** 给人看的说明。 */
  public String message() {
    return message;
  }

  /** 明细的原始内容，逐字比对两条响应（例如“口令错误和用户名不存在是同一个错误”）用。 */
  public String details() {
    return details;
  }

  /** 明细里每一项的校验码。 */
  public List<String> codes() {
    return codes;
  }

  /** 明细里每一项的字段名。 */
  public List<String> fields() {
    return fields;
  }

  /** 解析成统一的错误响应对象（带 requestId 的断言用）。 */
  public static ErrorResponse parse(HttpResponse<String> response, ObjectMapper objectMapper) {
    return objectMapper.readValue(response.body(), ErrorResponse.class);
  }

  /** 只取错误码的便捷方法：断言里只需要错误码时，不必先建对象。 */
  public static String codeOf(HttpResponse<String> response, ObjectMapper objectMapper) {
    return new ErrorResponseAssert(response, objectMapper).code();
  }
}
