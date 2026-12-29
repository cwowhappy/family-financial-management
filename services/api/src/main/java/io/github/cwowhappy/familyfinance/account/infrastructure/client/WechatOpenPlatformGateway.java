package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import io.github.cwowhappy.familyfinance.account.domain.WechatGateway;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 微信开放平台的真实网关（决策 09，设计 1.4、5.1 节）：两个 HTTP 调用用 Spring 自带的 {@code RestClient} （不引微信的 SDK，和 F-005
 * 调汇率同一条路）。{@code authorizationUrl} 是纯字符串拼接不出网； {@code exchangeOpenid} 出网一次，超时的处理在装配的 {@code
 * RestClient} 上（连接 3 秒、读取 5 秒，见 {@code WechatConfig}）。
 *
 * <p>失败（errcode 非 0、响应缺 openid、超时和其它 {@code RestClientException}）返回 empty 并记 WARN——
 * 回调路径上“换不到”要转成重定向的失败提示（设计 2.2 节），不是错误响应；失败靠用户重试，不做进程内重试。 WARN 里不打 URL（里面有 secret）、不打 code、不打
 * secret，只打 errcode/errmsg 或异常的类名。 类本身不加 Spring 的注解：bean 由 {@code config/WechatConfig} 按 {@code
 * app.wechat.provider} 装配（决策 08）。
 */
public class WechatOpenPlatformGateway implements WechatGateway {

  private static final Logger log = LoggerFactory.getLogger(WechatOpenPlatformGateway.class);

  /** 网站应用授权跳转页的地址（参数与形状照微信开放平台的官方文档）。 */
  private static final String AUTHORIZE_URL = "https://open.weixin.qq.com/connect/qrconnect";

  /** 授权回调的路径（整套环境里 /api 由入口反代到接口服务）。 */
  private static final String CALLBACK_PATH = "/api/v1/auth/wechat/callback";

  /** 换 openid 的接口路径（基地址在装配的 RestClient 上：https://api.weixin.qq.com）。 */
  private static final String ACCESS_TOKEN_PATH = "/sns/oauth2/access_token";

  private final WechatProperties properties;

  private final RestClient restClient;

  /** 用装配好的客户端构造（单元测试里传绑了 {@code MockRestServiceServer} 的）。 */
  public WechatOpenPlatformGateway(WechatProperties properties, RestClient restClient) {
    this.properties = properties;
    this.restClient = restClient;
  }

  @Override
  public String authorizationUrl(String state) {
    String redirectUri =
        URLEncoder.encode(properties.publicBaseUrl() + CALLBACK_PATH, StandardCharsets.UTF_8);
    return AUTHORIZE_URL
        + "?appid="
        + properties.appId()
        + "&redirect_uri="
        + redirectUri
        + "&response_type=code&scope=snsapi_login&state="
        + state
        + "#wechat_redirect";
  }

  @Override
  public Optional<String> exchangeOpenid(String code) {
    AccessTokenResponse response;
    try {
      response =
          restClient
              .get()
              .uri(uriBuilder ->
                  uriBuilder
                      .path(ACCESS_TOKEN_PATH)
                      .queryParam("appid", properties.appId())
                      .queryParam("secret", properties.appSecret())
                      .queryParam("code", code)
                      .queryParam("grant_type", "authorization_code")
                      .build())
              .retrieve()
              .body(AccessTokenResponse.class);
    } catch (RestClientException e) {
      // 超时和其它的出网失败（ResourceAccessException 是一族）：WARN 只打异常的类名——
      // 异常的消息里有带 secret 的完整 URL，不打消息
      log.warn("微信的 code 换 openid 请求失败：{}", e.getClass().getSimpleName());
      return Optional.empty();
    }
    if (response == null
        || (response.errcode() != null && response.errcode() != 0)
        || response.openid() == null) {
      // errcode 非 0（40029 无效 code、40163 已用过，微信的错误码表）或响应缺 openid 都按失败处理；
      // WARN 打 errcode 和 errmsg，不打 URL、code 和 secret
      log.warn(
          "微信的 code 换 openid 没有成功：errcode={}, errmsg={}",
          response == null ? "响应为空" : response.errcode(),
          response == null ? "" : response.errmsg());
      return Optional.empty();
    }
    return Optional.of(response.openid());
  }

  /** 换 openid 接口的响应形状：成功时有 openid 和 access_token，失败时有 errcode 和 errmsg。 */
  private record AccessTokenResponse(String openid, Integer errcode, String errmsg) {}
}
