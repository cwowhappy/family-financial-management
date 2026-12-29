package io.github.cwowhappy.familyfinance.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.api.TestSmsController;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/**
 * 测试用的“已绑定手机号的用户”（夹具约定的乙）：发码、经测试取码接口取码、绑定三步都走接口（test-cases/绑定与解绑.md 夹具的约定）， 找回密码等后面任务的用例造乙也用它。
 *
 * <p>不是 Spring 的 bean：用例拿端口和 ObjectMapper 自建（{@code TestRequests} 同款的组装方式）， 请求发到测试实例的服务端口。造好的账号用
 * {@link TestAccounts.TestAccount#token()} 设会话 Cookie、用 {@link TestAccounts.TestAccount#password()}
 * 调解绑这类要口令的接口。
 */
public final class BoundPhoneAccounts {

  /** 夹具约定的乙的号码（139 开头的假号段）。 */
  public static final String YI_PHONE = "13900000001";

  private final TestAccounts testAccounts;

  private final TestRequests requests;

  private final ObjectMapper objectMapper;

  public BoundPhoneAccounts(
      TestAccounts testAccounts, TestRequests requests, ObjectMapper objectMapper) {
    this.testAccounts = testAccounts;
    this.requests = requests;
    this.objectMapper = objectMapper;
  }

  /**
   * 经接口造一个绑定了 {@code phone} 的账号：注册口令已知的账号，然后发码 → 取码 → 绑定三步都走接口。 手机号传 11 位（{@code +86} 的形式是存库和响应里的
   * E.164，不是入参；发码接口的 {@code @Pattern} 只收 11 位）。
   *
   * @return 造好的账号：会话、口令都在，绑定的时刻是调用时的时钟（集成测试里是拨好的 {@code TestClock}）
   */
  public TestAccounts.TestAccount create(String username, String phone)
      throws IOException, InterruptedException {
    TestAccounts.TestAccount account = testAccounts.create(username);

    HttpResponse<String> sent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE,
            account.token(),
            IntegrationHttp.json(Map.of("phone", phone)));
    assertThat(sent.statusCode()).as("发码应该成功：%s", sent.body()).isEqualTo(200);

    String code = latestCode(account, phone);

    HttpResponse<String> bound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE,
            account.token(),
            IntegrationHttp.json(Map.of("phone", phone, "code", code)));
    assertThat(bound.statusCode()).as("绑定应该成功：%s", bound.body()).isEqualTo(200);
    assertThat(readUser(bound).phone())
        .as("绑定的响应应该带完整号码：%s", bound.body())
        .isEqualTo("+86" + phone.trim());
    return account;
  }

  /** 造夹具约定的乙（绑定了 13900000001）。 */
  public TestAccounts.TestAccount createYi(String username)
      throws IOException, InterruptedException {
    return create(username, YI_PHONE);
  }

  /** 经测试取码接口拿这个号码最近发出的验证码（查询串传 11 位或 +86 形式都行，服务端规范化）。 */
  public String latestCode(TestAccounts.TestAccount account, String phone)
      throws IOException, InterruptedException {
    HttpResponse<String> response =
        requests.getWithCookie(TestSmsController.PATH + "?phone=" + phone, account.token());
    assertThat(response.statusCode()).as("取码应该成功：%s", response.body()).isEqualTo(200);
    return objectMapper.readValue(response.body(), LatestCode.class).code();
  }

  private UserResponse readUser(HttpResponse<String> response) {
    return objectMapper.readValue(response.body(), UserResponse.class);
  }

  /** 测试取码接口的响应形状（不引主代码的 DTO，测试自己声明）。 */
  private record LatestCode(String code) {}
}
