package io.github.cwowhappy.familyfinance.account.application;

import java.util.Optional;

/**
 * 最近发出的验证码的查询端口（设计 1.4、2.4 节）：只在替身装配（{@code app.sms.provider=fixed}）时有实现，
 * 测试取码的接口经它取码——接口层依赖这个应用层的端口而不依赖基础设施的替身网关，不碰“接口层不依赖基础设施层”的规则。
 *
 * <p>真实装配（{@code aliyun}）下没有这个端口的 bean：测试取码接口也不装配，路径 404，真实环境暴露不了验证码。
 */
public interface SentSmsCodes {

  /** 这个号码（E.164 的规范形式）最近发出的一条验证码；没发过返回 empty。 */
  Optional<String> latest(String e164);
}
