package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短信网关的配置（决策 08、09，设计 5.2 节）：用哪个提供者（{@code aliyun} 真实、{@code fixed} 替身）、
 * 阿里云的接入点和发信的四样（AccessKey、签名、模板）。环境变量 {@code APP_SMS_*} 经宽松绑定覆盖； {@code ALIYUN_SMS_ACCESS_KEY_*}
 * 不是属性名的宽松形式，经 application.yml 的占位符进来（缺省为空—— 缺省不能省，否则环境变量没设时上下文起不来）。缺配置不许在启动时炸（替身模式下真实网关的 bean
 * 根本不装配）： {@code AliyunSmsGateway} 第一次发送时才报出来（设计 5.2 节）。
 */
@ConfigurationProperties("app.sms")
public record SmsProperties(
    String provider,
    String endpoint,
    String accessKeyId,
    String accessKeySecret,
    String signName,
    String templateCode) {

  /**
   * 不输出 AccessKeySecret 的值（CLAUDE.md：密钥不进日志——record 的缺省 {@code toString} 会把整个字段打出来）： 只留前两个字符加
   * {@code ****}（掩码的口径照 {@code WechatProperties} 的 {@code toString}）。
   */
  @Override
  public String toString() {
    return "SmsProperties[provider="
        + provider
        + ", endpoint="
        + endpoint
        + ", accessKeyId="
        + accessKeyId
        + ", accessKeySecret="
        + mask(accessKeySecret)
        + ", signName="
        + signName
        + ", templateCode="
        + templateCode
        + "]";
  }

  /** 秘密值的掩码：前两个字符加 {@code ****}，不足两个字符（含空）就整个掩掉。 */
  private static String mask(String secret) {
    if (secret == null || secret.length() < 2) {
      return "****";
    }
    return secret.substring(0, 2) + "****";
  }
}
