package io.github.cwowhappy.familyfinance.currency.application;

import java.util.Map;
import java.util.Set;

/**
 * 各状态正常账本启用的币种（不含该账本的本位币）到要为它取数的本位币集合（设计 1.2.5 节）： {@code currency} 模块不读账本的表，定义这个端口问 {@code ledger}
 * 要“该为哪些币种对取数”。键是源币种，值是各账本要为它取数的本位币的并集； 次序确定（按代码字典序），每日任务按源币种逐个取数，日志和测试都稳定。
 *
 * <p>实现在 {@code ledger.application.ActiveLedgerCurrenciesQueryImpl}（F-004 决策 04 的端口做法：接口在用方、
 * 实现在数据方，两个模块不互相依赖）；每日任务（5.1 节）和账本启用新币种的当场补拉（1.3 节）都经它拿币种对。
 */
public interface ActiveLedgerCurrenciesQuery {

  /** 各状态正常账本启用的币种（不含该账本的本位币）到要为它取数的本位币集合，键是源币种。 */
  Map<String, Set<String>> activeSourcesToBases();
}
