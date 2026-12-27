package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaCategories extends JpaRepository<Category, UUID> {

  /** 一个账本的全部分类；类型和排序由仓储的实现排（“按类型”按枚举的声明顺序，数据库里是文本）。 */
  List<Category> findByLedgerId(UUID ledgerId);

  /** 一个账本里给定状态的分类；类型和排序同上，由仓储的实现排。 */
  List<Category> findByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status);

  /** 按账本和标识读一个分类：不在这一账本里时为空（账本的隔离，设计 2.5 节）。 */
  Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id);
}
