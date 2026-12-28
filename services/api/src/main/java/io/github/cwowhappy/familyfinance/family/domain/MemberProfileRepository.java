package io.github.cwowhappy.familyfinance.family.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 成员档案的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；每个查询方法都带家庭的标识或者成员关系的标识， 不跨家庭（家庭的隔离）。 */
public interface MemberProfileRepository {

  /** 保存单个：没保存过的插入（persist），保存过的更新（merge），返回受管实例。 */
  MemberProfile save(MemberProfile profile);

  /** 按标识读一个档案。 */
  Optional<MemberProfile> findById(UUID id);

  /** 一个家庭的档案；includeArchived 为假时只取状态正常的。状态正常的在前、已归档的在后，各自按创建时间、标识排（设计 2.3 节）。 */
  List<MemberProfile> findByFamilyId(UUID familyId, boolean includeArchived);

  /** 按家庭和标识读一个档案：不在这一家庭里时为空（家庭的隔离；修改、归档、删除时用它）。 */
  Optional<MemberProfile> findByFamilyIdAndId(UUID familyId, UUID id);

  /** 一批档案（成员列表里绑定的档案一次取齐），按姓名、再按标识排。 */
  List<MemberProfile> findByIds(Collection<UUID> ids);

  /** 一条成员关系绑定的档案（记账的默认值、接受邀请时的核对用），没有绑定时为空。 */
  Optional<MemberProfile> findByMembershipId(UUID membershipId);

  /** 一批成员关系绑定的档案（成员列表里一次取齐），按姓名、再按标识排。 */
  List<MemberProfile> findByMembershipIds(Collection<UUID> membershipIds);

  /** 一个家庭的档案数（含已归档的）：上限 20 个的核对用（ACC-R01）。 */
  long countByFamilyId(UUID familyId);

  /** 删除：物理删除（删除和归档是两回事，条件由应用服务核对，设计 1.3 节）。在外层事务里删，有外层事务时加入。 */
  void delete(MemberProfile profile);

  /** 删除一个家庭的全部档案（解散家庭时，决策 06）：批量删除，绕过持久化上下文。 */
  void deleteByFamilyId(UUID familyId);
}
