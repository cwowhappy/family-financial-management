package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import java.util.List;

/**
 * 资金账户的业务规则不满足时抛出（FS-ACT-01、02、04 的“异常与边界”）。
 *
 * <p>错误码一律取 {@link FundAccountErrorCode}；输入格式的问题（缺条款、名称超长之类）不在这里， 由 {@code DomainException} 直接带
 * {@code VALIDATION_FAILED} 和明细抛出（设计 2.3 节）。
 */
public class FundAccountException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public FundAccountException(FundAccountErrorCode errorCode, String message) {
    super(errorCode, message);
  }

  /** 用给定的错误码、说明和字段级的明细构造（比如期初日期晚于交易时列出受影响的交易）。 */
  public FundAccountException(
      FundAccountErrorCode errorCode, String message, List<ErrorDetail> details) {
    super(errorCode, message, details);
  }
}
