package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.Invitation;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaInvitations extends JpaRepository<Invitation, UUID> {

  /** 按邀请码找出家庭的标识（接受邀请的第一步）：一条只读的 JPQL，只取家庭的标识（外键列），不加载聚合。 */
  @Query("select i.family.id from Invitation i where i.code = :code")
  Optional<UUID> findFamilyIdByCode(@Param("code") String code);

  /** 邀请码有没有被用过（全部家庭的邀请里唯一，生成前的查重，决策 12）。 */
  boolean existsByCode(String code);
}
