package io.github.cwowhappy.familyfinance.currency.application;

import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 汇率的每日更新任务（设计 5.1 节，决策 02）：每天早上上海时间 08:30（即 UTC 00:30，Frankfurter 翻日后半小时），
 * 对每个在用的源币种取它到各本位币最近三天的区间，逐日 {@code upsert}（迟发布的汇率和上一次失败的日子由区间补上）。
 *
 * <p>只编排：当前日期取应用的 {@link Clock}（“今天”按业务时区算，{@link BusinessDates#today}）， 币种对经端口 {@link
 * ActiveLedgerCurrenciesQuery} 问 {@code ledger} 要。一个源币种失败记 WARN、继续下一个，端口读不到币种对同样记 WARN 后本轮直接返回 （需求第
 * 16 条：失败不影响应用的其他功能），方法不向调度器抛任何异常；全部结束记一条 INFO 留痕迹。这里没有事务（出网不在事务里，代码规范 3.8 第 4 条）， {@code refresh}
 * 的每次写由仓储自己开事务。应用启动时不跑：没有 {@code ApplicationRunner}、{@code CommandLineRunner}、
 * {@code @PostConstruct} 一类的启动钩子，{@code @Scheduled} 也不带 {@code initialDelay} （需求第 16 条）。
 */
@Service
public class ExchangeRateMaintenanceJobs {

  private static final Logger log = LoggerFactory.getLogger(ExchangeRateMaintenanceJobs.class);

  /** 每次回补的区间长度（决策 02）：今天 − 3 天到今天，覆盖数据源迟发布一天、上次运行失败和周末。 */
  static final int LOOK_BACK_DAYS = 3;

  private final ActiveLedgerCurrenciesQuery activeLedgerCurrencies;

  private final ExchangeRateRefreshService refreshService;

  private final Clock clock;

  public ExchangeRateMaintenanceJobs(
      ActiveLedgerCurrenciesQuery activeLedgerCurrencies,
      ExchangeRateRefreshService refreshService,
      Clock clock) {
    this.activeLedgerCurrencies = activeLedgerCurrencies;
    this.refreshService = refreshService;
    this.clock = clock;
  }

  /** 更新汇率，每天 08:30（上海时间）：逐个源币种取最近三天的区间；单个失败记 WARN 继续，全部结束记 INFO。 */
  @Scheduled(cron = "0 30 8 * * *", zone = "Asia/Shanghai")
  public void refreshRates() {
    LocalDate today = BusinessDates.today(clock);
    Map<String, Set<String>> sourcesToBases;
    try {
      sourcesToBases = activeLedgerCurrencies.activeSourcesToBases();
    } catch (RuntimeException e) {
      // 端口读不到币种对（仓储不可用一类）同样是“本轮失败、下一轮再取”：记 WARN 直接返回，不向调度器抛
      log.warn("读取各账本要更新的币种对失败，本轮跳过、下一轮再取", e);
      return;
    }
    int succeeded = 0;
    for (Map.Entry<String, Set<String>> source : sourcesToBases.entrySet()) {
      try {
        refreshService.refresh(
            today.minusDays(LOOK_BACK_DAYS), today, source.getKey(), source.getValue());
        succeeded++;
      } catch (RuntimeException e) {
        // 本轮失败、下一轮再取（需求第 16 条）：带源币种和异常记 WARN，继续下一个
        log.warn("更新源币种 {} 的汇率失败，本轮跳过、下一轮再取", source.getKey(), e);
      }
    }
    log.info("汇率更新完成：{} 个源币种里成功 {} 个", sourcesToBases.size(), succeeded);
  }
}
