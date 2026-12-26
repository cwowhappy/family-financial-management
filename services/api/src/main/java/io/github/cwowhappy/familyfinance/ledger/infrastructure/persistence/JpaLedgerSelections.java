package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaLedgerSelections extends JpaRepository<LedgerSelection, UUID> {

  /** 用户记下的选择（每个用户最多一行，决策 05）。 */
  Optional<LedgerSelection> findByUserId(UUID userId);
}
