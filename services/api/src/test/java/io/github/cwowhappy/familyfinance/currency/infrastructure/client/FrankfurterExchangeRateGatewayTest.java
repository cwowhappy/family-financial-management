package io.github.cwowhappy.familyfinance.currency.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Frankfurter 出网网关（{@link FrankfurterExchangeRateGateway}）。 用例是 CUR-U10、CUR-U11，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.2 节。
 *
 * <p>替身用 {@code MockRestServiceServer} 绑到 {@code RestClient.Builder} 上（测试规范第 49 行），单元测试不碰网络。
 * 查询参数逐个用 {@code queryParam} 匹配，不写死整串的次序；替身服务器的期望要在发请求之前全部声明，按次序消费。
 */
class FrankfurterExchangeRateGatewayTest {

  /** 网关和替身服务器的一套：替身绑在 {@code RestClient.Builder} 上，网关用同一个 builder 建出来的客户端。 */
  private record Fixture(FrankfurterExchangeRateGateway gateway, MockRestServiceServer server) {}

  private static Fixture fixture() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    return new Fixture(new FrankfurterExchangeRateGateway(builder.build()), server);
  }

  @Test
  @DisplayName("数组响应逐项反序列化：rate 是 BigDecimal(\"7.2\")（十进制解析、位数不丢），多天按日期升序（CUR-U10）")
  void parsesArrayResponseWithDecimalRates() {
    // CUR-U10（T-11；设计 5.2 节）：响应是数组、rate 是 JSON 数字，反序列化到 BigDecimal 走十进制解析
    Fixture fixture = fixture();
    // 一天的响应
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andExpect(method(HttpMethod.GET))
        .andExpect(queryParam("from", "2026-12-29"))
        .andExpect(queryParam("to", "2026-12-29"))
        .andExpect(queryParam("base", "USD"))
        .andExpect(queryParam("quotes", "CNY"))
        .andRespond(
            withSuccess(
                """
                [{"date":"2026-12-29","base":"USD","quote":"CNY","rate":7.2}]
                """,
                MediaType.APPLICATION_JSON));
    // 多天的响应：替身故意把 12-28 放在中间、12-27 放在最后
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andExpect(queryParam("from", "2026-12-26"))
        .andExpect(queryParam("to", "2026-12-29"))
        .andRespond(
            withSuccess(
                """
                [{"date":"2026-12-29","base":"USD","quote":"CNY","rate":7.2},
                 {"date":"2026-12-28","base":"USD","quote":"CNY","rate":7.19},
                 {"date":"2026-12-27","base":"USD","quote":"CNY","rate":7.18}]
                """,
                MediaType.APPLICATION_JSON));

    List<GatewayRate> singleDay =
        fixture
            .gateway()
            .fetch(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY"));
    assertThat(singleDay).hasSize(1);
    assertThat(singleDay.get(0).date()).isEqualTo(LocalDate.of(2026, 12, 29));
    assertThat(singleDay.get(0).base()).isEqualTo("USD");
    assertThat(singleDay.get(0).quote()).isEqualTo("CNY");
    // 连位数一起比：JSON 数字 7.2 落到 BigDecimal("7.2")，没经过浮点
    assertThat(singleDay.get(0).rate()).isEqualTo(new BigDecimal("7.2"));

    List<GatewayRate> multipleDays =
        fixture
            .gateway()
            .fetch(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY"));
    assertThat(multipleDays)
        .extracting(GatewayRate::date)
        .containsExactly(
            LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 29));
    fixture.server().verify();
  }

  @Test
  @DisplayName("多个 quotes 用逗号连接成一个查询参数")
  void joinsMultipleQuotesWithComma() {
    // 设计 5.2 节核实的请求形状：quotes 多个值用逗号连接（base=源币种&quotes=在用的各个本位币，决策 01）。
    // 用 List 固定迭代次序——逗号连接按集合的迭代次序，替身对次序本身不作要求
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andExpect(queryParam("base", "USD"))
        .andExpect(queryParam("quotes", "CNY,HKD"))
        .andRespond(
            withSuccess(
                """
                [{"date":"2026-12-29","base":"USD","quote":"CNY","rate":7.2},
                 {"date":"2026-12-29","base":"USD","quote":"HKD","rate":7.8}]
                """,
                MediaType.APPLICATION_JSON));

    List<GatewayRate> rows =
        fixture
            .gateway()
            .fetch(
                LocalDate.of(2026, 12, 29),
                LocalDate.of(2026, 12, 29),
                "USD",
                List.of("CNY", "HKD"));

    assertThat(rows).hasSize(2);
    fixture.server().verify();
  }

  @Test
  @DisplayName("超时、500、正文不是数组都翻译成同一个网关异常（CUR-U11）")
  void translatesFailuresIntoGatewayException() {
    // CUR-U11（设计 5.2 节）：解析失败、状态码不在 200 到 299、超时同一个异常，原因带原来的异常。
    // 三种替身响应在 RestClient 层各冒出来的异常类钉在断言里——网关捕获范围照这里写
    Fixture fixture = fixture();

    // 读取超时：RestClient 把 IOException 包成 ResourceAccessException
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andRespond(withException(new SocketTimeoutException("Read timed out")));
    // 500：retrieve 的默认状态处理抛 HttpServerErrorException（RestClientException 一族）
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    // 200 但正文是 JSON 对象不是数组：响应体反序列化失败，RestClient 包成 RestClientException
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andRespond(
            withSuccess(
                """
                {"date":"2026-12-29","base":"USD","quote":"CNY","rate":7.2}
                """,
                MediaType.APPLICATION_JSON));

    assertThatThrownBy(() ->
            fixture
                .gateway()
                .fetch(
                    LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY")))
        .as("读取超时")
        .isInstanceOf(ExchangeRateGatewayException.class)
        .hasCauseInstanceOf(ResourceAccessException.class)
        .hasRootCauseInstanceOf(SocketTimeoutException.class);
    assertThatThrownBy(() ->
            fixture
                .gateway()
                .fetch(
                    LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY")))
        .as("服务端 500")
        .isInstanceOf(ExchangeRateGatewayException.class)
        .hasCauseInstanceOf(HttpServerErrorException.class);
    assertThatThrownBy(() ->
            fixture
                .gateway()
                .fetch(
                    LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY")))
        .as("正文不是数组")
        .isInstanceOf(ExchangeRateGatewayException.class)
        .hasCauseInstanceOf(RestClientException.class);

    fixture.server().verify();
  }

  @Test
  @DisplayName("200 但正文为空也翻译成网关异常（解析失败的一种）")
  void translatesEmptyBodyIntoGatewayException() {
    // 评审补充（设计 5.2 节）：数据源回 200 但正文为空时 body() 返回 null——
    // 不守卫的话 Arrays.stream 会 NPE，而 Task 6 的补拉只捕获网关异常
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

    assertThatThrownBy(() ->
            fixture
                .gateway()
                .fetch(
                    LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY")))
        .as("正文为空")
        .isInstanceOf(ExchangeRateGatewayException.class);
    fixture.server().verify();
  }

  @Test
  @DisplayName("行里缺字段（date 反序列化成 null）也按解析失败翻译成网关异常")
  void translatesIncompleteRowsIntoGatewayException() {
    // 评审补充（设计 5.2 节）：行缺 date 时 Comparator.comparing(GatewayRate::date) 会 NPE——
    // 字段不全的行按解析失败抛，不让 NullPointerException 逃出网关
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/v2/rates")))
        .andRespond(
            withSuccess(
                """
                [{"base":"USD","quote":"CNY","rate":7.2}]
                """,
                MediaType.APPLICATION_JSON));

    assertThatThrownBy(() ->
            fixture
                .gateway()
                .fetch(
                    LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of("CNY")))
        .as("行缺 date")
        .isInstanceOf(ExchangeRateGatewayException.class);
    fixture.server().verify();
  }

  @Test
  @DisplayName("quotes 为空时直接返回空列表，不发请求")
  void emptyQuotesShortCircuits() {
    Fixture fixture = fixture();

    List<GatewayRate> rows =
        fixture
            .gateway()
            .fetch(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), "USD", Set.of());

    assertThat(rows).isEmpty();
    fixture.server().verify();
  }
}
