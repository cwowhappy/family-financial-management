package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 信用卡的条款值对象：必填项、范围和缺省的最低还款额比例。 用例是 ACT-U02 和 ACT-U03 里条款范围的部分，见 test-cases/资金账户.md。 */
class CreditTermsTest {

  @Test
  @DisplayName("最低还款额比例缺省是 0.10，其余字段照传入的值")
  void missingRatioDefaultsToTenPercent() {
    // ACT-U02（FS-ACT-01；验收 2、3）：比例不填时取缺省值
    CreditTerms terms = CreditTerms.of(new BigDecimal("10000"), 5, 25, null);

    assertThat(terms.creditLimit()).isEqualByComparingTo("10000");
    assertThat(terms.statementDay()).isEqualTo(5);
    assertThat(terms.dueDay()).isEqualTo(25);
    assertThat(terms.minPaymentRatio()).isEqualByComparingTo(CreditTerms.DEFAULT_MIN_PAYMENT_RATIO);
    assertThat(terms.minPaymentRatio()).isEqualByComparingTo("0.10");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("termsThatViolateTheRanges")
  @DisplayName("条款不完整或超出范围时抛 VALIDATION_FAILED，明细带字段和原因")
  void incompleteOrOutOfRangeTermsAreRejected(
      String description,
      BigDecimal creditLimit,
      Integer statementDay,
      Integer dueDay,
      BigDecimal minPaymentRatio,
      String expectedField,
      String expectedCode) {
    // ACT-U03 的条款部分（FS-ACT-01 输入字段；验收 1、3）
    assertThatThrownBy(() -> CreditTerms.of(creditLimit, statementDay, dueDay, minPaymentRatio))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails())
                  .anySatisfy(detail -> {
                    assertThat(detail.field()).isEqualTo(expectedField);
                    assertThat(detail.code()).isEqualTo(expectedCode);
                  });
            });
  }

  static Stream<Arguments> termsThatViolateTheRanges() {
    return Stream.of(
        arguments("额度缺", null, 5, 25, null, "creditLimit", "REQUIRED"),
        arguments("额度是 0", new BigDecimal("0"), 5, 25, null, "creditLimit", "POSITIVE"),
        arguments("额度是负数", new BigDecimal("-1"), 5, 25, null, "creditLimit", "POSITIVE"),
        arguments("账单日缺", new BigDecimal("10000"), null, 25, null, "statementDay", "REQUIRED"),
        arguments("账单日是 0", new BigDecimal("10000"), 0, 25, null, "statementDay", "MIN"),
        arguments("账单日是 29", new BigDecimal("10000"), 29, 25, null, "statementDay", "MAX"),
        arguments("还款日缺", new BigDecimal("10000"), 5, null, null, "dueDay", "REQUIRED"),
        arguments("还款日是 0", new BigDecimal("10000"), 5, 0, null, "dueDay", "MIN"),
        arguments("还款日是 29", new BigDecimal("10000"), 5, 29, null, "dueDay", "MAX"),
        arguments(
            "比例是 0",
            new BigDecimal("10000"),
            5,
            25,
            new BigDecimal("0"),
            "minPaymentRatio",
            "DECIMAL_MIN"),
        arguments(
            "比例是 1.01",
            new BigDecimal("10000"),
            5,
            25,
            new BigDecimal("1.01"),
            "minPaymentRatio",
            "DECIMAL_MAX"));
  }

  @Test
  @DisplayName("额度、账单日、还款日都缺时，明细恰好三项，比例不用填")
  void allMissingFieldsAreReportedInDetails() {
    // 条款不完整时每个缺的字段一项 REQUIRED（设计 2.3 节），比例有缺省值不算缺
    assertThatThrownBy(() -> CreditTerms.of(null, null, null, null))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails())
                  .extracting(detail -> detail.field() + ":" + detail.code())
                  .containsExactly(
                      "creditLimit:REQUIRED", "statementDay:REQUIRED", "dueDay:REQUIRED");
            });
  }

  @Test
  @DisplayName("账单日和还款日相同可以：条款构造成功")
  void sameStatementAndDueDayIsAllowed() {
    // ACT-U03 的最后一行（FS-ACT-01 异常第 2 条）：账单日和还款日可以相同
    assertThatCode(() -> CreditTerms.of(new BigDecimal("10000"), 5, 5, null))
        .doesNotThrowAnyException();
  }
}
