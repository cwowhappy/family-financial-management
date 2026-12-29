package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.currency.domain.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaCurrencies extends JpaRepository<Currency, UUID> {

  /** 按代码读一个币种：表里没有时为空。 */
  Optional<Currency> findByCode(String code);

  /** 读全部币种，按代码字典序升序（设计 2.1 节的清单接口，F-005）。 */
  List<Currency> findAllByOrderByCodeAsc();
}
