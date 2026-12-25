package io.github.cwowhappy.familyfinance.shared.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 请求标识和请求日志。
 *
 * <p>每个请求带一个标识（响应头 {@code X-Request-Id}），写进这条请求产生的每一条日志，也写进错误的响应，排查问题时用它。
 *
 * <p>请求日志只记方法、路径、状态码和耗时，不记请求头、正文和查询串（安全与隐私规范第 6 章第 3 条）。
 */
public class RequestIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Request-Id";

  static final String MDC_KEY = "requestId";

  private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

  /** 外部传进来的请求标识只接受安全的字符，防止把任意内容写进日志。 */
  private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String requestId = resolveRequestId(request);
    MDC.put(MDC_KEY, requestId);
    response.setHeader(HEADER, requestId);
    long startedAt = System.nanoTime();
    try {
      filterChain.doFilter(request, response);
    } finally {
      long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
      log.info(
          "{} {} {} {}ms",
          request.getMethod(),
          request.getRequestURI(),
          response.getStatus(),
          elapsedMillis);
      MDC.remove(MDC_KEY);
    }
  }

  /** 当前请求的标识，不在请求里时为 null。 */
  static String currentRequestId() {
    return MDC.get(MDC_KEY);
  }

  private static String resolveRequestId(HttpServletRequest request) {
    String candidate = request.getHeader(HEADER);
    if (candidate != null && SAFE_REQUEST_ID.matcher(candidate).matches()) {
      return candidate;
    }
    return UUID.randomUUID().toString().replace("-", "");
  }
}
