package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 资金账户的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。
 *
 * <p>每个查询都带账本的标识：账户只在自己账本的路径下可见（GR-05、GR-03，账本的隔离）。
 */
public interface AccountRepository {

  /** 保存：没保存过的插入（persist），保存过的更新（merge）。返回受管实例。 */
  Account save(Account account);

  /** 按账本和标识读一个账户：账户不在这一账本里时为空（设计 2.5 节，不越界）。 */
  Optional<Account> findById(UUID ledgerId, UUID accountId);

  /** 一个账本的账户，按 sort_order、created_at 排；includeArchived 为假时只取正常的。 */
  List<Account> findAllByLedgerId(UUID ledgerId, boolean includeArchived);

  /**
   * 锁住并取回账本里指定的这些账户（设计 1.5 节；决策 04）：悲观写锁（这个版本发到 PostgreSQL 的是 “for no key
   * update”），按标识从小到大排——两个事务各锁多个账户时按同一个顺序拿锁，才不会互相等着。 锁在事务结束才放开，所以只在应用服务的事务里调用；返回受管实例，接着在它上面调修改方法。
   * 空集合直接返回空列表，不发查询。
   */
  List<Account> findAllForUpdate(UUID ledgerId, Collection<UUID> accountIds);

  /** 锁住并取回一个账户（改期初、改类型和币种、归档之前先锁，设计 1.5 节）：其余同 {@link #findAllForUpdate}。 不在这一账本里时为空。 */
  Optional<Account> findByIdForUpdate(UUID ledgerId, UUID accountId);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：把这个账本下的账户全部物理删除，返回删了几笔。
   *
   * <p>批量删除（{@code @Modifying} 的 JPQL）绕过持久化上下文，所在事务里不要把这个账本的 {@link Account} 聚合当成最新的来读。
   */
  int deleteAllByLedgerId(UUID ledgerId);
}
