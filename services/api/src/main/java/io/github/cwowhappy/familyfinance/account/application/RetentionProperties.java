package io.github.cwowhappy.familyfinance.account.application;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * account 数据的保留期限（设计 5.2 节，安全与隐私规范第 7 章第 3 条）：审计日志、已结束的会话、验证码行保留的天数，
 * 超出的由定时任务每天清理一次。数值放在配置里，环境之间可以不同。
 *
 * <p>天数至少是 1，启动时校验：缺了或者被误配成 0、负数时，不校验就会绑成 0，阈值变成“现在”， 下一次清理会把保留期内甚至全部的记录删掉，不可恢复。
 *
 * @param auditLogDays 审计日志保留的天数（12 个月）
 * @param endedSessionDays 已结束的会话保留的天数
 * @param verificationCodeDays 验证码行保留的天数（F-006 决策 14：行里只有散列和盲索引，没有复用价值，1 天足够排查用）
 */
@Validated
@ConfigurationProperties("app.retention")
public record RetentionProperties(
    @Min(1) int auditLogDays, @Min(1) int endedSessionDays, @Min(1) int verificationCodeDays) {}
