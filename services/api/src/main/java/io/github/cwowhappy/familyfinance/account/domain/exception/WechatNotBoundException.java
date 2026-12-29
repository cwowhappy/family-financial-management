package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 没绑定微信就解绑（F-006 设计 2.5 节）。聚合的 {@code unbindWechat} 在 Task 3 钉住，接口在 Task 4。 */
public class WechatNotBoundException extends DomainException {

  /** 用统一的提示语构造。 */
  public WechatNotBoundException() {
    super(AccountErrorCode.ACC_WECHAT_NOT_BOUND, "这个账号还没有绑定微信");
  }
}
