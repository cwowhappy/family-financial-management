package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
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
interface JpaAccounts extends JpaRepository<Account, UUID> {

  /** 按账本和标识读一个账户：不在这一账本里时为空（账本的隔离，设计 2.5 节）。 */
  Optional<Account> findByIdAndLedgerId(UUID id, UUID ledgerId);

  /** 一个账本的全部账户，按排序、创建时间排（设计 2.1 节列表的顺序）。 */
  List<Account> findByLedgerIdOrderBySortOrderAscCreatedAtAsc(UUID ledgerId);

  /** 一个账本里指定状态的账户，按排序、创建时间排（includeArchived 为假时只取正常的）。 */
  List<Account> findByLedgerIdAndStatusOrderBySortOrderAscCreatedAtAsc(
      UUID ledgerId, AccountStatus status);

  /**
   * 锁住并取回账本里指定的这些账户（设计 1.5 节；决策 04）：悲观写锁加在方法声明上（先例：{@code JpaLedgers} 的 {@code @EntityGraph}），不用原生
   * SQL。 排序由查询保证——按标识从小到大，两个事务各锁多个账户时按同一个顺序拿锁，才不会互相等着。
   *
   * <p>这个版本（Spring Data JPA 4.1.4 带的 Hibernate ORM 7.4）里 {@code PESSIMISTIC_WRITE} 经 {@code
   * PostgreSQLDialect.getForUpdateString()} 发到 PostgreSQL 的是 {@code for no key update}：
   * 挡得住同一行的并发修改（另一个事务的同一把锁要等它提交），又不像 {@code for update} 那样连引用它的外键插入、唯一约束检查都挡。 要在事务里调用才生效（没有事务时
   * Hibernate 抛 {@code TransactionRequiredException}），锁在事务结束才放开。
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.ledgerId = :ledgerId and a.id in :ids order by a.id")
  List<Account> findAllForUpdate(
      @Param("ledgerId") UUID ledgerId, @Param("ids") Collection<UUID> ids);

  /** 同 {@link #findAllForUpdate}，只锁一个账户：改期初、改类型和币种、归档之前先锁（设计 1.5 节）。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.ledgerId = :ledgerId and a.id = :accountId")
  Optional<Account> findByIdForUpdate(
      @Param("ledgerId") UUID ledgerId, @Param("accountId") UUID accountId);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：这个账本下的账户全部物理删除。 JPQL 的批量删除绕过持久化上下文，所在事务里不要把 {@code
   * Account} 的聚合当成最新的来读； 条件里 {@code ledger_id = ?} 走 {@code ix_accounts_ledger_id}。
   */
  @Modifying
  @Query("delete from Account a where a.ledgerId = :ledgerId")
  int deleteAllByLedgerId(@Param("ledgerId") UUID ledgerId);
}
