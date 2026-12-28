package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView;
import io.github.cwowhappy.familyfinance.family.domain.FamilyMembership;
import io.github.cwowhappy.familyfinance.family.domain.MembershipStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaFamilyMemberships extends JpaRepository<FamilyMembership, UUID> {

  /**
   * 用户状态正常的成员关系：家庭的标识和角色（BR-01：一个用户同时最多一条，设计 1.2 节）。 JPQL 的构造表达式直接装只读视图，不加载聚合；JPQL 查询之前 Hibernate
   * 会自动刷出待写入的插入 （设计 1.2 节末段：创建家庭、接受邀请之后紧接着查权限要看到刚插入的成员关系）。
   */
  @Query(
      "select new io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView(m.family.id, m.role)"
          + " from FamilyMembership m where m.userId = :userId and m.status = :status")
  Optional<ActiveMembershipView> findActiveMembershipView(
      @Param("userId") UUID userId, @Param("status") MembershipStatus status);

  /** 用户有没有状态正常的成员关系（创建家庭、接受邀请之前的先查，决策 03）。 */
  boolean existsByUserIdAndStatus(UUID userId, MembershipStatus status);
}
