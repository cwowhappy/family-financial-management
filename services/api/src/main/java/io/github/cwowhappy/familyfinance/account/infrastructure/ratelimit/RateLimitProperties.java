package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 限流的阈值（设计 5.2 节，安全设计第 11 章）：同一个客户端地址每分钟允许的注册、登录、查看和接受邀请、 找回密码的发码与提交（F-006 设计 5.6
 * 节）的请求数，加上每个用户每分钟允许的账号安全写操作（绑定、解绑、发码，F-006 决策 10）的次数。数值放在配置里，环境之间可以不同。
 */
@ConfigurationProperties("app.security.rate-limit")
public record RateLimitProperties(
    int loginPerMinute,
    int registerPerMinute,
    int joinPerMinute,
    int accountActionPerMinute,
    int passwordResetCodePerMinute,
    int passwordResetSubmitPerMinute) {}
