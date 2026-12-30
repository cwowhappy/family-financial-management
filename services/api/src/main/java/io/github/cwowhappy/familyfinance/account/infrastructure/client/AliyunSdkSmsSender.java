package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.teaopenapi.models.Config;

/**
 * 阿里云短信 SDK 的真实现：在这里建 SDK 的 {@link Config} 和 {@link Client}（endpoint、AccessKey 的装配都在这里），实现窄接口的那一次
 * {@code SendSms} 调用。
 *
 * <p>缺配置（{@code app.sms} 的四个发信键任一空白）时构造<b>不炸</b>——这是设计 5.2 节的要求：真实的网关忘配 AccessKey
 * 不拦住启动，在第一次发码时收到明确的 WARN（{@code AliyunSmsGateway} 里）并按发送失败处理。 构造只是装配 SDK 的客户端参数，不打网络。
 */
public final class AliyunSdkSmsSender implements AliyunSmsSender {

  private final Client client;

  /** 装配用（{@code SmsConfig} 的 aliyun 分支）：接入点从配置读（决策 09 的口子，真实网关也可指到别处）。 */
  public AliyunSdkSmsSender(SmsProperties properties) {
    Config config =
        new Config()
            .setAccessKeyId(properties.accessKeyId())
            .setAccessKeySecret(properties.accessKeySecret())
            .setEndpoint(properties.endpoint());
    try {
      this.client = new Client(config);
    } catch (Exception e) {
      throw new IllegalStateException("阿里云短信的 SDK 客户端创建失败", e);
    }
  }

  @Override
  public SendSmsResponse send(SendSmsRequest request) throws Exception {
    return client.sendSms(request);
  }
}
