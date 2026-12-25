package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/** 没有权限时返回 403 和统一的错误格式，不返回任何数据。 */
@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

  private static final Logger log = LoggerFactory.getLogger(RestAccessDeniedHandler.class);

  private final RestApiErrorWriter errorWriter;

  public RestAccessDeniedHandler(RestApiErrorWriter errorWriter) {
    this.errorWriter = errorWriter;
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException {
    log.warn("没有权限：{} {}", request.getMethod(), request.getRequestURI(), accessDeniedException);
    errorWriter.write(
        response, HttpStatus.FORBIDDEN, GlobalErrorCode.FORBIDDEN.code(), "没有权限做这个操作", List.of());
  }
}
