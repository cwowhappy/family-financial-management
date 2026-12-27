package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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
}
