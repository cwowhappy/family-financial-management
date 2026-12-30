package io.github.cwowhappy.familyfinance.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/**
 * 测试用的“已绑定微信的账号”（夹具约定的造法）：发起授权 → 从授权地址里解析 code、state → 不带会话调回调，三步都走接口 （test-cases/绑定与解绑.md 第 3
 * 章的约定，回调不带 Cookie 是 BND-I14 钉住的前提）。
 *
 * <p>不是 Spring 的 bean：用例拿端口和 ObjectMapper 自建（{@code BoundPhoneAccounts} 同款的组装方式），
 * 请求发到测试实例的服务端口。回调的地址和解析出的 code、state 也给并发用例（BND-C02）各取各的用。
 */
public final class BoundWechatAccounts {

  /** 替身网关的测试授权码前缀（FixedWechatGateway 只认 test- 开头的 code）。 */
  public static final String TEST_CODE_PREFIX = "test-";

  private final TestAccounts testAccounts;

  private final TestRequests requests;

  private final ObjectMapper objectMapper;

  public BoundWechatAccounts(
      TestAccounts testAccounts, TestRequests requests, ObjectMapper objectMapper) {
    this.testAccounts = testAccounts;
    this.requests = requests;
    this.objectMapper = objectMapper;
  }

  /** 注册一个账号并绑定微信：发起授权、解析参数、回调三步都走接口（回调不带 Cookie）。 */
  public TestAccounts.TestAccount create(String username) throws IOException, InterruptedException {
    TestAccounts.TestAccount account = testAccounts.create(username);
    bind(account);
    return account;
  }

  /** 给一个已有账号绑定微信（重新绑定的用例用）。 */
  public void bind(TestAccounts.TestAccount account) throws IOException, InterruptedException {
    Authorization authorization = start(account);
    HttpResponse<String> callback = callback(authorization.code(), authorization.state());
    assertThat(callback.statusCode()).as("回调应该 302：%s", callback.headers()).isEqualTo(302);
    assertThat(callback.headers().firstValue("Location").orElse(""))
        .as("回调应该绑定成功：%s", callback.headers())
        .endsWith("/settings/account?wechat=bound");
  }

  /** 发起授权：POST 无正文，从响应的授权地址里解析出替身的 code（test-<state>）和 state。 */
  public Authorization start(TestAccounts.TestAccount account)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        requests.postNoBody(AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, account.token());
    assertThat(response.statusCode()).as("发起授权应该成功：%s", response.body()).isEqualTo(200);
    String url = objectMapper.readValue(response.body(), AuthorizationUrl.class).authorizationUrl();
    return Authorization.of(url);
  }

  /** 调微信的回调：不带会话 Cookie（公开路径，BND-I14 钉住的前提）。 */
  public HttpResponse<String> callback(String code, String state)
      throws IOException, InterruptedException {
    return requests.getNoCookie(
        AccountSecurityController.PATH_WECHAT_CALLBACK
            + "?code="
            + urlEncode(code)
            + "&state="
            + urlEncode(state));
  }

  /** 当前用户的资料。 */
  public UserResponse me(TestAccounts.TestAccount account)
      throws IOException, InterruptedException {
    HttpResponse<String> response = requests.getWithCookie("/api/v1/users/me", account.token());
    assertThat(response.statusCode()).as("当前用户应该 200：%s", response.body()).isEqualTo(200);
    return objectMapper.readValue(response.body(), UserResponse.class);
  }

  /** 授权地址里的两个参数：code 和 state。 */
  public record Authorization(String code, String state) {

    /** 从替身（或真实）授权地址里解析出 code 和 state。 */
    public static Authorization of(String authorizationUrl) {
      String query = URI.create(authorizationUrl).getRawQuery();
      Map<String, String> params = new LinkedHashMap<>();
      for (String pair : query.split("&")) {
        int eq = pair.indexOf('=');
        params.put(pair.substring(0, eq), pair.substring(eq + 1));
      }
      String code = params.get("code");
      String state = params.get("state");
      if (code == null || state == null) {
        throw new IllegalStateException("授权地址里没有 code 或 state：" + authorizationUrl);
      }
      return new Authorization(code, state);
    }
  }

  /** 查询参数的百分号编码（回调地址的查询串里不用手拼保留字符）。 */
  private static String urlEncode(String value) {
    return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
  }

  /** 发起授权接口的响应形状（不引主代码的 DTO，测试自己声明）。 */
  private record AuthorizationUrl(String authorizationUrl) {}
}
