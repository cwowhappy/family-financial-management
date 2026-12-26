package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 审计日志的聚合。对象截断到 64 个码点：对象列是 varchar(64)，登录失败时存的是未校验的外部输入，垃圾用户名也要能记进去。 */
class AuditLogTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  @ParameterizedTest(name = "{0}")
  @MethodSource("targets")
  @DisplayName("对象超过 64 个码点截断到 64 个，按码点数算，不把表情截成两半")
  void truncatesLongTargetByCodePoints(String label, String target, String expected) {
    AuditLog log =
        AuditLog.record(
            UUID.randomUUID(),
            null,
            AuditAction.LOGIN_FAILURE,
            target,
            AuditResult.FAILURE,
            "203.0.113.1",
            T0);

    assertThat(log.getTarget()).isEqualTo(expected);
  }

  static Stream<Arguments> targets() {
    return Stream.of(
        arguments("恰好 64 个字符不截断", "字".repeat(64), "字".repeat(64)),
        arguments("65 个字符截断到 64 个", "字".repeat(65), "字".repeat(64)),
        // 40 个表情是 80 个 UTF-16 单元，但只有 40 个码点，不截断
        arguments("40 个表情不截断", "😀".repeat(40), "😀".repeat(40)));
  }
}
