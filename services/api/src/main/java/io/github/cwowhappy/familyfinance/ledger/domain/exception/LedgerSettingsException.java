package io.github.cwowhappy.familyfinance.ledger.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import java.util.List;

/**
 * 账本设置的业务规则不满足时抛出（F-005 设计 1.3、1.8 节）。
 *
 * <p>错误码一律取 {@link SetErrorCode}；照 family 模块 {@code FamilyException} 的先例，
 * 一个聚合（账本的设置）一个异常类。判定“本位币不在启用的币种里”的口径 在 {@code Ledger.changeSettings}（对象不变、抛 422），
 * 字典的核对和在用账户的核对在账本设置的编排（F-005 的账本设置任务）。
 */
public class LedgerSettingsException extends DomainException {

  /** 用给定的错误码和说明构造。 */
  public LedgerSettingsException(SetErrorCode errorCode, String message) {
    super(errorCode, message);
  }

  /** 用给定的错误码、说明和明细构造（{@code SET_CURRENCY_IN_USE} 的明细带在用的账户名）。 */
  public LedgerSettingsException(
      SetErrorCode errorCode, String message, List<ErrorDetail> details) {
    super(errorCode, message, details);
  }
}
