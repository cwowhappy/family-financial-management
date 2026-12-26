package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 会话列表（设计 2.2 节）：会话的数量是个位数，不分页，直接返回数组所在的对象（接口设计第 1 章）。
 *
 * <p>每个字段都标了必填：它实际一定出现（listUsable 用 toList 收尾，不为 null）， 契约里不标的话前端生成的类型是可选的。
 *
 * @param items 当前可用的会话，按最近使用时间倒序
 */
public record SessionListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<SessionResponse> items) {}
