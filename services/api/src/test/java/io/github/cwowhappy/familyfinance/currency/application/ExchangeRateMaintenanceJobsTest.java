package io.github.cwowhappy.familyfinance.currency.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import jakarta.annotation.PostConstruct;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.CommandLineRunner;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 每日汇率任务的编排（{@link ExchangeRateMaintenanceJobs}）。 用例是 CUR-U07、CUR-U08、CUR-U09，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.2 节。
 *
 * <p>端口、刷新服务和时钟都是替身，不连数据库也不出网；CUR-U08 用反射读注解，不需要 Spring 的上下文。
 */
class ExchangeRateMaintenanceJobsTest {

  /** 用例里的“现在”：固定的时刻（上海时间 2026-12-29 09:00，“今天”是 2026-12-29）。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 端口替身返回的币种对：USD、EUR 两个源币种，都到 CNY 取数。 */
  private static Map<String, Set<String>> sourcesToBases() {
    Map<String, Set<String>> sourcesToBases = new TreeMap<>();
    sourcesToBases.put("USD", new TreeSet<>(Set.of("CNY")));
    sourcesToBases.put("EUR", new TreeSet<>(Set.of("CNY")));
    return sourcesToBases;
  }

  @Test
  @DisplayName("单个源币种失败记 WARN 继续、方法不向调度器抛异常（CUR-U07）")
  void singleSourceFailureLogsWarnAndContinues() {
    // CUR-U07（需求 16；设计 5.1、5.5 节）：网关对 USD 抛异常（经刷新服务的替身让它在那一次抛）、EUR 正常
    ActiveLedgerCurrenciesQuery activeLedgerCurrencies = mock(ActiveLedgerCurrenciesQuery.class);
    ExchangeRateRefreshService refreshService = mock(ExchangeRateRefreshService.class);
    ExchangeRateMaintenanceJobs jobs =
        new ExchangeRateMaintenanceJobs(
            activeLedgerCurrencies, refreshService, Clock.fixed(T0, ZoneOffset.UTC));
    when(activeLedgerCurrencies.activeSourcesToBases()).thenReturn(sourcesToBases());
    doThrow(new ExchangeRateGatewayException("美元的汇率暂时取不到", null))
        .when(refreshService)
        .refresh(any(), any(), eq("USD"), anyCollection());

    try (TestLogs logs = TestLogs.capturing()) {
      // 方法不向调度器抛任何异常（需求第 16 条：失败不影响应用的其他功能）
      assertThatCode(jobs::refreshRates).doesNotThrowAnyException();

      // USD 记一条 WARN（带源币种和异常），EUR 的取数照常调了
      var warnings =
          logs.events().stream().filter(event -> event.getLevel() == Level.WARN).toList();
      assertThat(warnings).hasSize(1);
      assertThat(warnings.get(0).getFormattedMessage()).contains("USD");
      assertThat(TestLogs.textOf(warnings.get(0))).contains("ExchangeRateGatewayException");
      verify(refreshService)
          .refresh(
              eq(LocalDate.of(2026, 12, 26)),
              eq(LocalDate.of(2026, 12, 29)),
              eq("EUR"),
              eq(Set.of("CNY")));
    }
  }

  @Test
  @DisplayName("端口读币种对失败也记 WARN 直接返回：方法不抛、刷新服务零调用")
  void portFailureLogsWarnAndSkipsTheWholeRound() {
    // 评审补充（需求第 16 条的兜底）：activeSourcesToBases() 也在方法不向调度器抛异常的口径里——
    // 它抛异常时记一条 WARN 后直接返回（不调 refresh、不记完成的 INFO）
    ActiveLedgerCurrenciesQuery activeLedgerCurrencies = mock(ActiveLedgerCurrenciesQuery.class);
    ExchangeRateRefreshService refreshService = mock(ExchangeRateRefreshService.class);
    ExchangeRateMaintenanceJobs jobs =
        new ExchangeRateMaintenanceJobs(
            activeLedgerCurrencies, refreshService, Clock.fixed(T0, ZoneOffset.UTC));
    when(activeLedgerCurrencies.activeSourcesToBases())
        .thenThrow(new IllegalStateException("端口后面的仓储连不上"));

    try (TestLogs logs = TestLogs.capturing()) {
      assertThatCode(jobs::refreshRates).doesNotThrowAnyException();

      var warnings =
          logs.events().stream().filter(event -> event.getLevel() == Level.WARN).toList();
      assertThat(warnings).hasSize(1);
      assertThat(TestLogs.textOf(warnings.get(0))).contains("IllegalStateException");
      verifyNoInteractions(refreshService);
    }
  }

