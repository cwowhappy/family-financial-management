package io.github.cwowhappy.familyfinance.account.application;

/**
 * 发起请求的客户端：地址和客户端标识（设计 2.4 节）。
 *
 * <p>由 Controller 从请求里读出来包好交给应用服务——应用服务不碰 {@code HttpServletRequest}（代码规范 3.8）。地址是反向代理还原后的 {@code
 * request.getRemoteAddr()}，客户端是 {@code User-Agent} 请求头。
 *
 * @param ipAddress 客户端的地址，取不到时为空
 * @param userAgent 客户端的标识，请求没带时为空
 */
public record ClientInfo(String ipAddress, String userAgent) {}
