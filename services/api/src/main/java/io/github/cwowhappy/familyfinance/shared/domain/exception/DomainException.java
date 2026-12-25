package io.github.cwowhappy.familyfinance.shared.domain.exception;

import java.util.List;
import java.util.Objects;

/**
 * 领域异常的基类。领域的规则不满足时抛出。
 *
 * <p>各模块自己的领域异常继承它，定义在 {@code domain/exception} 下，例如 {@code AccountArchivedException}。
 */
public class DomainException extends RuntimeException {

  private final ErrorCode errorCode;
  private final List<ErrorDetail> details;

  public DomainException(ErrorCode errorCode, String message) {
    this(errorCode, message, List.of(), null);
  }

  public DomainException(ErrorCode errorCode, String message, List<ErrorDetail> details) {
    this(errorCode, message, details, null);
  }

  public DomainException(ErrorCode errorCode, String message, Throwable cause) {
    this(errorCode, message, List.of(), cause);
  }

  private DomainException(
      ErrorCode errorCode, String message, List<ErrorDetail> details, Throwable cause) {
    super(message, cause);
    this.errorCode = Objects.requireNonNull(errorCode, "错误码不能为空");
    this.details = List.copyOf(Objects.requireNonNull(details, "错误明细不能为空"));
  }

  public ErrorCode getErrorCode() {
    return errorCode;
  }

  public List<ErrorDetail> getDetails() {
    return details;
  }
}
