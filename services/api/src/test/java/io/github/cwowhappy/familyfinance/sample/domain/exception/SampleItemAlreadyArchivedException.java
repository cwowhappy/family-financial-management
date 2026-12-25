package io.github.cwowhappy.familyfinance.sample.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;
import java.util.UUID;

/** 测试样例用的领域异常。 */
public class SampleItemAlreadyArchivedException extends DomainException {

  /**
   * 业务规则的错误码：模块码加情形（接口设计 5.3 节）。
   *
   * <p>{@code SMP} 是测试样例专用的模块码，规格里的模块码（接口设计 5.3 节）没有它。
   */
  public static final ErrorCode CODE = () -> "SMP_ITEM_ALREADY_ARCHIVED";

  public SampleItemAlreadyArchivedException(UUID id) {
    super(CODE, "样例 " + id + " 已经归档，不能再归档");
  }
}