  @Test
  @DisplayName("上海时间 08:30 的定时注解，没有任何启动时执行的钩子（CUR-U08）")
  void scheduledAnnotationAndNoStartupHooks() {
    // CUR-U08（需求 16；决策 02；设计 5.1 节）：应用启动时不更新——没有
    // ApplicationRunner、CommandLineRunner、@PostConstruct，
    // @Scheduled 的 initialDelay 也是默认值
    Scheduled scheduled = reflectRefreshRatesMethod().getAnnotation(Scheduled.class);
    assertThat(scheduled).isNotNull();
    org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
      softly.assertThat(scheduled.cron()).isEqualTo("0 30 8 * * *");
      softly.assertThat(scheduled.zone()).isEqualTo("Asia/Shanghai");
      softly.assertThat(scheduled.initialDelay()).isEqualTo(-1L);
      softly
          .assertThat(ApplicationRunner.class.isAssignableFrom(ExchangeRateMaintenanceJobs.class))
          .isFalse();
      softly
          .assertThat(CommandLineRunner.class.isAssignableFrom(ExchangeRateMaintenanceJobs.class))
          .isFalse();
      for (Method method : ExchangeRateMaintenanceJobs.class.getDeclaredMethods()) {
        softly
            .assertThat(method.getAnnotation(PostConstruct.class))
            .as("方法 %s 不带 @PostConstruct", method.getName())
            .isNull();
      }
    });
  }

  @Test
  @DisplayName("按端口返回的币种对逐个调刷新，区间是今天 − 3 天到今天（CUR-U09）")
  void refreshesEverySourceWithThreeDayWindow() {
    // CUR-U09（需求 14；设计 1.2.5、5.1 节）：Clock 固定在 T0，“今天”（Asia/Shanghai，BusinessDates）是 12-29，
    // 区间是 12-26 到 12-29；对 USD、EUR 各调一次
    ActiveLedgerCurrenciesQuery activeLedgerCurrencies = mock(ActiveLedgerCurrenciesQuery.class);
    ExchangeRateRefreshService refreshService = mock(ExchangeRateRefreshService.class);
    ExchangeRateMaintenanceJobs jobs =
        new ExchangeRateMaintenanceJobs(
            activeLedgerCurrencies, refreshService, Clock.fixed(T0, ZoneOffset.UTC));
    when(activeLedgerCurrencies.activeSourcesToBases()).thenReturn(sourcesToBases());

    jobs.refreshRates();

    verify(refreshService)
        .refresh(
            eq(LocalDate.of(2026, 12, 26)),
            eq(LocalDate.of(2026, 12, 29)),
            eq("USD"),
            eq(Set.of("CNY")));
    verify(refreshService)
        .refresh(
            eq(LocalDate.of(2026, 12, 26)),
            eq(LocalDate.of(2026, 12, 29)),
            eq("EUR"),
            eq(Set.of("CNY")));
    verifyNoMoreInteractions(refreshService);
  }

  /** 反射拿 {@code refreshRates} 方法（CUR-U08 用）。 */
  private static Method reflectRefreshRatesMethod() {
    try {
      return ExchangeRateMaintenanceJobs.class.getMethod("refreshRates");
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException("refreshRates 方法不存在", e);
    }
  }
}
