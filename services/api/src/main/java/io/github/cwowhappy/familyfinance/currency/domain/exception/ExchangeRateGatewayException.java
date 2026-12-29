package io.github.cwowhappy.familyfinance.currency.domain.exception;

/**
 * 汇率数据源暂时取不到的异常（设计 5.2 节）：超时（连接或读取）、响应的状态码不在 200 到 299、 正文解析不出来，都算这一种——外部数据源不可用或回的格式不对，
 * 调用方按“本轮失败、下一轮再取”处理（每日任务记 WARN、账本设置的补拉只记日志，需求第 16 条）。
 *
 * <p>它继承 {@link RuntimeException} 而不是 {@code DomainException}：这不是业务错误（业务错误才由接口层兜成 422），抛到最外面兜成 500
 * 是对的。
 */
public class ExchangeRateGatewayException extends RuntimeException {

  /** 一句中文说明加原因；原因在本地造不出来（固定表里没有的币种对）时为空。 */
  public ExchangeRateGatewayException(String message, Throwable cause) {
    super(message, cause);
  }
}
