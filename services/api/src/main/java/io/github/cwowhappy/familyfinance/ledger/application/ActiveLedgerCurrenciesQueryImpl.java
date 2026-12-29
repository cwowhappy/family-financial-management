package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.currency.application.ActiveLedgerCurrenciesQuery;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ActiveLedgerCurrenciesQuery} 的实现（设计 1.2.5 节）：遍历状态正常的账本， 每个不等于本位币的启用币种往 {@code map[code]}
 * 里加这个账本的本位币。
 *
 * <p>只依赖 {@link LedgerRepository}，不经任何应用服务—— {@code currency} 的每日任务依赖这个端口，端口再依赖应用服务就会结成 bean
 * 的构造注入的环 （依赖链是 ExchangeRateMaintenanceJobs → 本类 → 仓储，没有环；照 {@code FamilyMembershipQueryImpl} 的先例）。
 * 用 {@link TreeMap} 和 {@link TreeSet}，次序确定（任务按源币种逐个取数，日志和测试都稳定）。 本位币不写死人民币：账本的本位币是什么就为它取什么（M1
 * 里都是人民币，决策 07）。
 */
@Service
public class ActiveLedgerCurrenciesQueryImpl implements ActiveLedgerCurrenciesQuery {

  private final LedgerRepository ledgers;

  public ActiveLedgerCurrenciesQueryImpl(LedgerRepository ledgers) {
    this.ledgers = ledgers;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Set<String>> activeSourcesToBases() {
    // findAllActive 的 join fetch 把启用的币种带了回来，读集合不会再碰数据库
    Map<String, Set<String>> sourcesToBases = new TreeMap<>();
    for (Ledger ledger : ledgers.findAllActive()) {
      String baseCurrency = ledger.getBaseCurrency();
      for (String currencyCode : ledger.getEnabledCurrencies()) {
        if (!currencyCode.equals(baseCurrency)) {
          sourcesToBases.computeIfAbsent(currencyCode, code -> new TreeSet<>()).add(baseCurrency);
        }
      }
    }
    return sourcesToBases;
  }
}
