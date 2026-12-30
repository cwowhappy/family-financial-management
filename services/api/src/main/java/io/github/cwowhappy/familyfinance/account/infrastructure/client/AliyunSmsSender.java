package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;

/**
 * 阿里云短信 SDK 调用的窄接口：测试替换的点（用例 VC-U06 的造法），SDK 的 {@code Client} 不出现在 {@link AliyunSmsGateway} 和
 * {@code SmsConfig} 的外面。
 */
public interface AliyunSmsSender {

  /** 发一条 {@code SendSms} 请求；SDK 的异常（超时、网络）照声明上抛，翻译成领域异常在网关里做。 */
  SendSmsResponse send(SendSmsRequest request) throws Exception;
}
