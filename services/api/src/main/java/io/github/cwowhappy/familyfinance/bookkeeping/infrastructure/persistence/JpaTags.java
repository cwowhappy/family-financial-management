package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaTags extends JpaRepository<Tag, UUID> {

  /** 一个账本的全部标签；名称的排序由仓储的实现排（设计 1.3 节）。 */
  List<Tag> findByLedgerId(UUID ledgerId);

  /** 按账本和标识读一个标签：不在这一账本里时为空（账本的隔离，设计 2.6 节）。 */
  Optional<Tag> findByLedgerIdAndId(UUID ledgerId, UUID tagId);

  /** 按账本和名称读一个标签：不在这一账本里或没有同名时为空。 */
  Optional<Tag> findByLedgerIdAndName(UUID ledgerId, String name);

  /** 一个账本的标签数（上限 50 个的核对用）。 */
  long countByLedgerId(UUID ledgerId);
}
