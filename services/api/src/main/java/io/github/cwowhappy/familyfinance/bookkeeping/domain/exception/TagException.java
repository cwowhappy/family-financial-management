package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 标签的业务规则不满足时抛出（FS-SET-02 的“异常与边界”）。
 *
 * <p>错误码一律取 {@link TagErrorCode}；输入格式的问题（名称空、超长之类）不在这里， 由 {@code DomainException} 直接带 {@code
 * VALIDATION_FAILED} 和明细抛出（设计 2.4 节）。
 */
public class TagException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public TagException(TagErrorCode errorCode, String message) {
    super(errorCode, message);
  }
}
