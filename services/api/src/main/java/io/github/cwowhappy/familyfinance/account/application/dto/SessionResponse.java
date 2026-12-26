package io.github.cwowhappy.familyfinance.account.application.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * 会话列表里的一项（设计 2.2 节）：接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来， 令牌的散列值不出去（安全设计 3.1）。
 *
 * @param id 会话的标识
 * @param createdAt 登录的时刻
 * @param lastUsedAt 最近使用的时间（最多偏差 1 分钟：顺延满 1 分钟才写库，设计 1.2 节）
 * @param expiresAt 过期的时间
 * @param ipAddress 登录的地址，可空
 * @param userAgent 登录的客户端，可空
 * @param isCurrent 是不是发这次请求的会话
 */
public record SessionResponse(
    UUID id,
    Instant createdAt,
    Instant lastUsedAt,
    Instant expiresAt,
    String ipAddress,
    String userAgent,
    boolean isCurrent) {}
