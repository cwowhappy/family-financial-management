package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 同源请求的过滤器：改状态的请求必须来自本站（安全设计 3.2 节，决策 04）。
 *
 * <p>只检查 POST、PUT、PATCH、DELETE。先看 {@code Sec-Fetch-Site}，值是 {@code same-origin} 或 {@code none}
 * 时放行；没有这个请求头（旧的浏览器、本机的测试工具）时，要求 {@code Origin} 和 请求自己的协议、主机、端口一致（浏览器省略默认端口，按协议的默认端口算）；两个请求头都不带的
 * 请求（例如 curl）照常放行，浏览器发出的跨站请求一定带着 {@code Origin}。过了这两关再看内容类型： 带了 {@code Content-Type} 时必须是 {@code
 * application/json}（忽略参数），否则拒绝；没有正文的 请求（例如退出登录）不带 Content-Type，照常放行。
 *
 * <p>不满足的由过滤器自己写出 403，不往下传——自定义过滤器排在 {@code ExceptionTranslationFilter} 的上游，抛出的异常没有人处理，会变成 500。
 */
@Component
public class SameOriginRequestFilter extends OncePerRequestFilter {

  static final String SEC_FETCH_SITE_HEADER = "Sec-Fetch-Site";

  static final String ORIGIN_HEADER = "Origin";

  /** 改状态的请求要检查，其余的不检查。 */
  private static final Set<String> STATE_CHANGING_METHODS =
      Set.of("POST", "PUT", "PATCH", "DELETE");

  /** Sec-Fetch-Site 是这些值时请求是本站发起的，或者是浏览器自己发起的导航。 */
  private static final Set<String> TRUSTED_FETCH_SITES = Set.of("same-origin", "none");

  private static final String HTTP = "http";

  private static final String HTTPS = "https";

  private final RestApiErrorWriter errorWriter;

  public SameOriginRequestFilter(RestApiErrorWriter errorWriter) {
    this.errorWriter = errorWriter;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String method = request.getMethod();
    if (method == null) {
      // 方法名拿不出来时按要检查处理，和其他检查一致：拿不准就拒绝
      return false;
    }
    // 方法名不区分大小写：不是规范的大写方法名的也检查，不跳过
    return !STATE_CHANGING_METHODS.contains(method.toUpperCase(Locale.ROOT));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (!isAllowed(request)) {
      errorWriter.write(
          response, HttpStatus.FORBIDDEN, GlobalErrorCode.FORBIDDEN.code(), "请求不是来自本站", List.of());
      return;
    }
    filterChain.doFilter(request, response);
  }

  /** 三道检查（安全设计 3.2 节）：Sec-Fetch-Site、Origin、内容类型。 */
  private boolean isAllowed(HttpServletRequest request) {
    String fetchSite = request.getHeader(SEC_FETCH_SITE_HEADER);
    if (fetchSite != null && !TRUSTED_FETCH_SITES.contains(fetchSite)) {
      return false;
    }
    if (fetchSite == null) {
      String origin = request.getHeader(ORIGIN_HEADER);
      if (origin != null && !isSameOrigin(request, origin)) {
        return false;
      }
    }
    return hasJsonContentType(request);
  }

  /**
   * Origin 和请求自己的协议、主机、端口一致。协议和主机不区分大小写；Origin 不带端口时按协议的 默认端口算；带了路径、查询串、userinfo 或 fragment
   * 的（浏览器不会发这样的值）按跨站处理；解析不出来（包括值是 {@code null} 的不透明来源）就按跨站处理。
   */
  private static boolean isSameOrigin(HttpServletRequest request, String origin) {
    URI parsedOrigin;
    try {
      parsedOrigin = new URI(origin);
    } catch (URISyntaxException e) {
      return false;
    }
    String scheme = parsedOrigin.getScheme();
    String host = parsedOrigin.getHost();
    if (scheme == null || host == null) {
      return false;
    }
    // 只接受协议、主机、端口的形式；不带路径时解析出来的 path 是空串
    if (!parsedOrigin.getPath().isEmpty()
        || parsedOrigin.getQuery() != null
        || parsedOrigin.getUserInfo() != null
        || parsedOrigin.getFragment() != null) {
      return false;
    }
    return scheme.equalsIgnoreCase(request.getScheme())
        && host.equalsIgnoreCase(request.getServerName())
        && isSamePort(parsedOrigin.getPort(), scheme, request.getServerPort());
  }

  /** Origin 不带端口时按协议的默认端口算；拿不准（其它的协议）就当作不一致。 */
  private static boolean isSamePort(int originPort, String originScheme, int serverPort) {
    int expectedPort = originPort >= 0 ? originPort : defaultPortOf(originScheme);
    return expectedPort >= 0 && expectedPort == serverPort;
  }

  private static int defaultPortOf(String scheme) {
    if (HTTP.equalsIgnoreCase(scheme)) {
      return 80;
    }
    if (HTTPS.equalsIgnoreCase(scheme)) {
      return 443;
    }
    return -1;
  }

  /** 带了 Content-Type 时必须是 application/json，忽略参数（安全设计 3.2 节第 3 条）。 */
  private static boolean hasJsonContentType(HttpServletRequest request) {
    String contentType = request.getContentType();
    if (contentType == null) {
      return true;
    }
    try {
      return MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(contentType));
    } catch (InvalidMediaTypeException e) {
      return false;
    }
  }
}
