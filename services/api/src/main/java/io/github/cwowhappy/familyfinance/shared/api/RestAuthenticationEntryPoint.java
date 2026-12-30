package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/** 没有登录时返回 401 和统一的错误格式，不返回任何数据。 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

  private static final Logger log = LoggerFactory.getLogger(RestAuthenticationEntryPoint.class);

  private final RestApiErrorWriter errorWriter;

  public RestAuthenticationEntryPoint(RestApiErrorWriter errorWriter) {
    this.errorWriter = errorWriter;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    // 未登录的探活是常态路径（页面的会话检查、过期后的静默请求），DEBUG 不带异常对象、不带堆栈（F-002 遗留 15）
    log.debug("未登录或会话已失效：{} {}", request.getMethod(), request.getRequestURI());
    errorWriter.write(
        response, HttpStatus.UNAUTHORIZED, GlobalErrorCode.UNAUTHORIZED.code(), "请先登录", List.of());
  }
}
