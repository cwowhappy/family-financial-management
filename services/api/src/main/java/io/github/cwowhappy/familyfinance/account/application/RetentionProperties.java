package io.github.cwowhappy.familyfinance.account.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * account 数据的保留期限（设计 5.2 节，安全与隐私规范第 7 章第 3 条）：审计日志、已结束的会话保留的天数， 超出的由定时任务每天清理一次。数值放在配置里，环境之间可以不同。
 *
 * @param auditLogDays 审计日志保留的天数（12 个月）
 * @param endedSessionDays 已结束的会话保留的天数
 */
@ConfigurationProperties("app.retention")
public record RetentionProperties(int auditLogDays, int endedSessionDays) {}
