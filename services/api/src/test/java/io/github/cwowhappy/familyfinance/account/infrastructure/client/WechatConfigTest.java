package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import io.github.cwowhappy.familyfinance.account.domain.WechatGateway;
import io.github.cwowhappy.familyfinance.config.WechatConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 微信网关按 {@code app.wechat.provider} 的取值装配（决策 08，设计 5.2 节）。用例编号之外的装配用例 （修复轮，控制者从覆盖率报告点名；照 {@code
 * TestSmsControllerTest} 的 {@code ApplicationContextRunner} 写法，不起完整上下文）。{@code wechat} 一支只建 {@code
 * RestClient}、不出网。
 */
class WechatConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(WechatConfig.class)
          .withPropertyValues(
              "app.wechat.public-base-url=http://localhost:3000",
              "app.wechat.app-id=",
              "app.wechat.app-secret=");

  @Test
  @DisplayName("app.wechat.provider=fixed 时装配替身网关（决策 08）")
  void fixedProviderAssemblesTheStubGateway() {
    runner
        .withPropertyValues("app.wechat.provider=fixed")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(WechatGateway.class);
          assertThat(context.getBean(WechatGateway.class)).isInstanceOf(FixedWechatGateway.class);
        });
  }

  @Test
  @DisplayName("app.wechat.provider=wechat 时装配真实网关（只建 RestClient，不出网）")
  void wechatProviderAssemblesTheOpenPlatformGateway() {
    runner
        .withPropertyValues("app.wechat.provider=wechat")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(WechatGateway.class);
          assertThat(context.getBean(WechatGateway.class))
              .isInstanceOf(WechatOpenPlatformGateway.class);
        });
  }

  @Test
  @DisplayName("别的取值启动就失败，信息里带上取值（来源配错是部署问题，不悄悄落实现）")
  void unknownProviderFailsStartup() {
    // 照 ExchangeConfig 的口径：别的取值抛 IllegalStateException，信息带取值
    runner
        .withPropertyValues("app.wechat.provider=other")
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(context.getStartupFailure())
              .rootCause()
              .isInstanceOf(IllegalStateException.class)
              .hasMessageContaining("other");
        });
  }

  /** 配置记录本身由 {@code WechatConfig} 经 {@code @EnableConfigurationProperties} 启用，这里核 bean 在。 */
  @Test
  @DisplayName("WechatProperties 的 bean 随装配启用，public-base-url 从属性进来")
  void propertiesBeanIsRegistered() {
    runner
        .withPropertyValues("app.wechat.provider=fixed")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(WechatProperties.class);
          assertThat(context.getBean(WechatProperties.class).publicBaseUrl())
              .isEqualTo("http://localhost:3000");
        });
  }
}
