package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 从请求里读客户端信息的小工具：地址是反向代理还原后的 {@code getRemoteAddr()}， IPv6 字面量先按 RFC 5952 的压缩记法规范化 （{@link
 * IpAddresses}，F-004 遗留 16），客户端是 {@code User-Agent} 请求头。控制器共用这一处映射—— F-004 的家庭接口也用这份映射。
 */
public final class ClientRequests {

  private ClientRequests() {}

  /** 把请求里的客户端信息包成 {@link ClientInfo} 交给应用服务。 */
  public static ClientInfo of(HttpServletRequest request) {
    return new ClientInfo(
        IpAddresses.normalize(request.getRemoteAddr()), request.getHeader("User-Agent"));
  }
}
