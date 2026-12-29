package io.github.cwowhappy.familyfinance.currency.infrastructure.client;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Frankfurter 的汇率网关（T-11，设计 5.2 节）：调 {@code GET /v2/rates?from=…&to=…&base=…&quotes=…}， 响应是数组、每项
 * {@code {date, base, quote, rate}}、{@code rate} 是 JSON 数字，直接反序列化成 {@link GatewayRate}（字段名一致，
 * {@code BigDecimal} 走十进制解析、位数不丢）。超时和状态码的处理在装配的 {@code RestClient} 上（连接 3 秒、读取 10 秒）。
 *
 * <p>解析失败、状态码不在 200 到 299、超时都翻译成 {@link ExchangeRateGatewayException}（原因带原来的异常）—— {@code
 * RestClient} 抛的 {@link RestClientException} 一族正好罩住这三种（ {@code ResourceAccessException} 是网络和超时、
 * {@code HttpServerErrorException} 是 5xx、解析失败也包在里面），捕获范围照 CUR-U11 试出来的写。 类本身不加 Spring 的注解：bean 由
 * {@code config/ExchangeConfig} 按 {@code app.exchange.provider} 装配（决策 04）。
 */
public class FrankfurterExchangeRateGateway implements ExchangeRateGateway {

  private static final String RATES_PATH = "/v2/rates";

  private final RestClient restClient;

  /** 用装配好的客户端构造（单元测试里传绑了 {@code MockRestServiceServer} 的）。 */
  public FrankfurterExchangeRateGateway(RestClient restClient) {
    this.restClient = restClient;
  }

  @Override
  public List<GatewayRate> fetch(
      LocalDate from, LocalDate to, String base, Collection<String> quotes) {
    if (quotes.isEmpty()) {
      return List.of();
    }
    try {
      GatewayRate[] rows =
          restClient
              .get()
              .uri(uriBuilder ->
                  uriBuilder
                      .path(RATES_PATH)
                      .queryParam("from", from.toString())
                      .queryParam("to", to.toString())
                      .queryParam("base", base)
                      // 数据源的 quotes 参数收逗号分隔的多个值
                      .queryParam("quotes", String.join(",", quotes))
                      .build())
              .retrieve()
              .body(GatewayRate[].class);
      // 200 但正文为空（body() 返回 null）或行里缺任何一个字段都按解析失败抛：
      // 不守卫的话 Arrays.stream 和排序的比较器会 NullPointerException，逃出下面的 catch——
      // 消费方（每日任务、账本设置的补拉）只捕获网关异常，按“本轮失败、下一轮再取”处理
      if (rows == null || hasAnIncompleteRow(rows)) {
        throw new ExchangeRateGatewayException("汇率数据源的响应解析不出来（" + base + "）", null);
      }
      // 按日期升序返回（区间里哪天没有发布的行就没有那天的行）
      return Arrays.stream(rows).sorted(Comparator.comparing(GatewayRate::date)).toList();
    } catch (RestClientException e) {
      throw new ExchangeRateGatewayException("汇率数据源暂时取不到（" + base + "）", e);
    }
  }

  /** 行是否缺字段（外部格式不全）：反序列化成 null 的 date、base、quote、rate 都算。 */
  private static boolean hasAnIncompleteRow(GatewayRate[] rows) {
    for (GatewayRate row : rows) {
      if (row == null
          || row.date() == null
          || row.base() == null
          || row.quote() == null
          || row.rate() == null) {
        return true;
      }
    }
    return false;
  }
}
