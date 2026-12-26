package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 把异常转换成统一的错误响应。各个接口不自己拼错误的响应。
 *
 * <p>每个处理方法都记日志并带上异常对象：领域异常和参数校验失败是预料之中的，记 WARN；其余记 ERROR（代码规范 3.11）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private static final String INTERNAL_ERROR_MESSAGE = "服务端出了问题，请稍后再试";

  /** 领域的规则不满足。状态码由错误码决定，业务规则的错误码是 422。 */
  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ErrorResponse> handleDomainException(DomainException ex) {
    log.warn("领域的规则不满足：{}（{}）", ex.getMessage(), ex.getErrorCode().code(), ex);
    return response(
        HttpStatusOf.from(ex.getErrorCode()),
        ex.getErrorCode().code(),
        ex.getMessage(),
        ex.getDetails());
  }

  /** 请求体里的字段校验不通过。 */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ErrorResponse> handleBodyValidation(MethodArgumentNotValidException ex) {
    List<ErrorDetail> details =
        ex.getBindingResult().getFieldErrors().stream()
            .map(GlobalExceptionHandler::toDetail)
            .toList();
    log.warn("请求体校验不通过：{}", details, ex);
    return response(
        HttpStatusOf.UNPROCESSABLE_ENTITY,
        GlobalErrorCode.VALIDATION_FAILED.code(),
        "提交的内容有不符合要求的地方",
        details);
  }

  /** 路径参数、查询参数的校验不通过。 */
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ErrorResponse> handleParameterValidation(
      HandlerMethodValidationException ex) {
    List<ErrorDetail> details =
        ex.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        new ErrorDetail(
                            result.getMethodParameter().getParameterName(),
                            constraintOf(error),
                            error.getDefaultMessage())))
            .toList();
    log.warn("参数校验不通过：{}", details, ex);
    return response(
        HttpStatusOf.UNPROCESSABLE_ENTITY,
        GlobalErrorCode.VALIDATION_FAILED.code(),
        "提交的内容有不符合要求的地方",
        details);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
    log.warn("参数的格式不对：{}", ex.getName(), ex);
    return validationFailed(List.of(new ErrorDetail(ex.getName(), "INVALID_FORMAT", "格式不对")));
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  public ResponseEntity<ErrorResponse> handleMissingParameter(
      MissingServletRequestParameterException ex) {
    log.warn("缺少参数：{}", ex.getParameterName(), ex);
    return validationFailed(
        List.of(new ErrorDetail(ex.getParameterName(), "REQUIRED", "这个参数必须提供")));
  }

  /** 请求的正文解析不了，例如不是合法的 JSON。 */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
    log.warn("请求的正文解析不了", ex);
    return response(
        HttpStatus.BAD_REQUEST, GlobalErrorCode.BAD_REQUEST.code(), "请求的正文不是合法的 JSON", List.of());
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleMethodNotSupported(
      HttpRequestMethodNotSupportedException ex) {
    log.warn("不支持的请求方法", ex);
    ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
    if (ex.getSupportedMethods() != null) {
      // RFC 9110 要求 405 的响应里说明这个地址支持哪些方法
      response.allow(
          Arrays.stream(ex.getSupportedMethods())
              .map(HttpMethod::valueOf)
              .toArray(HttpMethod[]::new));
    }
    return response.body(
        ErrorResponse.of(GlobalErrorCode.METHOD_NOT_ALLOWED.code(), "这个地址不支持这种请求方法", List.of()));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(
      HttpMediaTypeNotSupportedException ex) {
    log.warn("不支持的内容类型", ex);
    return response(
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        GlobalErrorCode.UNSUPPORTED_MEDIA_TYPE.code(),
        "不支持这种内容类型",
        List.of());
  }

  /** 地址不存在。 */
  @ExceptionHandler(NoResourceFoundException.class)
  public ResponseEntity<ErrorResponse> handleNotFound(NoResourceFoundException ex) {
    log.warn("地址不存在：{}", ex.getResourcePath(), ex);
    return response(HttpStatus.NOT_FOUND, GlobalErrorCode.NOT_FOUND.code(), "请求的地址不存在", List.of());
  }

  /** 预料之外的异常。对外的响应不带内部的细节。 */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
    log.error("服务端出了错", ex);
    return response(
        HttpStatus.INTERNAL_SERVER_ERROR,
        GlobalErrorCode.INTERNAL_ERROR.code(),
        INTERNAL_ERROR_MESSAGE,
        List.of());
  }

  private static ResponseEntity<ErrorResponse> validationFailed(List<ErrorDetail> details) {
    return response(
        HttpStatusOf.UNPROCESSABLE_ENTITY,
        GlobalErrorCode.VALIDATION_FAILED.code(),
        "提交的内容有不符合要求的地方",
        details);
  }

  private static ResponseEntity<ErrorResponse> response(
      HttpStatusCode status, String code, String message, List<ErrorDetail> details) {
    return ResponseEntity.status(status).body(ErrorResponse.of(code, message, details));
  }

  private static ErrorDetail toDetail(FieldError error) {
    return new ErrorDetail(error.getField(), constraintOf(error), error.getDefaultMessage());
  }

  /** 取出约束的名字并转成校验码（ACC-I04 的前提，接口设计 5.1 节）。 */
  static String constraintOf(MessageSourceResolvable error) {
    // Spring 给每个错误一组代码，从具体到一般，最后一个是约束的名字
    String[] codes = error.getCodes();
    if (codes == null || codes.length == 0) {
      return "INVALID";
    }
    return constraintCode(codes[codes.length - 1]);
  }

  /**
   * 约束的名字到校验码的映射（接口设计 5.1 节）：一般是大写加下划线，例如 {@code NotBlank} 变成 {@code NOT_BLANK}； 格式类的 {@code
   * Pattern} 按规定输出 {@code INVALID_FORMAT}，不输出约束自己的名字。
   */
  static String constraintCode(String constraint) {
    if (constraint == null) {
      return "INVALID";
    }
    if ("Pattern".equals(constraint)) {
      // 参数的格式不对是 INVALID_FORMAT（接口设计 5.1 节第 2 条）
      return "INVALID_FORMAT";
    }
    StringBuilder code = new StringBuilder();
    for (char ch : constraint.toCharArray()) {
      if (Character.isUpperCase(ch) && code.length() > 0) {
        code.append('_');
      }
      code.append(Character.toUpperCase(ch));
    }
    return code.toString();
  }
}
