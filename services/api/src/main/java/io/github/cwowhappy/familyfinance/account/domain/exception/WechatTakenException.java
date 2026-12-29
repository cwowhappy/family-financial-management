package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 微信已被其它账号绑定（FS-ACC-01 异常第 9 条、需求第 20 条；F-006 设计 2.5 节）。 回调路径上查重命中和并发撞 {@code
 * ux_users_wechat_openid} 唯一约束都翻成它，对外统一重定向 {@code wechat=taken}。
 *
 * <p>异常消息里没有微信的标识（openid 不进异常和日志，安全设计第 7 章）。
 */
public class WechatTakenException extends DomainException {

  /** 用统一的提示语构造。 */
  public WechatTakenException() {
    super(AccountErrorCode.ACC_WECHAT_TAKEN, "这个微信已被其它账号使用");
  }
}
