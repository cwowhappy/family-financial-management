package io.github.cwowhappy.familyfinance.support;

import java.time.Clock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 用可以拨动的时钟换掉应用里的 {@code Clock}。
 *
 * <p>需要控制时间的集成测试类写 {@code @Import(TestClockConfig.class)}；用例之间在 {@code @AfterEach} 里调 {@link
 * TestClock#reset()}。
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

  /** 应用里取当前时间的唯一入口，测试里换成可以拨动的时钟。 */
  @Bean
  @Primary
  Clock testClock() {
    return new TestClock();
  }
}
