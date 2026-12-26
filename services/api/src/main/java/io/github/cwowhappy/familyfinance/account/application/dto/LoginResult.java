package io.github.cwowhappy.familyfinance.account.application.dto;

/**
 * 注册、登录的结果：用户对象加上发给浏览器的新会话令牌（设计 2.1 节）。
 *
 * <p>领域对象不出应用层：令牌的值用字符串交给 Controller 写 Cookie，聚合和 {@code SessionToken} 不出去。
 *
 * @param user 用户
 * @param tokenValue 会话令牌的值，进 Cookie 的那串 base64url
 */
public record LoginResult(UserResponse user, String tokenValue) {}
