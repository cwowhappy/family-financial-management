package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 验证码聚合的规则（生成、有效期、校验次数、作废）。用例是 VC-U02、VC-U03、VC-U04（需求第 6、7 条；补充说明第 2 条；决策 01；设计 1.2.3 节），见
 * test-cases/手机号与验证码.md。
 *
 * <p>时间全部用用例表约定的固定时刻 {@code T0}（2026-12-29T01:00:00Z），不取系统时钟（全局约束的“时间”一条）。
 */
class VerificationCodeTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 造一条可用的验证码（散列的值随意，聚合只存结果）。 */
  private static VerificationCode issuedAt(Instant now) {
    return VerificationCode.issue(
        UUID.randomUUID(),
        UUID.randomUUID(),
        VerificationCodePurpose.RESET_PASSWORD,
        "0123456789abcdef",
        "salt".getBytes(StandardCharsets.UTF_8),
        "hash".getBytes(StandardCharsets.UTF_8),
        now);
  }

  @Test
  @DisplayName("有效期边界：恰好 5 分钟已不可用，之前可用（VC-U02）")
  void validityBoundaryIsExactlyFiveMinutes() {
    // VC-U02（需求第 6 条；设计 1.2.3 节）：工厂里 expiresAt = now + VALIDITY；isUsableAt 照 Session 的
    // isBefore 口径——恰好到过期时刻已不可用
    VerificationCode code = issuedAt(T0);
    assertThat(code.getExpiresAt()).isEqualTo(T0.plus(Duration.ofMinutes(5)));

    assertThat(code.isUsableAt(T0)).isTrue();
    assertThat(code.isUsableAt(T0.plusSeconds(4 * 60 + 59))).isTrue();
    assertThat(code.isUsableAt(T0.plus(Duration.ofMinutes(5)))).isFalse();
    assertThat(code.isUsableAt(T0.plusSeconds(5 * 60 + 1))).isFalse();

    // matches 用恒定时间的比较：散列相等时通过，不等时不通过
    assertThat(code.matches("hash".getBytes(StandardCharsets.UTF_8))).isTrue();
    assertThat(code.matches("别的".getBytes(StandardCharsets.UTF_8))).isFalse();
  }

  @Test
  @DisplayName("错 5 次作废，第 6 次调用后次数和作废时刻不再变（VC-U03）")
  void fifthFailureRevokesAndFurtherCallsChangeNothing() {
    // VC-U03（需求第 6 条；安全与隐私规范第 2 章第 5 条；设计 1.2.3 节）：MAX_ATTEMPTS = 5，
    // 第 5 次失败把 consumedAt 置为当次的时刻；已作废再调不再变
    VerificationCode code = issuedAt(T0);

    for (int attempt = 1; attempt <= 5; attempt++) {
      Instant now = T0.plusSeconds(attempt);
      code.recordFailedAttempt(now);
      if (attempt < 5) {
        assertThat(code.isUsableAt(T0.plusSeconds(10))).as("第 %d 次失败后仍可用", attempt).isTrue();
      } else {
        assertThat(code.isUsableAt(T0.plusSeconds(10))).as("第 5 次失败后已作废").isFalse();
        assertThat(code.getConsumedAt()).isEqualTo(now);
      }
    }
    assertThat(code.getAttemptCount()).isEqualTo(5);

    Instant consumedAtAfterFifth = code.getConsumedAt();
    code.recordFailedAttempt(T0.plusSeconds(6));

    assertThat(code.getAttemptCount()).isEqualTo(5);
    assertThat(code.getConsumedAt()).isEqualTo(consumedAtAfterFifth);
  }

  @Test
  @DisplayName("用途枚举两个取值、五个常量的数值钉在聚合上（VC-U04）")
  void purposeEnumAndConstantsArePinned() {
    // VC-U04（需求第 6、7 条；决策 01；设计 1.2.3 节）：枚举与 ck_verification_codes_purpose 的取值一致；
    // 配额的数值钉在聚合上，Task 3 的应用服务从这里取
    assertThat(List.of(VerificationCodePurpose.values()))
        .containsExactly(
            VerificationCodePurpose.BIND_PHONE, VerificationCodePurpose.RESET_PASSWORD);

    assertThat(VerificationCode.SEND_INTERVAL).isEqualTo(Duration.ofSeconds(60));
    assertThat(VerificationCode.MAX_PER_PHONE_PER_DAY).isEqualTo(10);
    assertThat(VerificationCode.MAX_PER_USER_PER_DAY).isEqualTo(10);
    assertThat(VerificationCode.MAX_ATTEMPTS).isEqualTo(5);
    assertThat(VerificationCode.VALIDITY).isEqualTo(Duration.ofMinutes(5));
  }
}
