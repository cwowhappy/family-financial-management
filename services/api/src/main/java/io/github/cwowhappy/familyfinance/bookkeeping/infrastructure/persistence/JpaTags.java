package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaTags extends JpaRepository<Tag, UUID> {

  /** 一个账本的全部标签；名称的排序由仓储的实现排（设计 1.3 节）。 */
  List<Tag> findByLedgerId(UUID ledgerId);

  /** 按账本和标识读一个标签：不在这一账本里时为空（账本的隔离，设计 2.6 节）。 */
  Optional<Tag> findByLedgerIdAndId(UUID ledgerId, UUID tagId);

  /** 按账本和名称读一个标签：不在这一账本里或没有同名时为空。 */
  Optional<Tag> findByLedgerIdAndName(UUID ledgerId, String name);

  /** 一个账本的标签数（上限 50 个的核对用）。 */
  long countByLedgerId(UUID ledgerId);

  /**
   * 按账本清数据（解散家庭，F-004 设计 1.5、3.3 节；决策 06）：这个账本下的标签全部物理删除。 JPQL 的批量删除绕过持久化上下文，所在事务里不要把 {@code Tag}
   * 的聚合当成最新的来读； 条件里 {@code ledger_id = ?} 走 {@code ux_tags_ledger_id_name} 的前缀。
   */
  @Modifying
  @Query("delete from Tag t where t.ledgerId = :ledgerId")
  int deleteAllByLedgerId(@Param("ledgerId") UUID ledgerId);
}
