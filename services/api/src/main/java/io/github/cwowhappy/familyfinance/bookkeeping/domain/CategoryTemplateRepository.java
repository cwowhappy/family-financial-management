package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;

/** 预置分类种子表的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface CategoryTemplateRepository {

  /** 全部 53 行种子，按类型、排序（功能规格总览 5.1 节：收入 24 行、支出 29 行）。 */
  List<CategoryTemplateView> findAllOrdered();
}
