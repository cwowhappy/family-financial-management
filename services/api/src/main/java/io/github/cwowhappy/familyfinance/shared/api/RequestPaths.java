package io.github.cwowhappy.familyfinance.shared.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * Spring MVC 路由用的请求路径：每一段解码之后、去掉路径参数（{@code ;jsessionid=…} 这类）的路径。 过滤器按路径比较时统一从这里取， 和控制器的路由用同一个口径。
 *
 * <p>依据（Spring Framework 7.0.12 的源码）：{@code DispatcherServlet} 对每个请求调 {@code
 * ServletRequestPathUtils.parseAndCache} 把 {@code getRequestURI()} 解析成 {@code RequestPath}；{@code
 * RequestMappingInfoHandlerMapping} 拿 {@code pathWithinApplication()} 和 {@code PathPattern} 匹配，而
 * {@code PathPattern} 比较的是各段的 {@code valueToMatch()}—— {@code PathContainer} 的 javadoc 写明
 * PathSegment 暴露的是“decoded form and with path parameters removed”。 {@code getRequestURI()} 按
 * Servlet 规范不解码，拿它比较会让百分号编码的路径（例如 {@code /api/v1/auth/%6Cogin}） 绕过按路径判断的过滤器，而 Spring MVC
 * 把它路由到同一个控制器（整条分支评审的问题 2）。
 */
public final class RequestPaths {

  private RequestPaths() {}

  /**
   * 这个请求在 Spring MVC 里路由用的路径：用 Spring 自己的解析（{@link ServletRequestPathUtils}，不缓存、不改请求的属性）， 不自己解码。
   */
  public static String routingPath(HttpServletRequest request) {
    PathContainer path = ServletRequestPathUtils.parse(request).pathWithinApplication();
    StringBuilder routed = new StringBuilder();
    for (PathContainer.Element element : path.elements()) {
      if (element instanceof PathContainer.PathSegment segment) {
        routed.append(segment.valueToMatch());
      } else if (element instanceof PathContainer.Separator) {
        routed.append('/');
      }
    }
    return routed.toString();
  }
}
