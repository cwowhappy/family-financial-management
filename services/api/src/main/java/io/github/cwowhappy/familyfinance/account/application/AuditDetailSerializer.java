package io.github.cwowhappy.familyfinance.account.application;

/**
 * 审计正文的序列化（F-005 决策 14；设计 5.6 节）：账本设置改动的 {@code detail} 是 JSON 文本—— 启用的币种的改前改后两块。定义在应用层，表示应用的序列化契约；
 * 实现在基础设施层（{@code JacksonAuditDetailSerializer}，用和 HTTP 响应同一个 {@code ObjectMapper}）—— 应用层不依赖
 * Jackson（架构规则，照 {@code IdempotencyGateway} 的先例：正文由实现序列化）。
 */
public interface AuditDetailSerializer {

  /** 把正文的形状（映射和字符串的清单）序列化成 JSON 文本。 */
  String toJson(Object body);
}
