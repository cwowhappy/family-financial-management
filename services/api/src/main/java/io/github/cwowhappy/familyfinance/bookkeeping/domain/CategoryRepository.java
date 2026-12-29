package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.Collection;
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

  /**
   * 保存单个：没保存过的插入（persist），保存过的更新（merge），返回受管实例。
   *
   * <p>写操作立即刷出（flush）：账本内不重名的唯一约束（ux_categories_ledger_id_type_parent_id_name）的违例 在 save 处抛出（注入的
   * EntityManager 是 Spring 的共享代理，违例在这里已被翻译）， 应用服务的 try/catch 才接得住、翻成 {@code
   * CAT_NAME_DUPLICATE}；没有这一步，违例要等外层事务提交时才冒出来， 应用服务拦不住，并发的重名会变成 500（设计 1.6 节）。
   */
  Category save(Category category);

  /** 一个账本的全部分类，按类型和排序（排序相同时按标识兜底，结果稳定）。 */
  List<Category> findAllByLedgerId(UUID ledgerId);

  /**
   * 一个账本里给定状态的分类，按类型和排序（设计 1.4 节；{@code GET /categories} 用）： 状态传 {@link CategoryStatus#ACTIVE}
   * 时是记账表单的分类选项——隐藏的不给（隐藏是 F-003 的功能， FS-TXN-02 处理逻辑第 4 步），默认值接口核对分类还在时也用它。
   */
  List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status);

  /** 按账本和标识读一个分类：不在这一账本里时为空（账本的隔离）；记账时要核对引用的分类能不能用（FS-TXN-01）。 */
  Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id);

  /**
   * 按账本和预置行的标识读一个分类（F-005 决策 18；设计 1.4.2 节）：系统代建的行按链接找回分类—— 分类改名、隐藏之后链接还在；被合并或物理删除了才为空。
   * 状态不看（隐藏的照用）。一个账本里同一个预置行最多一行。
   */
  Optional<Category> findByLedgerIdAndTemplateId(UUID ledgerId, UUID templateId);

  /**
   * 按账本、类型和名称读一个一级分类（{@code parent_id is null}，F-005 决策 18）：回填之前就改了名的老账本 按 (type, name) 兜底找。
   * 账本、类型、父分类、名称上有唯一索引 （{@code ux_categories_ledger_id_type_parent_id_name}），最多一行。 状态不看（隐藏的照用）。
   */
  Optional<Category> findTopLevelByLedgerIdAndTypeAndName(
      UUID ledgerId, CategoryType type, String name);

  /**
   * 锁住并取回账本里指定的这些分类（设计 1.5 节；决策 04）：悲观写锁（这个版本发到 PostgreSQL 的是 “for no key update”），按标识从小到大排——
   * 两个事务各锁多个分类时按同一个顺序拿锁，才不会互相等着。 锁在事务结束才放开，所以只在应用服务的事务里调用（不在事务里调用会被拒绝，不会静默地不加锁）。 空集合直接返回空列表，不发查询。
   */
  List<Category> findAllForUpdate(UUID ledgerId, Collection<UUID> ids);

  /** 删除：物理删除（分类没有已删除的状态）。在外层事务里删，有外层事务时加入，没有时（集成测试）自己开一个。 */
  void delete(Category category);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：把这个账本下的分类全部物理删除，返回删了几笔。 父子分类在同一条删除语句里一起删——本表的自引用外键
   * （{@code parent_id}）是 NO ACTION，PostgreSQL 在语句结束时才核对， 语句结束时这个账本的行已经全部不在，不会拦（依据见 Task 4 报告）。
   *
   * <p>批量删除（{@code @Modifying} 的 JPQL）绕过持久化上下文，所在事务里不要把这个账本的 {@link Category} 聚合当成最新的来读。
   */
  int deleteAllByLedgerId(UUID ledgerId);
}
