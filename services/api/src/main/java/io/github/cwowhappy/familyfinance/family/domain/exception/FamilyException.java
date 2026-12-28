package io.github.cwowhappy.familyfinance.family.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 家庭的业务规则不满足时抛出（FS-ACC-03 到 FS-ACC-09 的“异常与边界”）。
 *
 * <p>错误码一律取 {@link FamilyErrorCode}；输入格式的问题（名称空、太短、超长，出生日期晚于今天之类）不在这里， 由 {@code DomainException}
 * 直接带 {@code VALIDATION_FAILED} 和明细抛出（F-004 设计 2.5 节）。
 */
public class FamilyException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public FamilyException(FamilyErrorCode errorCode, String message) {
    super(errorCode, message);
  }
}
