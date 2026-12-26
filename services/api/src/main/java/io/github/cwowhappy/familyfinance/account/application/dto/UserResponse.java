package io.github.cwowhappy.familyfinance.account.application.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * 用户（设计 2.1 节的注册、登录响应）：接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来。
 *
 * @param id 用户的标识
 * @param username 用户名（小写）
 * @param nickname 昵称
 * @param mustChangePassword 是否必须先改密码
 * @param createdAt 注册的时刻
 */
public record UserResponse(
    UUID id, String username, String nickname, boolean mustChangePassword, Instant createdAt) {}
