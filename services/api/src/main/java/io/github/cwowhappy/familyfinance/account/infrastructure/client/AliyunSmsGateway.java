package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 阿里云短信的网关（决策 09，T-21，设计 1.4、5.1 节）：调 {@code SendSms} 发一条验证码短信，同步调用、单次（没有批量）。
 *
 * <p>SDK 的调用收在窄接口 {@link AliyunSmsSender} 后面（真实现 {@link AliyunSdkSmsSender} 由 {@code SmsConfig}
 * 装配传入，SDK 的 {@code Client} 不出现在这个类里）：测试替换的是它（用例 VC-U06 的造法）。 响应 {@code Code="OK"}
 * 算成功，其余的值和超时、异常都翻成 {@link SmsDeliveryException}。
 *
 * <p>缺配置不在启动时炸（设计 5.2 节末段，替身模式下这个类根本不装配）：任一发信字段为空白时构造照常成功， 第一次 {@code send} 记一条明确的 WARN（不含密钥的值）并抛
 * {@link SmsDeliveryException}。
 */
public class AliyunSmsGateway implements SmsGateway {

  private static final Logger log = LoggerFactory.getLogger(AliyunSmsGateway.class);

  /** 阿里云的成功判定：响应的 Code 是这个值才算发出去了（设计 1.4 节）。 */
  private static final String SUCCESS_CODE = "OK";

  private final SmsProperties properties;

  private final AliyunSmsSender sender;

  /** SDK 的真实现由装配传入（{@code SmsConfig}），测试传窄接口的假实现（不打网络）。 */
  public AliyunSmsGateway(SmsProperties properties, AliyunSmsSender sender) {
    this.properties = properties;
    this.sender = sender;
  }

  @Override
  public void send(PhoneNumber to, String code) {
    if (isBlank(properties.accessKeyId())
        || isBlank(properties.accessKeySecret())
        || isBlank(properties.signName())
        || isBlank(properties.templateCode())) {
      // WARN 里只有缺的是哪一类配置，没有密钥的值（安全设计第 9 章）
      log.warn(
          "短信网关缺配置：app.sms 的 access-key-id、access-key-secret、sign-name、template-code "
              + "至少一项为空，无法发送验证码短信（替身模式下不会装配本网关，检查环境变量 ALIYUN_SMS_ACCESS_KEY_ID、"
              + "ALIYUN_SMS_ACCESS_KEY_SECRET、APP_SMS_SIGN_NAME、APP_SMS_TEMPLATE_CODE）");
      throw new SmsDeliveryException();
    }
    SendSmsRequest request =
        new SendSmsRequest()
            .setPhoneNumbers(to.value())
            .setSignName(properties.signName())
            .setTemplateCode(properties.templateCode())
            // 模板参数的形状照设计 1.4 节：{"code":"123456"}
            .setTemplateParam("{\"code\":\"" + code + "\"}");
    SendSmsResponse response;
    try {
      response = sender.send(request);
    } catch (Exception e) {
      // 超时、SDK 的异常：照 F-005 的口径失败记 WARN 带异常对象，靠用户重试，不做进程内重试
      log.warn("调用阿里云短信失败（号码 {}）", to, e);
      throw new SmsDeliveryException(e);
    }
    String respondedCode = response.getBody() != null ? response.getBody().getCode() : null;
    if (!SUCCESS_CODE.equals(respondedCode)) {
      log.warn("阿里云短信返回失败：Code={}", respondedCode);
      throw new SmsDeliveryException();
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
