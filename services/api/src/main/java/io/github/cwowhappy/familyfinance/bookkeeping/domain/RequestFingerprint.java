package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 请求指纹：方法、路径和请求正文一起算出的标识（设计 1.4 节第 2 步；接口设计第 6 章）。
 *
 * <p>同一个幂等键第二次到来时，先比指纹：相同才算同一个请求、返回第一次的结果，不同抛 {@code
 * IDEMPOTENCY_KEY_REUSED}。指纹盖住方法和路径，是因为这张表以后给别的接口复用——同一个键用到别的接口或别的账本上
 * （路径里带着账本的标识），不能被当成重复请求而拿到第一次的结果。
 *
 * <p>正文能解析成 JSON 时，解析成树、对象的键按键名排序（嵌套的也一样）再序列化之后参与计算，键的顺序和空白不影响指纹； 数组的顺序不调整；解析不了时对原文计算。
 *
 * <p>实现在基础设施层：正文要经过 JSON 库的解析和序列化，架构规则禁止领域层依赖 Jackson。
 */
public interface RequestFingerprint {

  /** 方法、路径、正文一起散列，返回小写的十六进制 SHA-256（64 个字符）。 */
  String of(String method, String path, String jsonBody);
}
