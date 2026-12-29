package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplate;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaCategoryTemplates extends JpaRepository<CategoryTemplate, UUID> {

  /**
   * 全部种子行，按类型、排序，直接投影成种子行的视图（带标识：复制出的分类按它链接回种子行，F-005 决策 18； 不带时间，复制出的分类自己的标识仍由应用新生成）。
   * “按类型”取类型的文本序（支出在前、收入在后），复制不依赖顺序；种子行的排序 {@code sortOrder} 才是用户看到的顺序。
   */
  @Query(
      "select new io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView("
          + "t.id, t.type, t.name, t.passiveIncome, t.principalFlow, t.sortOrder) "
          + "from CategoryTemplate t order by t.type, t.sortOrder")
  List<CategoryTemplateView> findAllOrdered();

  /** 按标识读一行种子（同样的构造器投影）：系统代建的行补建分类时用（F-005 决策 18，设计 1.4.2 节）。 */
  @Query(
      "select new io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView("
          + "t.id, t.type, t.name, t.passiveIncome, t.principalFlow, t.sortOrder) "
          + "from CategoryTemplate t where t.id = :id")
  Optional<CategoryTemplateView> findViewById(@Param("id") UUID id);
}
