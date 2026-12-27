package io.github.cwowhappy.familyfinance.currency.domain;

import java.util.Optional;

/** 币种的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；这次只有只读的查询（设计 1.1 节）。 */
public interface CurrencyRepository {

  /** 按代码读一个币种：表里没有时为空。 */
  Optional<Currency> findByCode(String code);
}
