package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 标签的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；每个查询方法都带账本的标识（账本的隔离）。 */
public interface TagRepository {

  /**
   * 保存单个：没保存过的插入（persist），保存过的更新（merge），返回受管实例。
   *
   * <p>写操作立即刷出（flush）：账本内不重名的唯一约束（ux_tags_ledger_id_name）的违例 在 save 处抛出（注入的 EntityManager 是 Spring
   * 的共享代理，违例在这里已被翻译）， 应用服务的 try/catch 才接得住、翻成 {@code TAG_NAME_DUPLICATE}；没有这一步，违例要等外层事务提交时才冒出来，
   * 应用服务拦不住，并发的重名会变成 500（设计 1.6 节）。
   */
  Tag save(Tag tag);

  /** 一个账本的全部标签，按名称排（设计 1.3 节 {@code GET /tags} 的顺序；名称相同时按标识兜底，结果稳定）。 */
  List<Tag> findByLedgerId(UUID ledgerId);

  /** 按账本和标识读一个标签：不在这一账本里时为空（账本的隔离）；改名和删除时用它（TAG-I09、TAG-I13）。 */
  Optional<Tag> findByLedgerIdAndId(UUID ledgerId, UUID tagId);

  /**
   * 按账本和名称读一个标签：重名（TAG_NAME_DUPLICATE）和改名时排除自己（TAG-I10）要核对它。 传入的名称要先去掉首尾空白（和 {@link
   * Tag#create}、{@link Tag#rename} 的口径一致）：库里存的都是去过的，带着空白查不到（TAG-I05 里带空白的 “ 可报销 ”）。
   */
  Optional<Tag> findByLedgerIdAndName(UUID ledgerId, String name);

  /** 一个账本的标签数：上限 50 个的核对用（TAG_LIMIT_EXCEEDED，验收 29）。 */
  long countByLedgerId(UUID ledgerId);

  /** 删除：物理删除（标签没有已删除的状态，决策 10）。在外层事务里删，有外层事务时加入，没有时（集成测试）自己开一个。 */
  void delete(Tag tag);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：把这个账本下的标签全部物理删除，返回删了几笔。
   *
   * <p>批量删除（{@code @Modifying} 的 JPQL）绕过持久化上下文，所在事务里不要把这个账本的 {@link Tag} 聚合当成最新的来读。
   */
  int deleteAllByLedgerId(UUID ledgerId);
}
