package io.github.cwowhappy.familyfinance.family.domain;

import java.util.Optional;
import java.util.UUID;

/**
 * 家庭的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。
 *
 * <p>凡是写家庭的（成员关系、邀请、解散），应用服务先 {@link #findForUpdate} 锁家庭的行， 锁完再读聚合、再检查、再改（决策 01；设计 1.7 节）。
 */
public interface FamilyRepository {

  /**
   * 保存单个：没保存过的插入（persist，聚合内的成员关系、邀请跟着插入），保存过的更新（merge， 聚合内的变更跟着更新）。不主动刷出，需要立即见到效果（约束的违例、紧接着的查询）时用
   * {@link #saveAndFlush}。
   */
  Family save(Family family);

  /**
   * 保存并立即刷出：重新生成邀请时先作废旧邀请并立即刷出去，再加新的 —— Hibernate 刷出去的次序是先插入、后更新， 同一步里新邀请的插入会先于旧邀请的更新发出去，撞 {@code
   * ux_invitations_family_active} （设计 1.2 节末段）。
   */
  Family saveAndFlush(Family family);

  /** 按标识读家庭（聚合带着成员关系和邀请）。 */
  Optional<Family> findById(UUID id);

  /** 锁住并取回家庭（设计 1.7 节；决策 01）：悲观写锁加在查询上，锁在事务结束才放开。 不在这里包事务——加锁的查询要在调用方的事务里才生效（事务的边界在应用服务的公开方法上）。 */
  Optional<Family> findForUpdate(UUID id);

  /** 按邀请码找出家庭的标识（接受邀请的第一步：之后按标识加锁再读聚合）。一条只读的 JPQL，只取家庭的标识，不加载聚合。 */
  Optional<UUID> findByInvitationCode(String code);

  /** 邀请码有没有被用过（全局唯一，生成邀请前的查重，决策 12）。 */
  boolean invitationCodeExists(String code);

  /**
   * 用户状态正常的成员关系（BR-01：一个用户同时最多一个）：家庭的标识和角色。 用 JPQL（不用原生 SQL）：创建家庭、接受邀请之后紧接着查权限， JPQL 查询之前 Hibernate
   * 会自动刷出待写入的插入（设计 1.2 节末段）。
   */
  Optional<ActiveMembershipView> findActiveMembershipOf(UUID userId);

  /** 用户有没有状态正常的成员关系（创建家庭、接受邀请之前的先查，决策 03）。 */
  boolean existsActiveMembershipOf(UUID userId);
}
