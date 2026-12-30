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
 * 同源请求的过滤器：改状态的请求必须来自本站（安全设计 3.2 节，F-001 的决策 04、F-006 的决策 11）。
 *
 * <p>只检查 POST、PUT、PATCH、DELETE。先看 {@code Sec-Fetch-Site}，值是 {@code same-origin} 或 {@code none}
 * 时放行；没有这个请求头（旧的浏览器、本机的测试工具）时，要求 {@code Origin} 和请求一致——协议按反向代理还原后的 {@code
 * request.getScheme()}，主机和端口按 {@code Host} 请求头（F-006 决策 11：反向代理后面 Tomcat 按还原协议取默认端口，对外端口不是默认端口时按
 * {@code getServerPort()} 比较会把同源请求误拒；{@code Host} 是浏览器从 HTTP/1.1 起必带的请求头，里面带着真实的对外端口）。
 * 两边省略端口都按各自协议的默认端口补； {@code Host} 缺失或解析不出按跨站。两个请求头都不带的请求（例如 curl）照常放行，浏览器发出的跨站请求一定带着 {@code
 * Origin}。 过了这两关再看内容类型：带了 {@code Content-Type} 时必须是 {@code application/json}（忽略参数），否则拒绝；
 * 没有正文的请求（例如退出登录）不带 Content-Type，照常放行。
 *
 * <p>不满足的由过滤器自己写出 403，不往下传——自定义过滤器排在 {@code ExceptionTranslationFilter} 的上游，抛出的异常没有人处理，会变成 500。
 */
@Component
public class SameOriginRequestFilter extends OncePerRequestFilter {

  static final String SEC_FETCH_SITE_HEADER = "Sec-Fetch-Site";

  static final String ORIGIN_HEADER = "Origin";

  static final String HOST_HEADER = "Host";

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
   * Origin 和请求同源：协议按还原后的 {@code request.getScheme()}，主机与端口按 {@code Host} 请求头（F-006 决策 11）。
   * 协议和主机不区分大小写； Origin 不带端口时按它协议的默认端口算，{@code Host} 不带端口时按还原协议的默认端口算； {@code Host}
   * 缺失或解析不出按跨站；Origin 带了路径、查询串、userinfo 或 fragment 的（浏览器不会发这样的值）按跨站处理； 解析不出来（包括值是 {@code null}
   * 的不透明来源）就按跨站处理。
   */
  private static boolean isSameOrigin(HttpServletRequest request, String origin) {
    URI parsedOrigin;
    try {
      parsedOrigin = new URI(origin);
    } catch (URISyntaxException e) {
      return false;
    }
    String scheme = parsedOrigin.getScheme();
    String originHost = parsedOrigin.getHost();
    if (scheme == null || originHost == null) {
      return false;
    }
    // 只接受协议、主机、端口的形式；不带路径时解析出来的 path 是空串
    if (!parsedOrigin.getPath().isEmpty()
        || parsedOrigin.getQuery() != null
        || parsedOrigin.getUserInfo() != null
        || parsedOrigin.getFragment() != null) {
      return false;
    }
    String requestScheme = request.getScheme();
    if (!scheme.equalsIgnoreCase(requestScheme)) {
      return false;
    }
    String hostHeader = request.getHeader(HOST_HEADER);
    if (hostHeader == null || hostHeader.isBlank()) {
      // Host 是浏览器必带的请求头；缺失或空白没法核对，按跨站处理（决策 11）
      return false;
    }
    HostHeader host = parseHostHeader(hostHeader, defaultPortOf(requestScheme));
    return host != null
        && hostsEqual(originHost, host.host())
        && originPortOf(parsedOrigin, scheme) == host.port();
  }

  /** 解析后的 {@code Host}：主机（IPv6 字面量是带方括号的形式）和端口（省略时已按还原协议的默认端口补）。 */
  private record HostHeader(String host, int port) {}

  /**
   * 解析 {@code Host} 请求头：{@code [主机][:端口]} 或 {@code 主机[:端口]}，IPv6 字面量带方括号（RFC 7230 第 5.4 节）；
   * 端口省略时按还原协议的默认端口补 （该协议没有公认默认端口时解析不出来）。解析不出——空白、夹着空白字符、端口不是数字、方括号不配对——返回 {@code null}；
   * 单标签的主机名（例如反向代理网络里的 {@code api}）也是合法的 {@code Host}。
   */
  private static HostHeader parseHostHeader(String value, int defaultPortIfOmitted) {
    if (hasWhitespace(value)) {
      return null;
    }
    String host;
    String port;
    int opening = value.indexOf('[');
    if (opening >= 0) {
      int closing = value.indexOf(']');
      if (opening != 0 || closing < 0) {
        return null; // 方括号不配对或前面还有别的东西
      }
      String after = value.substring(closing + 1);
      if (after.isEmpty()) {
        host = value;
        port = null;
      } else if (after.startsWith(":")) {
        host = value.substring(0, closing + 1);
        port = after.substring(1);
      } else {
        return null; // ] 后面跟的不是端口
      }
    } else {
      // 没有方括号：最后一个冒号之后是端口，那一段不是数字就整体当作裸主机名
      int lastColon = value.lastIndexOf(':');
      if (lastColon >= 0 && isDigits(value.substring(lastColon + 1))) {
        host = value.substring(0, lastColon);
        port = value.substring(lastColon + 1);
      } else {
        host = value;
        port = null;
      }
    }
    if (host.isEmpty()) {
      return null;
    }
    if (port == null) {
      if (defaultPortIfOmitted < 0) {
        return null; // 还原的协议没有公认的默认端口，省略的端口补不出来
      }
      return new HostHeader(host, defaultPortIfOmitted);
    }
    try {
      return new HostHeader(host, Integer.parseInt(port));
    } catch (NumberFormatException e) {
      return null; // 端口不是数字（含超出 int 范围的）
    }
  }

  /** Origin 的端口：显式的，或按 Origin 协议的默认端口补；其它的协议没有公认默认端口时是 {@code -1}（比较必不相等）。 */
  private static int originPortOf(URI parsedOrigin, String scheme) {
    return parsedOrigin.getPort() >= 0 ? parsedOrigin.getPort() : defaultPortOf(scheme);
  }

  /**
   * 主机不区分大小写；IPv6 字面量比较时两边都去掉方括号——{@code java.net.URI.getHost()} 对 {@code http://[::1]:8088}
   * 返回带方括号的 {@code [::1]}（决策 11）。
   */
  private static boolean hostsEqual(String originHost, String hostHeaderHost) {
    return withoutBrackets(originHost).equalsIgnoreCase(withoutBrackets(hostHeaderHost));
  }

  private static String withoutBrackets(String host) {
    return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
  }

  private static boolean hasWhitespace(String value) {
    return value.chars().anyMatch(Character::isWhitespace);
  }

  /**
   * 只认 ASCII 的数字（{@code '0'} 到 {@code '9'}）：{@code Character.isDigit} 连全角和阿拉伯-印度数字都算真，端口的接受面不该那么宽。
   */
  private static boolean isDigits(String value) {
    return !value.isEmpty() && value.chars().allMatch(ch -> ch >= '0' && ch <= '9');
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
