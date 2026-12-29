package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.ledger.application.CurrencyUsageQuery;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrencyUsage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link CurrencyUsageQuery} 的实现（F-005 的设计 1.7 节）：一次读出账本里的账户（{@code findAllByLedgerId} 含已归档的， 需求第
 * 10 条），按请求核对的币种分组，只返回在用的。
 *
 * <p>只依赖本模块的 {@link AccountRepository}（依赖链是 {@code LedgerSettingsService} → 本类 → 仓储， 没有构造注入的环，照
 * {@code FamilyMembershipQueryImpl} 的先例）；账户名按账户列表的次序，不排序—— 提示里的名字和账户页对得上。
 */
@Service
public class CurrencyUsageQueryImpl implements CurrencyUsageQuery {

  private final AccountRepository accounts;

  public CurrencyUsageQueryImpl(AccountRepository accounts) {
    this.accounts = accounts;
  }

  @Override
  @Transactional(readOnly = true)
  public List<CurrencyUsage> usagesBy(UUID ledgerId, Collection<String> currencyCodes) {
    if (currencyCodes.isEmpty()) {
      return List.of();
    }
    // 一次读出账户（含已归档的），按请求核对的币种分组；给定的代码一个都没在用时返回空列表
    Map<String, List<String>> accountNamesByCurrency = new HashMap<>();
    for (Account account : accounts.findAllByLedgerId(ledgerId, true)) {
      if (currencyCodes.contains(account.getCurrencyCode())) {
        accountNamesByCurrency
            .computeIfAbsent(account.getCurrencyCode(), code -> new ArrayList<>())
            .add(account.getName());
      }
    }
    return accountNamesByCurrency.entrySet().stream()
        .map(entry -> new CurrencyUsage(entry.getKey(), List.copyOf(entry.getValue())))
        .toList();
  }
}
