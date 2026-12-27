package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 幂等键的行里存着的东西（设计 1.4 节）：第一次请求的指纹，和它的结果——状态码、响应正文。 结果在业务处理完才有，之前两个都是空（{@code findStored} 返回的行一定有指纹）。
 *
 * <p>{@code body} 是 {@code jsonb} 列读回来的文本：PostgreSQL 的 {@code jsonb} 按自己的规则重排键和空白，
 * 读回来的文本和存进去的不一定逐字相同（实际行为见任务报告）。
 */
public record StoredResponse(String fingerprint, Integer status, String body) {}
