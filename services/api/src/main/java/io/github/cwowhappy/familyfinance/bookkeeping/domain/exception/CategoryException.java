package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 分类的业务规则不满足时抛出（FS-TXN-02、FS-SET-02 的“异常与边界”）。
 *
 * <p>错误码一律取 {@link CategoryErrorCode}；输入格式的问题（名称空、超长、支出分类带被动收入标记之类）不在这里， 由 {@code DomainException}
 * 直接带 {@code VALIDATION_FAILED} 和明细抛出（设计 2.3 节）。
 */
public class CategoryException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public CategoryException(CategoryErrorCode errorCode, String message) {
    super(errorCode, message);
  }
}
