package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import java.util.List;

/**
 * 交易的业务规则不满足时抛出（FS-TXN-01、03、06 的“异常与边界”，TXN-R01 到 R03）。
 *
 * <p>错误码一律取 {@link TransactionErrorCode}；输入格式的问题（金额不是正数、日期缺字段之类）不在这里， 由 {@code DomainException} 直接带
 * {@code VALIDATION_FAILED} 和明细抛出（设计 2.3 节的末段）。
 */
public class TransactionException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public TransactionException(TransactionErrorCode errorCode, String message) {
    super(errorCode, message);
  }

  /** 用给定的错误码、说明和字段级的明细构造。 */
  public TransactionException(
      TransactionErrorCode errorCode, String message, List<ErrorDetail> details) {
    super(errorCode, message, details);
  }
}
