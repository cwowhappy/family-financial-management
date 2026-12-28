package io.github.cwowhappy.familyfinance.family.application.dto;

/**
 * 解散家庭的响应（设计 2.1 节）：一个空对象 {@code {}}——解散成功之后用户已经不在任何家庭里，没有家庭的数据可回。
 *
 * <p>用没有字段的响应记录而不是 {@code Void}，是为了响应正文有确定的 {@code {}}、文档里的响应 schema 也是空对象； 没有任何属性，契约测试“属性都在 {@code
 * required} 里”的检查对它天然成立。
 */
public record DissolveFamilyResponse() {}
