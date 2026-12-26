package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;

/** 预置分类种子表的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface CategoryTemplateRepository {

  /**
   * 全部 53 行种子（功能规格总览 5.1 节：收入 24 行、支出 29 行）。同一个类型内按 {@code sortOrder} 升序； 类型之间的先后不承诺，调用方不要依赖
   * （复制预置分类不依赖顺序，设计 1.4 节）。
   */
  List<CategoryTemplateView> findAllOrdered();
}
