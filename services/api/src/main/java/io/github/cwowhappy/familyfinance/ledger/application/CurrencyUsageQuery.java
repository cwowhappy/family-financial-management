package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrencyUsage;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * 账本里哪些币种有账户在用（F-005 的设计 1.7 节）：账本设置停用币种前要核对“还有没有账户用着它”—— 账户的数据在 {@code bookkeeping}， {@code
 * ledger} 不读它的表，定义这个端口问 {@code bookkeeping} 要（F-004 决策 04 的端口做法：接口在用方、实现在数据方， 实现是 {@code
 * bookkeeping.application.CurrencyUsageQueryImpl}，依赖方向 ledger → bookkeeping，没有构造注入的环）。
 */
public interface CurrencyUsageQuery {

  /**
   * 给定的代码里哪些币种有账户在用（含已归档的账户，需求第 10 条）：只返回在用的， 账户名按账户列表的次序（{@code findAllByLedgerId}
   * 的排序）；给定的代码一个都没在用时返回空列表。
   *
   * @param ledgerId 账本的标识
   * @param currencyCodes 要核对的币种代码
   * @return 在用的币种和它们各自的账户名
   */
  List<CurrencyUsage> usagesBy(UUID ledgerId, Collection<String> currencyCodes);
}
