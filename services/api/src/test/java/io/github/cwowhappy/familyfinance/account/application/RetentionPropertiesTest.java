package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 保留天数的启动校验（评审 Task 13 的「重要」第 1 条）：0 或负数被拒绝。
 *
 * <p>不校验时误配的后果不可逆——天数缺了或被写成 0、负数会绑成 0，阈值就是「现在」， 下一次清理会把保留期内甚至全部的记录删掉。这里直接校验约束本身， 绑定时是否真的执行校验由类上的
 * {@code @Validated} 决定（Spring Boot 在装配时跑同一个校验器）。
 */
class RetentionPropertiesTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  @DisplayName("保留天数为 0 或负数时有违例：三个成员都要求至少 1，配置里的默认值没有违例")
  void rejectsNonPositiveDays() {
    assertThat(violationFields(new RetentionProperties(0, 7, 1))).containsExactly("auditLogDays");
    assertThat(violationFields(new RetentionProperties(365, 0, 1)))
        .containsExactly("endedSessionDays");
    assertThat(violationFields(new RetentionProperties(365, 7, 0)))
        .containsExactly("verificationCodeDays");
    assertThat(violationFields(new RetentionProperties(-1, -1, -1)))
        .containsExactlyInAnyOrder("auditLogDays", "endedSessionDays", "verificationCodeDays");
    // 配置里的默认值是合法的
    assertThat(validator.validate(new RetentionProperties(365, 7, 1))).isEmpty();
  }

  /** 有违例的成员名。 */
  private Set<String> violationFields(RetentionProperties properties) {
    return validator.validate(properties).stream()
        .map(ConstraintViolation::getPropertyPath)
        .map(Object::toString)
        .collect(Collectors.toSet());
  }
}
