package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.ClientInfo;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 从请求里读客户端信息的小工具：地址是反向代理还原后的 {@code getRemoteAddr()}， 客户端是 {@code User-Agent} 请求头。控制器共用这一处映射——
 * F-003 的分类接口、F-004 的家庭接口都会再要这份映射。
 */
final class ClientRequests {

  private ClientRequests() {}

  /** 把请求里的客户端信息包成 {@link ClientInfo} 交给应用服务。 */
  static ClientInfo of(HttpServletRequest request) {
    return new ClientInfo(request.getRemoteAddr(), request.getHeader("User-Agent"));
  }
}
