package io.github.cwowhappy.familyfinance.ledger.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;

/**
 * 账本的访问被拒绝：账本不存在、不属于这个用户，或者角色不够（GR-02、GR-03；安全设计 4.1）。
 *
 * <p>三种情况抛同一个异常、同一句说明，响应里不带任何数据（接口设计 4.3 节；设计 1.3 节）。403，由应用层的 {@code LedgerAccessService}
 * 在用例入口处抛出。
 */
public class LedgerAccessDeniedException extends DomainException {

  /** 用统一的说明构造，不区分是什么原因，也不带账本的数据。 */
  public LedgerAccessDeniedException() {
    super(GlobalErrorCode.FORBIDDEN, "没有权限做这个操作");
  }
}
