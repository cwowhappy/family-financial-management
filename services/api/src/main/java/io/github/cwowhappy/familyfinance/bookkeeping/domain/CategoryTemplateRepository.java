package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 预置分类种子表的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface CategoryTemplateRepository {

  /**
   * 全部 53 行种子（功能规格总览 5.1 节：收入 24 行、支出 29 行）。同一个类型内按 {@code sortOrder} 升序； 类型之间的先后不承诺，调用方不要依赖
   * （复制预置分类不依赖顺序，设计 1.4 节）。
   */
  List<CategoryTemplateView> findAllOrdered();

  /**
   * 按标识读一行种子（F-005 决策 18）：系统代建的行在被合并或删除之后按预置行补建分类时用（设计 1.4.2 节）。 不在时为空——三个预置行的标识写死在 {@code
   * PresetCategoryLocator} 里，取不到是程序错误。
   */
  Optional<CategoryTemplateView> findById(UUID id);
}
