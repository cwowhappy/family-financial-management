package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 把错误写成统一的 JSON 响应。异常处理器和 Spring Security 的入口、拒绝处理器共用它。 */
@Component
public class RestApiErrorWriter {

  /** 预料之外的错误对外的提示：不带内部的细节（异常处理器和过滤器共用这一个口径）。 */
  static final String INTERNAL_ERROR_MESSAGE = "服务端出了问题，请稍后再试";

  private final ObjectMapper objectMapper;

  public RestApiErrorWriter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public void write(
      HttpServletResponse response,
      HttpStatusCode status,
      String code,
      String message,
      List<ErrorDetail> details)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response
        .getWriter()
        .write(objectMapper.writeValueAsString(ErrorResponse.of(code, message, details)));
  }

  /**
   * 预料之外的异常的响应：500、{@code INTERNAL_ERROR}，对外不带内部的细节——和 {@code GlobalExceptionHandler}
   * 对未知异常的口径一致。给排在 {@code ExceptionTranslationFilter} 上游的过滤器用：它们抛出的异常没有人接， 不在这里写出来就会漏出容器的错误页。
   */
  public void writeInternalError(HttpServletResponse response) throws IOException {
    write(
        response,
        HttpStatus.INTERNAL_SERVER_ERROR,
        GlobalErrorCode.INTERNAL_ERROR.code(),
        INTERNAL_ERROR_MESSAGE,
        List.of());
  }
}
