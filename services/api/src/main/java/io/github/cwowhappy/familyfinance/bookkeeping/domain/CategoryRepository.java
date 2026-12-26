package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.UUID;

/** 分类的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface CategoryRepository {

  /**
   * 批量保存：都是没保存过的插入（复制预置分类是这张表唯一的批量入口）。
   *
   * <p>返回受管实例。
   */
  List<Category> saveAll(List<Category> categories);

  /** 一个账本的全部分类，按类型和排序。 */
  List<Category> findAllByLedgerId(UUID ledgerId);
}
