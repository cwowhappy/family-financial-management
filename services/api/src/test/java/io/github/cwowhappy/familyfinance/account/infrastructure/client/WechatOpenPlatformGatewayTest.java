package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * 微信开放平台的真实网关：授权地址的参数形状、code 换 openid 的提取与失败分支（决策 09，设计 1.4、5.3 节）。 用例是 BND-U05，见
 * test-cases/绑定与解绑.md 第 1 章。
 *
 * <p>出网用 {@code MockRestServiceServer} 绑到 {@code RestClient.Builder} 上（照 Frankfurter 网关的先例），
 * 单元测试不碰网络。查询参数逐个用 {@code queryParam} 匹配，不写死整串的次序；失败分支的 WARN 用 {@code TestLogs} 钉住——日志里没有 secret 和
 * code 的值 （URL 里有 secret，异常消息里有 URL，所以只打 errcode 或异常的类名）。
 */
class WechatOpenPlatformGatewayTest {

  private static final String APP_ID = "wx-unit-test-app-id";

  private static final String APP_SECRET = "unit-test-app-secret";

  private static final String PUBLIC_BASE_URL = "http://localhost:3000";

  /** 网关和替身服务器的一套：替身绑在 {@code RestClient.Builder} 上，网关用同一个 builder 建出来的客户端。 */
  private record Fixture(WechatOpenPlatformGateway gateway, MockRestServiceServer server) {}

  private static Fixture fixture() {
    WechatProperties properties =
        new WechatProperties("wechat", APP_ID, APP_SECRET, PUBLIC_BASE_URL);
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    return new Fixture(new WechatOpenPlatformGateway(properties, builder.build()), server);
  }

  @Test
  @DisplayName("授权地址的参数形状：appid、编码后的回调地址、response_type、scope、state、#wechat_redirect（BND-U05）")
  void authorizationUrlCarriesTheDocumentedParameters() {
    // BND-U05（需求第 17 条；决策 09；设计 1.4 节）：形状照微信开放平台网站应用的官方文档；
    // 回调地址是本站的 /api/v1/auth/wechat/callback，整套环境里 /api 由入口反代到接口服务
    Fixture fixture = fixture();

    String url = fixture.gateway().authorizationUrl("state-abc");

    assertThat(url)
        .isEqualTo(
            "https://open.weixin.qq.com/connect/qrconnect?appid="
                + APP_ID
                + "&redirect_uri="
                + "http%3A%2F%2Flocalhost%3A3000%2Fapi%2Fv1%2Fauth%2Fwechat%2Fcallback"
                + "&response_type=code&scope=snsapi_login&state=state-abc#wechat_redirect");
  }

  @Test
  @DisplayName("换 openid：GET /sns/oauth2/access_token 带四样参数，响应里的 openid 取出来（BND-U05）")
  void exchangeOpenidExtractsTheOpenid() {
    // BND-U05：errcode 为 0、openid 在响应里 → Optional.of("oX-1")
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andExpect(method(HttpMethod.GET))
        .andExpect(queryParam("appid", APP_ID))
        .andExpect(queryParam("secret", APP_SECRET))
        .andExpect(queryParam("code", "wechat-code-1"))
        .andExpect(queryParam("grant_type", "authorization_code"))
        .andRespond(
            withSuccess(
                """
                {"access_token":"t","openid":"oX-1","errcode":0}
                """,
                MediaType.APPLICATION_JSON));

    Optional<String> openid = fixture.gateway().exchangeOpenid("wechat-code-1");

    assertThat(openid).hasValue("oX-1");
    fixture.server().verify();
  }

