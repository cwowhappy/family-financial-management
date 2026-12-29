package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaLedgers extends JpaRepository<Ledger, UUID> {

  /** 按标识读账本，启用的币种一起取（聚合要整体读出，设计 2.2 节的账本项）。 */
  @Override
  @EntityGraph(attributePaths = "enabledCurrencies")
  Optional<Ledger> findById(UUID id);

  /** 用户自己的账本，启用的币种一起取；状态由调用方传（只取 ACTIVE）。 */
  @EntityGraph(attributePaths = "enabledCurrencies")
  List<Ledger> findByOwnerUserIdAndStatus(UUID ownerUserId, LedgerStatus status);

  /** 家庭自己的账本，启用的币种一起取；状态由调用方传（只取 ACTIVE）。 */
  @EntityGraph(attributePaths = "enabledCurrencies")
  List<Ledger> findByFamilyIdAndStatus(UUID familyId, LedgerStatus status);

  /**
   * 全部状态正常的账本，启用的币种用 {@code left join fetch} 一起取（任务说明的补充说明点名的写法）： {@code open-in-view: false}
   * 下端口实现在只读事务里读完就返回， 不带回来启用币种的话一读集合就抛 {@code LazyInitializationException}。 {@code left join}
   * 保证没有启用币种的账本也查得出来；取回的聚合根按标识去重（fetch 集合时同一账本多行）。
   */
  @Query("select l from Ledger l left join fetch l.enabledCurrencies where l.status = :status")
  List<Ledger> findAllByStatusFetchingCurrencies(@Param("status") LedgerStatus status);
}
