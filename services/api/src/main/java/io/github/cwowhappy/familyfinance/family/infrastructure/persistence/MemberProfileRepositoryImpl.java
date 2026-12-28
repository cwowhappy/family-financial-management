package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 成员档案仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(MemberProfile)} 按聚合自己的“是否已保存”标记区分
 * persist 和 merge。 事务的边界仍在应用层（代码规范 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class MemberProfileRepositoryImpl implements MemberProfileRepository {

  private final JpaMemberProfiles jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  MemberProfileRepositoryImpl(
      JpaMemberProfiles jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public MemberProfile save(MemberProfile profile) {
    return transactions.execute(
        status -> profile.isNew() ? persist(profile) : entityManager.merge(profile));
  }

  @Override
  public Optional<MemberProfile> findById(UUID id) {
    return jpa.findById(id);
  }

  @Override
  public List<MemberProfile> findByFamilyId(UUID familyId, boolean includeArchived) {
    List<MemberProfile> profiles =
        includeArchived
            ? jpa.findByFamilyId(familyId)
            : jpa.findByFamilyIdAndStatus(familyId, ProfileStatus.ACTIVE);
    return sortedForListing(profiles);
  }

  @Override
  public Optional<MemberProfile> findByFamilyIdAndId(UUID familyId, UUID id) {
    return jpa.findByFamilyIdAndId(familyId, id);
  }

  @Override
  public List<MemberProfile> findByIds(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      // in :ids 遇到空集合生成不出合法的 SQL：直接返回空，不发查询
      return List.of();
    }
    return sortedByName(jpa.findAllById(ids));
  }

  @Override
  public Optional<MemberProfile> findByMembershipId(UUID membershipId) {
    return jpa.findByMembershipId(membershipId);
  }

  @Override
  public List<MemberProfile> findByMembershipIds(Collection<UUID> membershipIds) {
    if (membershipIds.isEmpty()) {
      // in :membershipIds 遇到空集合生成不出合法的 SQL：直接返回空，不发查询
      return List.of();
    }
    return sortedByName(jpa.findByMembershipIdIn(membershipIds));
  }

  @Override
  public long countByFamilyId(UUID familyId) {
    return jpa.countByFamilyId(familyId);
  }

  @Override
  public void delete(MemberProfile profile) {
    transactions.execute(status -> {
      // 传来的可能是刚保存的受管实例，也可能是别处读出的游离实例：先并进当前事务再删
      MemberProfile managed =
          entityManager.contains(profile) ? profile : entityManager.merge(profile);
      entityManager.remove(managed);
      return null;
    });
  }

  @Override
  public void deleteByFamilyId(UUID familyId) {
    transactions.execute(status -> {
      // 批量删除绕过持久化上下文（照 recategorize 的写法）：调用方的事务里不要再把这个家庭的档案当成最新的来读
      jpa.deleteByFamilyId(familyId);
      return null;
    });
  }

  /**
   * 家庭档案列表的次序（设计 2.3 节）：状态正常的在前、已归档的在后，各自按创建时间、标识，标识兜底（结果稳定）。 {@link #sortedByName}
   * 之外单列一个方法，两个次序各有各的用处。
   */
  private static List<MemberProfile> sortedForListing(List<MemberProfile> profiles) {
    List<MemberProfile> copy = new ArrayList<>(profiles);
    copy.sort(
        Comparator.comparing(
                (MemberProfile profile) -> profile.getStatus() == ProfileStatus.ARCHIVED)
            .thenComparing(MemberProfile::getCreatedAt)
            .thenComparing(MemberProfile::getId));
    return copy;
  }

  /** 按姓名、再按标识（按标识取齐的辅助查询用的），标识兜底（结果稳定）。 */
  private static List<MemberProfile> sortedByName(List<MemberProfile> profiles) {
    List<MemberProfile> copy = new ArrayList<>(profiles);
    copy.sort(Comparator.comparing(MemberProfile::getName).thenComparing(MemberProfile::getId));
    return copy;
  }

  /** 插入并返回受管实例。 */
  private MemberProfile persist(MemberProfile profile) {
    entityManager.persist(profile);
    return profile;
  }
}
