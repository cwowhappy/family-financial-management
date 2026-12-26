package io.github.cwowhappy.familyfinance.account.application.dto;

import java.util.List;

/**
 * 会话列表（设计 2.2 节）：会话的数量是个位数，不分页，直接返回数组所在的对象（接口设计第 1 章）。
 *
 * @param items 当前可用的会话，按最近使用时间倒序
 */
public record SessionListResponse(List<SessionResponse> items) {}
