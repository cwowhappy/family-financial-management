package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaMemberProfiles extends JpaRepository<MemberProfile, UUID> {

  /** 一个家庭的全部档案（含已归档的）。 */
  List<MemberProfile> findByFamilyId(UUID familyId);

  /** 一个家庭里指定状态的档案（includeArchived 为假时只取正常的）。 */
  List<MemberProfile> findByFamilyIdAndStatus(UUID familyId, ProfileStatus status);

  /** 按家庭和标识读一个档案：不在这一家庭里时为空（家庭的隔离）。 */
  Optional<MemberProfile> findByFamilyIdAndId(UUID familyId, UUID id);

  /** 一条成员关系绑定的档案（BR-03：一个成员最多一个），没有绑定时为空。 */
  Optional<MemberProfile> findByMembershipId(UUID membershipId);

  /** 一批成员关系绑定的档案（成员列表里一次取齐）。 */
  List<MemberProfile> findByMembershipIdIn(Collection<UUID> membershipIds);

  /** 一个家庭的档案数（含已归档的）：上限 20 个的核对用（ACC-R01）。 */
  long countByFamilyId(UUID familyId);

  /** 删除一个家庭的全部档案（解散家庭时，决策 06）：批量删除，照 {@code recategorize} 的写法，绕过持久化上下文。 */
  @Modifying
  @Query("delete from MemberProfile p where p.familyId = :familyId")
  void deleteByFamilyId(@Param("familyId") UUID familyId);
}
