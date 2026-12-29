package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaLedgers extends JpaRepository<Ledger, UUID> {

  /** 按标识读账本，启用的币种一起取（聚合要整体读出，设计 2.2 节的账本项）。 */
  @Override
  @EntityGraph(attributePaths = "enabledCurrencies")
  Optional<Ledger> findById(UUID id);

  /**
   * 锁住并取回账本（设计 1.6 节）：悲观写锁加在方法声明上（照 {@code JpaFamilies} 的 {@code findByIdForUpdate}）， 不用原生 SQL。
   * 这个版本（Spring Data JPA 4.1.4 带的 Hibernate ORM 7.4）里 {@code PESSIMISTIC_WRITE} 经 {@code
   * PostgreSQLDialect.getForUpdateString()} 发到 PostgreSQL 的是 {@code for no key update}：
   * 挡得住同一行的并发修改，又不连引用它的外键插入、唯一约束检查。要在事务里调用才生效，锁在事务结束才放开。 聚合带着 {@code EnabledCurrency} 的集合（{@code
   * orphanRemoval}），锁查询不用 fetch join—— 锁之后访问集合会再发一条查询，在事务里没问题。
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Ledger l where l.id = :id")
  Optional<Ledger> findByIdForUpdate(@Param("id") UUID id);

  /** 用户自己的账本，启用的币种一起取；状态由调用方传（只取 ACTIVE）。 */
  @EntityGraph(attributePaths = "enabledCurrencies")
  List<Ledger> findByOwnerUserIdAndStatus(UUID ownerUserId, LedgerStatus status);

  /** 家庭自己的账本，启用的币种一起取；状态由调用方传（只取 ACTIVE）。 */
  @EntityGraph(attributePaths = "enabledCurrencies")
  List<Ledger> findByFamilyIdAndStatus(UUID familyId, LedgerStatus status);

  /**
   * 全部状态正常的账本，启用的币种用 {@code left join fetch} 一起取（任务说明的补充说明点名的写法）： {@code open-in-view: false}
   * 下端口实现在只读事务里读完就返回， 不带回来启用币种的话一读集合就抛 {@code LazyInitializationException}。 {@code left join}
   * 保证没有启用币种的账本也查得出来。 {@code distinct} 让每个聚合根在返回的列表里只出现一次——fetch join 给启用了 N 个币种的账本带回 N 行，对带集合
   * fetch join 的实体查询 {@code distinct} 只在对象层去重、不会到 SQL 里加 {@code DISTINCT} （Hibernate 6
   * 起的口径）：没有它去重只是 Hibernate 的隐式行为，仓储的契约要写明（评审补充）。
   */
  @Query(
      "select distinct l from Ledger l left join fetch l.enabledCurrencies where l.status = :status")
  List<Ledger> findAllByStatusFetchingCurrencies(@Param("status") LedgerStatus status);
}
