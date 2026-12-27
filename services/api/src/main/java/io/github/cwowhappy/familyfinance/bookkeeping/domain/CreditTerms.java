package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 信用卡的条款（FS-ACT-01 输入字段）：额度、账单日、还款日和最低还款额比例。值对象，不可变。
 *
 * <p>额度必须大于 0；账单日、还款日在 1 到 28 之间（可以相同，FS-ACT-01 异常第 2 条）； 最低还款额比例大于 0 且不大于 100%，不填时取缺省的 {@link
 * #DEFAULT_MIN_PAYMENT_RATIO}。 必填项和范围由 {@link #of} 和构造器把关，不满足时抛 {@code
 * VALIDATION_FAILED}，明细里每个缺的或超范围 的字段一项（设计 2.3 节）。
 */
public record CreditTerms(
    BigDecimal creditLimit, int statementDay, int dueDay, BigDecimal minPaymentRatio) {

  /** 缺省的最低还款额比例：10%（FS-ACT-01 输入字段）。 */
  public static final BigDecimal DEFAULT_MIN_PAYMENT_RATIO = new BigDecimal("0.10");

  /** 账单日、还款日的下限。 */
  private static final int DAY_MIN = 1;

  /** 账单日、还款日的上限。 */
  private static final int DAY_MAX = 28;

  /** 用给定的值构造，范围不满足时抛 {@code VALIDATION_FAILED}。 */
  public CreditTerms {
    Objects.requireNonNull(creditLimit, "额度不能为空");
    Objects.requireNonNull(minPaymentRatio, "最低还款额比例不能为空");
    List<ErrorDetail> violations = new ArrayList<>();
    if (creditLimit.signum() <= 0) {
      violations.add(new ErrorDetail("creditLimit", "POSITIVE", "额度必须大于 0"));
    }
    if (statementDay < DAY_MIN || statementDay > DAY_MAX) {
      violations.add(
          new ErrorDetail("statementDay", dayViolationCode(statementDay), "账单日必须在 1 到 28 之间"));
    }
    if (dueDay < DAY_MIN || dueDay > DAY_MAX) {
      violations.add(new ErrorDetail("dueDay", dayViolationCode(dueDay), "还款日必须在 1 到 28 之间"));
    }
    if (minPaymentRatio.signum() <= 0) {
      violations.add(new ErrorDetail("minPaymentRatio", "DECIMAL_MIN", "最低还款额比例必须大于 0 且不大于 1"));
    } else if (minPaymentRatio.compareTo(BigDecimal.ONE) > 0) {
      violations.add(new ErrorDetail("minPaymentRatio", "DECIMAL_MAX", "最低还款额比例必须大于 0 且不大于 1"));
    }
    if (!violations.isEmpty()) {
      throw new DomainException(GlobalErrorCode.VALIDATION_FAILED, "信用卡条款超出范围", violations);
    }
  }

  /**
   * 用可能缺省的输入构造：额度、账单日、还款日必填（缺了抛 {@code VALIDATION_FAILED}，明细里每个缺的字段一项 {@code REQUIRED}），
   * 最低还款额比例不填时取缺省的 {@link #DEFAULT_MIN_PAYMENT_RATIO}。
   */
  public static CreditTerms of(
      BigDecimal creditLimit, Integer statementDay, Integer dueDay, BigDecimal minPaymentRatio) {
    List<ErrorDetail> missing = new ArrayList<>();
    if (creditLimit == null) {
      missing.add(new ErrorDetail("creditLimit", "REQUIRED", "额度必须提供"));
    }
    if (statementDay == null) {
      missing.add(new ErrorDetail("statementDay", "REQUIRED", "账单日必须提供"));
    }
    if (dueDay == null) {
      missing.add(new ErrorDetail("dueDay", "REQUIRED", "还款日必须提供"));
    }
    if (!missing.isEmpty()) {
      throw new DomainException(GlobalErrorCode.VALIDATION_FAILED, "信用卡必须提供条款", missing);
    }
    BigDecimal ratio = minPaymentRatio != null ? minPaymentRatio : DEFAULT_MIN_PAYMENT_RATIO;
    return new CreditTerms(creditLimit, statementDay, dueDay, ratio);
  }

  /** 日子低于下限是 {@code MIN}，高于上限是 {@code MAX}，和 Bean Validation 的约束名一致（设计 2.3 节）。 */
  private static String dayViolationCode(int day) {
    return day < DAY_MIN ? "MIN" : "MAX";
  }
}
