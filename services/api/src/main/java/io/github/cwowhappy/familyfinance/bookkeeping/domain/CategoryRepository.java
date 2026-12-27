package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 分类的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；每个查询方法都带账本的标识（账本的隔离）。 */
public interface CategoryRepository {

  /**
   * 批量保存：都是没保存过的插入（复制预置分类是这张表唯一的批量入口）。
   *
   * <p>返回受管实例。
   */
  List<Category> saveAll(List<Category> categories);

  /** 一个账本的全部分类，按类型和排序。 */
  List<Category> findAllByLedgerId(UUID ledgerId);

  /**
   * 一个账本里给定状态的分类，按类型和排序（设计 1.4 节；{@code GET /categories} 用）： 状态传 {@link CategoryStatus#ACTIVE}
   * 时是记账表单的分类选项——隐藏的不给（隐藏是 F-003 的功能， FS-TXN-02 处理逻辑第 4 步），默认值接口核对分类还在时也用它。
   */
  List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status);

  /** 按账本和标识读一个分类：不在这一账本里时为空（账本的隔离）；记账时要核对引用的分类能不能用（FS-TXN-01）。 */
  Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id);
}
