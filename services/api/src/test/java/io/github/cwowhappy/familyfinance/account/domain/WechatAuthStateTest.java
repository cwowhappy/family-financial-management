package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 微信授权状态的聚合：{@code state} 只存散列、10 分钟过期、消费后一次性（决策 07，设计 1.2.4 节）。 用例是 BND-U07，见 test-cases/绑定与解绑.md
 * 第 1 章。
 */
class WechatAuthStateTest {

  /** 用例表的起点时刻（发起授权的时刻）。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 发起授权的用户。 */
  private final UUID userId = UUID.randomUUID();

  @Test
  @DisplayName("10 分钟的边界：9 分 59 秒可用，恰好 10 分钟和之后不可用（BND-U07）")
  void tenMinuteValidityBoundaryIsStrict() {
    // BND-U07（决策 07；设计 1.2.4 节）：有效期 10 分钟，恰好到过期时刻已不可用（照 isUsableAt 的“严格大于”口径）
    WechatAuthState state = WechatAuthState.issue(UUID.randomUUID(), userId, "state-value", T0);

    assertThat(state.getExpiresAt()).isEqualTo(T0.plus(WechatAuthState.VALIDITY));
    assertThat(WechatAuthState.VALIDITY).isEqualTo(Duration.ofMinutes(10));
    assertThat(state.isUsableAt(T0.plusSeconds(599))).as("9 分 59 秒还可用").isTrue();
    assertThat(state.isUsableAt(T0.plus(Duration.ofMinutes(10)))).as("恰好 10 分钟不可用").isFalse();
    assertThat(state.isUsableAt(T0.plusSeconds(601))).as("10 分 01 秒不可用").isFalse();
  }

  @Test
  @DisplayName("消费后一次性：isUsableAt 变 false，consumed_at 是消费的时刻（BND-U07）")
  void consumedStateIsNoLongerUsable() {
    // BND-U07：消费之后不可用（一次性）；重复回调由仓储的单语句消费拦（并发兜底在仓储层，BND-D02 钉）
    WechatAuthState state = WechatAuthState.issue(UUID.randomUUID(), userId, "state-value", T0);
    Instant consumedAt = T0.plus(Duration.ofMinutes(5));

    state.consume(consumedAt);

    assertThat(state.isUsableAt(consumedAt)).as("消费后不可用").isFalse();
    assertThat(state.getConsumedAt()).isEqualTo(consumedAt);
  }

  @Test
  @DisplayName("聚合里只有 state 的散列，state 的原值不出现在任何字段里（BND-U07）")
  void aggregateCarriesOnlyTheHashNotTheState() {
    // BND-U07（需求第 17、18 条；决策 07）：state 是“数据库里只存散列值”的凭据类（照 SessionToken 的先例），
    // 聚合的任何字段都不持有原值——反射扫一遍全部实例字段的值核（值转成文字：字节数组用 Arrays.toString，
    // 其余 String.valueOf，断言里都不含 state 的原值）
    String stateValue = "state-original-value-not-to-be-stored";
    WechatAuthState state = WechatAuthState.issue(UUID.randomUUID(), userId, stateValue, T0);

    assertThat(state.getStateHash()).isEqualTo(WechatAuthState.hashOf(stateValue));
    assertThat(state.getUserId()).isEqualTo(userId);
    for (Field field : WechatAuthState.class.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers())) {
        continue;
      }
      field.setAccessible(true);
      Object value;
      try {
        value = field.get(state);
      } catch (IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
      String rendered =
          value instanceof byte[] bytes ? Arrays.toString(bytes) : String.valueOf(value);
      assertThat(rendered)
          .as("字段 %s 的值里不该出现 state 的原值", field.getName())
          .doesNotContain(stateValue);
    }
  }

  /** 散列是稳定的：同一个 state 恒得同一个散列（发起落库和回调查行用同一个函数），不同的 state 不同。 */
  @Test
  @DisplayName("hashOf 对同一个 state 恒等、对不同的 state 不同")
  void hashOfIsStablePerStateValue() {
    assertThat(WechatAuthState.hashOf("state-value"))
        .isEqualTo(WechatAuthState.hashOf("state-value"));
    assertThat(WechatAuthState.hashOf("state-value"))
        .isNotEqualTo(WechatAuthState.hashOf("state-value-2"));
  }
}
