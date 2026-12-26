package io.github.cwowhappy.familyfinance.shared.api;

import java.util.UUID;

/**
 * 当前登录的用户：安全过滤链认证之后放进安全上下文的信息（设计 2.4 节）。
 *
 * <p>Controller 用 {@link CurrentUserArgumentResolver} 把它作为参数接进来，再传给应用服务；应用服务自己不碰
 * SecurityContextHolder（代码规范 3.8）。它不是领域对象，是接口层和应用层之间传递的值。
 */
public record CurrentUser(UUID userId, UUID sessionId, boolean passwordChangeRequired) {}
