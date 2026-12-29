package io.github.cwowhappy.familyfinance.currency.domain;

import java.util.List;
import java.util.Optional;

/** 币种的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；字典由迁移预置，只有只读的查询（设计 1.2.1 节）。 */
public interface CurrencyRepository {

  /** 按代码读一个币种：表里没有时为空。 */
  Optional<Currency> findByCode(String code);

  /** 读全部币种，按代码字典序升序（设计 2.1 节的清单接口，F-005）。 */
  List<Currency> findAll();
}
