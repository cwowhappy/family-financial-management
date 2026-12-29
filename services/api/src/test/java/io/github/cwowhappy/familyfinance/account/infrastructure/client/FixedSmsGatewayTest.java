package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 短信替身网关的记码、覆盖、淘汰和取码。用例是 VC-U07（补充说明第 11 条；决策 08；设计 1.4 节），见 test-cases/手机号与验证码.md。替身不持久：内存表随实例丢弃。
 */
class FixedSmsGatewayTest {

  /** 用例表的固定假号（夹具约定：139 开头的假号段），规范形式 E.164。 */
  private static final String PHONE = "+8613900000002";

  private final FixedSmsGateway gateway = new FixedSmsGateway();

  /** 拼一个不同的 11 位假号：{@code 139} 开头加 8 位序号（13900000000 起）。 */
  private static PhoneNumber phone(int sequence) {
    return PhoneNumber.ofE164("+86" + String.format(Locale.ROOT, "139%08d", sequence));
  }

  @Test
  @DisplayName("同一号码再发覆盖旧值，latest 取最近一条；没发过的号码是 empty（VC-U07）")
  void latestReturnsTheMostRecentCodeAndEmptyForUnsentNumbers() {
    // VC-U07（设计 1.4 节）：按 E.164 存最近一条，同号覆盖；没发过返回 Optional.empty()
    gateway.send(PhoneNumber.ofE164(PHONE), "111111");
    gateway.send(PhoneNumber.ofE164(PHONE), "222222");

    assertThat(gateway.latest(PHONE)).contains("222222");
    // 全程没发过的号码（每个用例新造的替身实例，内存表是空的）
    assertThat(gateway.latest("+8613900000099")).isEmpty();
  }

  @Test
  @DisplayName("满 1000 个号码后最早发出的被淘汰（VC-U07）")
  void oldestNumberIsEvictedWhenTheTableIsFull() {
    // VC-U07（照 InProcessRateLimiter 的上限思路）：上限 1000 个号码，淘汰最早发出的
    gateway.send(PhoneNumber.ofE164(PHONE), "111111");
    for (int i = 3; i <= 1002; i++) {
      gateway.send(phone(i), "654321");
    }

    // 最早发出的被淘汰，第 1001 个不同的号码还在
    assertThat(gateway.latest(PHONE)).isEmpty();
    assertThat(gateway.latest(phone(1002).value())).contains("654321");
  }

  @Test
  @DisplayName("failNextSend 是一次性开关：下一次 send 抛 SmsDeliveryException，之后恢复")
  void failNextSendTripsOnceAndThenRecovers() {
    // 设计 1.4 节：只给测试用的开关，集成测试（VC-I07）经 @Autowired 打开它制造发送失败
    gateway.failNextSend();
    assertThatThrownBy(() -> gateway.send(PhoneNumber.ofE164(PHONE), "111111"))
        .isInstanceOf(SmsDeliveryException.class);
    // 开关只管下一次：紧接着的发送恢复正常，码照常留在内存里
    gateway.send(PhoneNumber.ofE164(PHONE), "222222");
    assertThat(gateway.latest(PHONE)).contains("222222");
  }

  @Test
  @DisplayName("它同时实现 SmsGateway 和 SentSmsCodes（SmsConfig 在 fixed 下把同一个实例注册成两个 bean）")
  void implementsBothPorts() {
    assertThat(gateway).isInstanceOf(SmsGateway.class).isInstanceOf(SentSmsCodes.class);
  }
}
