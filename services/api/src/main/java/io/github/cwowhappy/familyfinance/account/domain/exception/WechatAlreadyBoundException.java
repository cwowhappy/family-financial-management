package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 已经绑定微信的账号再绑（需求第 23 条；F-006 设计 2.5 节）。聚合的 {@code bindWechat} 在 Task 3 钉住，接口在 Task 4。 */
public class WechatAlreadyBoundException extends DomainException {

  /** 用统一的提示语构造。 */
  public WechatAlreadyBoundException() {
    super(AccountErrorCode.ACC_WECHAT_ALREADY_BOUND, "这个账号已经绑定了微信，请先解绑");
  }
}
