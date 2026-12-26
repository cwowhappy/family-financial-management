package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplate;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaCategoryTemplates extends JpaRepository<CategoryTemplate, UUID> {

  /**
   * 全部种子行，按类型、排序，直接投影成种子行的视图（不含标识和时间：复制出的分类用应用新生成的标识，决策 13）。 “按类型”取类型的文本序（支出在前、收入在后），
   * 复制不依赖顺序；种子行的排序 {@code sortOrder} 才是用户看到的顺序。
   */
  @Query(
      "select new io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView("
          + "t.type, t.name, t.passiveIncome, t.principalFlow, t.sortOrder) "
          + "from CategoryTemplate t order by t.type, t.sortOrder")
  List<CategoryTemplateView> findAllOrdered();
}
