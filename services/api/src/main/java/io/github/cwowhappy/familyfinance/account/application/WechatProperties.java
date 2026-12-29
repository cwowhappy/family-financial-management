package io.github.cwowhappy.familyfinance.account.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 微信网关的配置（决策 08、09，设计 5.2 节）：用哪个提供者（{@code wechat} 真实、{@code fixed} 替身）、 开放平台网站应用的 AppID 和
 * AppSecret、站点的入口地址。环境变量 {@code APP_WECHAT_*} 经宽松绑定覆盖； {@code WECHAT_APP_ID}/{@code
 * WECHAT_APP_SECRET} 不是属性名的宽松形式，经 application.yml 的占位符进来（缺省为空—— 替身不用它们）。缺配置不许在启动时炸（替身模式下真实网关的 bean
 * 根本不装配）。
 *
 * <p>放在应用层（不按计划的 {@code account/infrastructure/client}）：编排层拼回跳地址要读 {@link #publicBaseUrl()}， 而
 * {@code ArchitectureRules} 不许应用层依赖 {@code ..infrastructure..}——record 放在基础设施层就注入不进 {@code
 * AccountSecurityService}（照 {@code RetentionProperties}、{@code FieldEncryptionProperties} 的先例：
 * 应用服务要读的配置记录都在应用层）。两个网关（基础设施）和 {@code WechatConfig} 依赖它是允许的方向。
 */
@ConfigurationProperties("app.wechat")
public record WechatProperties(
    String provider, String appId, String appSecret, String publicBaseUrl) {

  /**
   * 不输出 AppSecret 的值（CLAUDE.md：密钥不进日志——record 的缺省 {@code toString} 会把整个字段打出来）： 只留前两个字符加 {@code
   * ****}。AppID 出现在授权地址里、不算秘密，照打。
   */
  @Override
  public String toString() {
    return "WechatProperties[provider="
        + provider
        + ", appId="
        + appId
        + ", appSecret="
        + mask(appSecret)
        + ", publicBaseUrl="
        + publicBaseUrl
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
