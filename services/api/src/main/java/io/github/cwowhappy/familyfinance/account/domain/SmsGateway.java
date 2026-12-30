package io.github.cwowhappy.familyfinance.account.domain;

/**
 * 短信验证码的发送端口（T-21）。发送要几十到几百毫秒，调用方放在事务外面（代码规范 3.8 第 4 条）。
 *
 * <p>实现有两个（决策 08）：真实的 {@code AliyunSmsGateway} 和把验证码留在进程内存的替身 {@code FixedSmsGateway}，按配置装配。
 */
public interface SmsGateway {

  /** 给一个手机号发一条验证码短信；外部服务不可用时抛 {@link SmsDeliveryException}。 */
  void send(PhoneNumber to, String code);
}
