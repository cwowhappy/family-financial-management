package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

/**
 * 记一笔的结果（设计 1.4 节第 2 步）：新建成功时带着响应对象；同一个幂等键的重复请求带同样的内容时， 原样返回第一次的状态码和正文（jsonb 读回来的文本，键的顺序和空白被
 * PostgreSQL 重排过），应用不再做业务。
 *
 * <p>它是应用层内部的返回值，不是接口的 DTO：Controller 对前者返回 201 和对象， 对后者返回存下的状态码和正文文本（Content-Type 是
 * application/json）。
 *
 * @param created 新建成功时的交易响应，返回存下的结果时为 null
 * @param storedStatus 存下的第一次的状态码，新建成功时为 null
 * @param storedBody 存下的第一次的响应正文（jsonb 读回来的文本），新建成功时为 null
 */
public record RecordTransactionResult(
    TransactionResponse created, Integer storedStatus, String storedBody) {

  /** 新建成功的分支。 */
  public static RecordTransactionResult created(TransactionResponse response) {
    return new RecordTransactionResult(response, null, null);
  }

  /** 返回存下的结果的分支（状态码一定是第一次的 201）。 */
  public static RecordTransactionResult stored(int status, String body) {
    return new RecordTransactionResult(null, status, body);
  }
}
