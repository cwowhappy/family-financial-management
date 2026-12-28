package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 限流的阈值（设计 5.2 节，安全设计第 11 章）：同一个客户端地址每分钟允许的注册、登录、查看和接受邀请的请求数。数值放在配置里，环境之间可以不同。 */
@ConfigurationProperties("app.security.rate-limit")
public record RateLimitProperties(int loginPerMinute, int registerPerMinute, int joinPerMinute) {}
