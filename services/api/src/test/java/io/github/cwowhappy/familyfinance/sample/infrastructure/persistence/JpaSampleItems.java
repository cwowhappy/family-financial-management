package io.github.cwowhappy.familyfinance.sample.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.sample.domain.SampleItem;
import io.github.cwowhappy.familyfinance.sample.domain.SampleItemStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaSampleItems extends JpaRepository<SampleItem, UUID> {

  List<SampleItem> findAllByStatus(SampleItemStatus status);
}
