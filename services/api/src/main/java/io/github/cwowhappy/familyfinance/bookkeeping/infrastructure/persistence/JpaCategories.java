package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaCategories extends JpaRepository<Category, UUID> {

  /** 一个账本的全部分类；类型和排序由仓储的实现排（“按类型”按枚举的声明顺序，数据库里是文本）。 */
  List<Category> findByLedgerId(UUID ledgerId);

  /** 一个账本里给定状态的分类；类型和排序同上，由仓储的实现排。 */
  List<Category> findByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status);

  /** 按账本和标识读一个分类：不在这一账本里时为空（账本的隔离，设计 2.5 节）。 */
  Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id);

  /** 按账本和预置行的标识读一个分类（F-005 决策 18）：系统代建的行按链接找回分类，状态不看。 */
  Optional<Category> findByLedgerIdAndTemplateId(UUID ledgerId, UUID templateId);

  /**
   * 按账本、类型和名称读一个一级分类（{@code parent_id is null}，F-005 决策 18）：回填之前就改了名的老账本 按 (type, name)
   * 兜底找；账本、类型、父分类、名称上有唯一索引，最多一行。
   */
  @Query(
      "select c from Category c where c.ledgerId = :ledgerId and c.type = :type"
          + " and c.parentId is null and c.name = :name")
  Optional<Category> findTopLevelByLedgerIdAndTypeAndName(
      @Param("ledgerId") UUID ledgerId,
      @Param("type") CategoryType type,
      @Param("name") String name);

  /**
   * 锁住并取回账本里指定的这些分类（设计 1.5 节；决策 04）：悲观写锁加在方法声明上（先例：{@code JpaAccounts#findAllForUpdate}），不用原生 SQL。
   * 排序由查询保证——按标识从小到大，两个事务各锁多个分类时按同一个顺序拿锁，才不会互相等着。
   *
   * <p>这个版本（Spring Data JPA 4.1.4 带的 Hibernate ORM 7.4）里 {@code PESSIMISTIC_WRITE} 经 {@code
   * PostgreSQLDialect.getForUpdateString()} 发到 PostgreSQL 的是 {@code for no key update}（样本见 {@code
   * CategoryLockingTest}）：挡得住同一行的并发修改（另一个事务的同一把锁要等它提交）， 又不像 {@code for update}
   * 那样连引用它的外键插入、唯一约束检查都挡。 要在事务里调用才生效（没有事务时 Hibernate 抛 {@code
   * TransactionRequiredException}），锁在事务结束才放开。
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from Category c where c.ledgerId = :ledgerId and c.id in :ids order by c.id")
  List<Category> findAllForUpdate(
      @Param("ledgerId") UUID ledgerId, @Param("ids") Collection<UUID> ids);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：这个账本下的分类全部物理删除，父子在同一条 delete 里一起删—— 自引用外键 {@code
   * fk_categories_parent_id_ledger_id} 是 NO ACTION，PostgreSQL 在语句结束时才核对， 语句结束时这个账本的行已经全部不在，不会拦。
   * JPQL 的批量删除绕过持久化上下文，所在事务里不要把 {@code Category} 的聚合当成最新的来读； 条件里 {@code ledger_id = ?} 走 {@code
   * ix_categories_ledger_id}。
   */
  @Modifying
  @Query("delete from Category c where c.ledgerId = :ledgerId")
  int deleteAllByLedgerId(@Param("ledgerId") UUID ledgerId);
}