  @Test
  @DisplayName("errcode 非 0（40029 无效 code、40163 已用过）返回 empty 并记 WARN（BND-U05）")
  void nonZeroErrcodeReturnsEmptyAndWarns() {
    // BND-U05：40029（无效 code）、40163（code 已用过）是微信错误码表里回调路径的两个高频取值
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(
            withSuccess(
                "{\"errcode\":40029,\"errmsg\":\"invalid code\"}", MediaType.APPLICATION_JSON));
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(
            withSuccess(
                "{\"errcode\":40163,\"errmsg\":\"code been used\"}", MediaType.APPLICATION_JSON));

    List<ILoggingEvent> logs;
    try (TestLogs captured = TestLogs.capturing()) {
      assertThat(fixture.gateway().exchangeOpenid("wechat-code-2")).isEmpty();
      assertThat(fixture.gateway().exchangeOpenid("wechat-code-3")).isEmpty();
      logs = captured.events();
    }

    assertThat(logs).as("防“空捕获假通过”").isNotEmpty();
    assertThat(logs)
        .as("失败记 WARN（带 errcode，不带 URL、code 和 secret）")
        .anySatisfy(event -> assertThat(TestLogs.textOf(event)).contains("40029"))
        .anySatisfy(event -> assertThat(TestLogs.textOf(event)).contains("40163"));
    for (String secret : List.of(APP_SECRET, "wechat-code-2", "wechat-code-3", "access_token")) {
      assertThat(logs)
          .as("日志里没有 %s", secret)
          .allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(secret));
    }
    fixture.server().verify();
  }

  @Test
  @DisplayName("防御分支：errcode 缺省按成功、errcode 0 缺 openid、200 空正文都按失败处理（修复轮）")
  void defensiveResponseShapesAreHandled() {
    // 用例编号之外的防御分支（修复轮，控制者从覆盖率报告点名）：响应形状的三条分支。
    // 如果实现错了会红：errcode 缺省当成失败会把真实的 openid 拒掉（第一行 empty）；
    // errcode 0 缺 openid 或空正文不拦的话会 NPE（response/openid 解引用），empty 断言之前就红。
    // 替身的期望要在发请求之前全部声明（照 Frankfurter 网关测试的纪律），按次序消费
    Fixture fixture = fixture();
    // errcode 缺省（响应只有 openid）：按成功处理
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(withSuccess("{\"openid\":\"oX-2\"}", MediaType.APPLICATION_JSON));
    // errcode 0 但缺 openid、200 但没有正文：都 empty 加 WARN（正文为空时 body() 返回 null）
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(withSuccess("{\"errcode\":0}", MediaType.APPLICATION_JSON));
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

    assertThat(fixture.gateway().exchangeOpenid("wechat-code-5"))
        .as("errcode 为空按成功")
        .hasValue("oX-2");

    List<ILoggingEvent> logs;
    try (TestLogs captured = TestLogs.capturing()) {
      assertThat(fixture.gateway().exchangeOpenid("wechat-code-6")).isEmpty();
      assertThat(fixture.gateway().exchangeOpenid("wechat-code-7")).isEmpty();
      logs = captured.events();
    }

    assertThat(logs).as("防“空捕获假通过”").isNotEmpty();
    assertThat(logs)
        .as("缺 openid 的 WARN 带 errcode=0，空正文的 WARN 带“响应为空”")
        .anySatisfy(event -> assertThat(TestLogs.textOf(event)).contains("errcode=0"))
        .anySatisfy(event -> assertThat(TestLogs.textOf(event)).contains("响应为空"));
    for (String secret : List.of(APP_SECRET, "wechat-code-6", "wechat-code-7")) {
      assertThat(logs)
          .as("日志里没有 %s", secret)
          .allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(secret));
    }
    fixture.server().verify();
  }

  @Test
  @DisplayName("超时返回 empty 并记 WARN，WARN 里只有异常的类名（BND-U05）")
  void timeoutReturnsEmptyAndWarnsWithoutUrlOrSecret() {
    // BND-U05：超时由 RestClient 包成 ResourceAccessException（RestClientException 一族），网关按族捕获；
    // 异常消息里有带 secret 的 URL——WARN 只打异常的类名，不打消息
    Fixture fixture = fixture();
    fixture
        .server()
        .expect(requestTo(containsString("/sns/oauth2/access_token")))
        .andRespond(withException(new SocketTimeoutException("Read timed out")));

    List<ILoggingEvent> logs;
    try (TestLogs captured = TestLogs.capturing()) {
      assertThat(fixture.gateway().exchangeOpenid("wechat-code-4")).isEmpty();
      logs = captured.events();
    }

    assertThat(logs).as("防“空捕获假通过”").isNotEmpty();
    assertThat(logs)
        .as("WARN 带异常的类名")
        .anySatisfy(
            event -> assertThat(TestLogs.textOf(event)).contains("ResourceAccessException"));
    for (String secret :
        List.of(APP_SECRET, "wechat-code-4", "sns/oauth2/access_token", "api.weixin.qq.com")) {
      assertThat(logs)
          .as("日志里没有 %s（URL 里有 secret，不打 URL 也不打消息）", secret)
          .allSatisfy(event -> assertThat(TestLogs.textOf(event)).doesNotContain(secret));
    }
    fixture.server().verify();
  }
}
