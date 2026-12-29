package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.dysmsapi20170525.models.SendSmsResponseBody;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 阿里云短信网关的参数映射、成功判定和异常翻译。用例是 VC-U06（需求第 10 条；补充说明第 11 条；决策 09；设计 1.4、5.3 节），见
 * test-cases/手机号与验证码.md。
 *
 * <p>SDK 调用收在窄接口 {@link AliyunSmsSender} 后面（真实现 {@link AliyunSdkSmsSender}），测试给它假实现（SDK
 * 的请求/响应对象用真类， 不打网络、不替身 SDK 的 Client、不引 WireMock）。缺配置时的那一条（WARN 加 SmsDeliveryException）是控制者的补充说明加的；
 * 真实现“缺配置构造不炸”的那一行是修复轮（评审 A 的轻微 2）加的。
 */
class AliyunSmsGatewayTest {

  /** 缺省的接入点（application.yml 里的缺省值；替身测试不打网络，它只是映射断言的期望值）。 */
  private static final String ENDPOINT = "https://dysmsapi.aliyuncs.com";

  /** 配置齐全的假值（只出现在测试里）。 */
  private static final SmsProperties PROPERTIES =
      new SmsProperties(
          "aliyun", ENDPOINT, "fake-access-key-id", "fake-access-key-secret", "假签名", "SMS_1234");

  /** 用例表的固定假号（夹具约定：139 开头的假号段），规范形式 E.164。 */
  private static final PhoneNumber PHONE = PhoneNumber.ofE164("+8613900000002");

  /** 按脚本返回响应或抛异常的窄接口假实现，收到的请求都记下来。 */
  private static final class ScriptedSender implements AliyunSmsSender {

    final List<SendSmsRequest> requests = new ArrayList<>();

    private SendSmsResponse nextResponse;

    private Exception nextFailure;

    ScriptedSender succeedsWith(String code) {
      this.nextResponse = new SendSmsResponse().setBody(new SendSmsResponseBody().setCode(code));
      return this;
    }

    ScriptedSender failsWith(Exception failure) {
      this.nextFailure = failure;
      return this;
    }

    @Override
    public SendSmsResponse send(SendSmsRequest request) throws Exception {
      requests.add(request);
      if (nextFailure != null) {
        throw nextFailure;
      }
      return nextResponse;
    }
  }

  /** 缺一个配置字段的情形：字段名和缺省成那个字段的属性。 */
  private record BlankFieldCase(String field, SmsProperties properties) {}

  @Test
  @DisplayName("Code=OK 不抛且请求映射正确，业务错误码和超时都翻成 SmsDeliveryException（VC-U06）")
  void mapsParametersAndTranslatesFailures() {
    // VC-U06（需求第 10 条；决策 09；设计 1.4 节）：成功判定是 Code="OK"；PhoneNumbers 是 E.164 形式，
    // SignName/TemplateCode 取自 SmsProperties，TemplateParam 是 {"code":"654321"} 的形状
    ScriptedSender ok = new ScriptedSender().succeedsWith("OK");
    new AliyunSmsGateway(PROPERTIES, ok).send(PHONE, "654321");

    SendSmsRequest request = ok.requests.get(0);
    assertThat(request.getPhoneNumbers()).isEqualTo("+8613900000002");
    assertThat(request.getSignName()).isEqualTo("假签名");
    assertThat(request.getTemplateCode()).isEqualTo("SMS_1234");
    assertThat(request.getTemplateParam()).isEqualTo("{\"code\":\"654321\"}");

    // 别的 Code 值（阿里云的业务错误码）翻成 SmsDeliveryException
    assertThatThrownBy(() ->
            new AliyunSmsGateway(
                    PROPERTIES, new ScriptedSender().succeedsWith("isv.BUSINESS_LIMIT_CONTROL"))
                .send(PHONE, "654321"))
        .isInstanceOf(SmsDeliveryException.class);

    // 超时（这里用 JDK 的超时异常代替 SDK 的网络异常）同样翻成 SmsDeliveryException
    assertThatThrownBy(() ->
            new AliyunSmsGateway(
                    PROPERTIES,
                    new ScriptedSender().failsWith(new SocketTimeoutException("timed out")))
                .send(PHONE, "654321"))
        .isInstanceOf(SmsDeliveryException.class)
        .hasCauseInstanceOf(SocketTimeoutException.class);
  }

  @Test
  @DisplayName("缺配置时构造照常成功，第一次 send 记 WARN（不含密钥的值）并抛 SmsDeliveryException")
  void missingConfigWarnsAndFailsOnFirstSend() {
    // 控制者的补充说明（设计 5.2 节末段）：accessKeyId、accessKeySecret、signName、templateCode 任一为空白时，
    // 网关不许在启动时炸——构造照常成功，第一次 send 记一条明确的 WARN 并抛 SmsDeliveryException。
    // 用表驱动逐个字段验；WARN 的内容里没有密钥的值
    List<BlankFieldCase> cases =
        List.of(
            new BlankFieldCase(
                "accessKeyId",
                new SmsProperties(
                    "aliyun", ENDPOINT, "", "fake-access-key-secret", "假签名", "SMS_1234")),
            new BlankFieldCase(
                "accessKeySecret",
                new SmsProperties(
                    "aliyun", ENDPOINT, "fake-access-key-id", "  ", "假签名", "SMS_1234")),
            new BlankFieldCase(
                "signName",
                new SmsProperties(
                    "aliyun",
                    ENDPOINT,
                    "fake-access-key-id",
                    "fake-access-key-secret",
                    "",
                    "SMS_1234")),
            new BlankFieldCase(
                "templateCode",
                new SmsProperties(
                    "aliyun",
                    ENDPOINT,
                    "fake-access-key-id",
                    "fake-access-key-secret",
                    "假签名",
                    null)));

    for (BlankFieldCase missing : cases) {
      // 构造照常成功（不抛）
      AliyunSmsGateway gateway =
          new AliyunSmsGateway(missing.properties(), new ScriptedSender().succeedsWith("OK"));
      try (TestLogs logs = TestLogs.capturing()) {
        assertThatThrownBy(() -> gateway.send(PHONE, "654321"))
            .as("缺 %s 时第一次 send", missing.field())
            .isInstanceOf(SmsDeliveryException.class);
        assertThat(logs.events())
            .as("缺 %s 时记一条 WARN", missing.field())
            .anySatisfy(event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(TestLogs.textOf(event))
                  .doesNotContain("fake-access-key-id")
                  .doesNotContain("fake-access-key-secret");
            });
      }
    }
  }

  @Test
  @DisplayName("缺配置时 SDK 真实现的构造也不炸（构造只装配参数，不打网络）")
  void realSdkSenderConstructsWithoutConfig() {
    // 评审 A 的轻微 2（A 路，2026-12-30 修复轮）：设计 5.2 节“缺配置不拦住启动”对真实现同样成立——
    // SDK 的 Client 构造只是装配参数、不碰网络（反编译核过构造路径，跑过确认）；SendSms 的调用才会出网
    assertThatCode(
            () -> new AliyunSdkSmsSender(new SmsProperties("aliyun", ENDPOINT, "", "", "", "")))
        .doesNotThrowAnyException();
  }
}
