package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView;
import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.MembershipStatus;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 家庭仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(Family)} 和 {@link #saveAndFlush(Family)}
 * 按聚合自己的“是否已保存”标记区分 persist 和 merge。 事务的边界仍在应用层（代码规范
 * 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class FamilyRepositoryImpl implements FamilyRepository {

  private final JpaFamilies jpaFamilies;

  private final JpaFamilyMemberships jpaMemberships;

  private final JpaInvitations jpaInvitations;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  FamilyRepositoryImpl(
      JpaFamilies jpaFamilies,
      JpaFamilyMemberships jpaMemberships,
      JpaInvitations jpaInvitations,
      EntityManager entityManager,
      TransactionTemplate transactions) {
    this.jpaFamilies = jpaFamilies;
    this.jpaMemberships = jpaMemberships;
    this.jpaInvitations = jpaInvitations;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Family save(Family family) {
    return transactions.execute(status -> mergeOrPersist(family));
  }

  @Override
  public Family saveAndFlush(Family family) {
    return transactions.execute(status -> {
      Family managed = mergeOrPersist(family);
      // 立即把 INSERT/UPDATE 发出去：重新生成邀请分两步保存（先作废并刷出，再加新的，设计 1.2 节末段），
      // 以及紧接着的权限查询（JPQL 之前 Hibernate 会自动刷出，这里刷一遍是保险）都要看到落库后的状态
      entityManager.flush();
      return managed;
    });
  }

  @Override
  public Optional<Family> findById(UUID id) {
    return jpaFamilies.findById(id);
  }

  @Override
  public Optional<Family> findForUpdate(UUID id) {
    // 不在这里包事务：@Lock 要在事务里才生效，锁在事务结束才放开，自己开一个短事务查完锁就没了。
    // 事务的边界在应用服务的公开方法上（决策 01），有外层事务时这里照调即得
    return jpaFamilies.findByIdForUpdate(id);
  }

  @Override
  public Optional<UUID> findByInvitationCode(String code) {
    return jpaInvitations.findFamilyIdByCode(code);
  }

  @Override
  public boolean invitationCodeExists(String code) {
    return jpaInvitations.existsByCode(code);
  }

  @Override
  public Optional<ActiveMembershipView> findActiveMembershipOf(UUID userId) {
    return jpaMemberships.findActiveMembershipView(userId, MembershipStatus.ACTIVE);
  }

  @Override
  public boolean existsActiveMembershipOf(UUID userId) {
    return jpaMemberships.existsByUserIdAndStatus(userId, MembershipStatus.ACTIVE);
  }

  /** 没保存过的插入（persist），保存过的更新（merge），返回受管实例；聚合内的实体靠级联跟着走。 */
  private Family mergeOrPersist(Family family) {
    return family.isNew() ? persist(family) : entityManager.merge(family);
  }

  /** 插入并返回受管实例。 */
  private Family persist(Family family) {
    entityManager.persist(family);
    return family;
  }
}
