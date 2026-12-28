package io.github.cwowhappy.familyfinance.family.domain;

import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 家庭（设计 1.2 节的 {@code families}）：聚合根，聚合内带着成员关系（{@link FamilyMembership}）和邀请（{@link Invitation}）。
 * 人数的上限、管理员的唯一、有效邀请的唯一这些规则在聚合里断言（设计 1.2 节的方法表）， 断言在家庭的行锁（{@code
 * FamilyRepository.findForUpdate}）之下成立（决策 01）。
 *
 * <p>名称去掉首尾空白后 2 到 20 个字；头像不选落缺省的 {@code default}（长度的校验在接口边缘，聚合不管）。 标识在构造时由调用方生成（决策
 * 13），主键由应用赋值，所以带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。
 * 写方法（各状态变化）的时间由调用方传入，聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记（照 {@code
 * bookkeeping.domain.Tag} 的写法）。聚合内部的成员关系、邀请的标识由聚合用传入的时刻生成（UUIDv7，数据模型 3.5 节）。
 */
@Entity
@Table(name = "families")
public class Family {

  /** 名称的上下限：去掉首尾空白后 2 到 20 个字（FS-ACC-03 输入字段）。 */
  private static final int NAME_MIN_CODE_POINTS = 2;

  private static final int NAME_MAX_CODE_POINTS = 20;

  /** 缺省头像：预置图标集里的键（设计 2.1 节：不选用系统默认头像）。 */
  public static final String DEFAULT_AVATAR = "default";

  /** 状态正常的成员的上限：10 个（ACC-R01）。 */
  private static final int MAX_ACTIVE_MEMBERS = 10;

  /** 邀请的有效期：7 天（FS-ACC-04）。 {@code Invitation} 的构造用。 */
  static final long INVITATION_VALIDITY_SECONDS = Duration.ofDays(7).toSeconds();

  @Id private UUID id;

  @Column(name = "name", length = 20, nullable = false)
  private String name;

  @Column(name = "avatar", length = 64, nullable = false)
  private String avatar;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private FamilyStatus status;

  /** 创建人：创建家庭的用户（外键 created_by，设计 3.2 节）。 */
  @Column(name = "created_by", nullable = false)
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 成员关系（聚合内部的实体），随聚合一起保存。 */
  @OneToMany(mappedBy = "family", cascade = CascadeType.ALL, orphanRemoval = true)
  private Set<FamilyMembership> memberships = new LinkedHashSet<>();

  /** 邀请（聚合内部的实体），随聚合一起保存。 */
  @OneToMany(mappedBy = "family", cascade = CascadeType.ALL, orphanRemoval = true)
  private Set<Invitation> invitations = new LinkedHashSet<>();

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Family() {}

  /**
   * 建家庭（FS-ACC-03 处理逻辑第 1、2 步）：状态正常、头像不选落缺省，并创建本人的成员关系（管理员、正常、加入方式“创建家庭”）。
   * 有没有已经属于别的家庭（BR-01）由应用服务先核对，数据库的带条件的唯一索引兜底（决策 03）。
   *
   * @param id 家庭的标识，由应用生成（决策 13）
   * @param name 名称，去掉首尾空白后 2 到 20 个字
   * @param avatar 头像，预置图标集里的键，不选传 {@code Optional.empty()}
   * @param creatorUserId 创建家庭并成为管理员的用户
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Family create(
      UUID id, String name, Optional<String> avatar, UUID creatorUserId, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(avatar, "头像不能为空");
    Objects.requireNonNull(creatorUserId, "创建人不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    Family family = new Family();
    family.id = id;
    family.name = checkName(name);
    family.avatar = avatar.orElse(DEFAULT_AVATAR);
    family.status = FamilyStatus.ACTIVE;
    family.createdBy = creatorUserId;
    family.createdAt = now;
    family.updatedAt = now;
    family.addMembership(
        new FamilyMembership(
            UuidV7Generator.next(now),
            creatorUserId,
            FamilyRole.ADMIN,
            JoinMethod.CREATED,
            creatorUserId,
            now));
    return family;
  }

  /**
   * 改名称和头像（FS-ACC-03 处理逻辑）：名称规则和创建的相同。 家庭是已解散的不能再改——解散之后所有成员关系都已结束，没有可以改它的人（控制者的裁决，见 FAM-U03）。
   *
   * <p>要改的值先核对再赋值：核对不过时对象保持原样。
   */
  public void change(String name, Optional<String> avatar, Instant now) {
    Objects.requireNonNull(avatar, "头像不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == FamilyStatus.DISSOLVED) {
      throw new FamilyException(FamilyErrorCode.ACC_NOT_A_MEMBER, "家庭已解散，不能再修改");
    }
    String checkedName = checkName(name);
    this.name = checkedName;
    this.avatar = avatar.orElse(DEFAULT_AVATAR);
    this.updatedAt = now;
  }

  /** 取这个用户状态正常的成员关系（设计 1.2 节）：接口层用它在调聚合之前判“是不是成员”（不是时接口返回 404）、 判角色；它也是聚合里各方法的操作人核对的第一步。 */
  public FamilyMembership requireActiveMembership(UUID userId) {
    Objects.requireNonNull(userId, "用户不能为空");
    return activeMembershipOf(userId)
        .orElseThrow(
            () -> new FamilyException(FamilyErrorCode.ACC_NOT_A_MEMBER, "这个用户不在家庭里，或者已经离开"));
  }

  /**
   * 生成一条邀请（FS-ACC-04 处理逻辑第 1、2 步）：作废现有的有效邀请（不管过没过期——数据库的带条件的唯一索引
   * 只认状态，过期但状态还有效的邀请也占着唯一的名额），再加一条新的（有效期 7 天）。 邀请码由应用服务生成并查重（决策 12）。
   *
   * <p>重新生成要分两步保存：先 {@link #beginInvitationIssue} 并 {@code saveAndFlush}，再 {@link
   * #completeInvitationIssue} （设计 1.2 节末段：Hibernate 刷出去的次序是先插入、后更新，作废旧邀请和加入新邀请放在同一步里，
   * 新邀请的插入会先于旧邀请的更新发出去，撞 {@code ux_invitations_family_active}——INV-I05 验过）。
   * 这个方法把两步合在一起，给内存里的聚合用（领域单元测试、{@code TestFamilies} 的造数要经 {@code saveAndFlush} 分开调两步）；应用服务分两步调。
   */
  public void issueInvitation(UUID actor, String code, Instant now) {
    beginInvitationIssue(actor, now);
    completeInvitationIssue(actor, code, now);
  }

  /**
   * 生成邀请的第一步（两步保存的前半）：核对操作人是管理员（{@code ACC_ADMIN_REQUIRED}）、 状态正常的成员少于 10 个（{@code
   * ACC_MEMBER_LIMIT_EXCEEDED}），作废现有的有效邀请。 应用服务在它之后 {@code saveAndFlush}（把作废刷出去），再调 {@link
   * #completeInvitationIssue} 加新的—— 所以人数的核对和作废都在生成码之前，满员的家庭不再白白生成（INV-I06 的编排）。
   */
  public void beginInvitationIssue(UUID actor, Instant now) {
    requireAdmin(actor);
    requireMemberLimitNotReached();
    invalidateActiveInvitations(now);
  }

  /**
   * 生成邀请的第二步（两步保存的后半）：加一条新的邀请（有效期 7 天，创建人就是生成邀请的管理员）。 在第一步把作废刷出去之后再调，否则新邀请的插入会先于旧邀请的更新发出去， 撞 {@code
   * ux_invitations_family_active}（设计 1.2 节末段）。
   */
  public void completeInvitationIssue(UUID actor, String code, Instant now) {
    Objects.requireNonNull(code, "邀请码不能为空");
    addInvitation(new Invitation(UuidV7Generator.next(now), code, actor, now));
  }

  /**
   * 凭邀请码加入（FS-ACC-04 处理逻辑第 7 步）：邀请变为已使用、记下使用人，加一条成员关系（成员、正常、接受邀请）。 判断的次序照设计 1.2
   * 节的方法表：先邀请（码在这个家庭里、状态有效、没过期，否则 {@code ACC_INVITATION_INVALID}）， 再这个人不是状态正常的成员（{@code
   * ACC_ALREADY_MEMBER}），再人数（{@code ACC_MEMBER_LIMIT_EXCEEDED}）。
   */
  public void acceptInvitation(UUID actor, String code, Instant now) {
    Objects.requireNonNull(code, "邀请码不能为空");
    Invitation invitation =
        invitations.stream()
            .filter(candidate -> candidate.getCode().equals(code) && candidate.isActiveAt(now))
            .findFirst()
            .orElseThrow(() ->
                new FamilyException(
                    FamilyErrorCode.ACC_INVITATION_INVALID, "邀请码不存在、已失效或已过期，请联系管理员重新生成"));
    if (activeMembershipOf(actor).isPresent()) {
      throw new FamilyException(FamilyErrorCode.ACC_ALREADY_MEMBER, "已经是这个家庭的成员，不能再接受邀请");
    }
    requireMemberLimitNotReached();
    invitation.markUsed(actor, now);
    addMembership(
        new FamilyMembership(
            UuidV7Generator.next(now), actor, FamilyRole.MEMBER, JoinMethod.INVITED, actor, now));
  }

  /**
   * 转让管理员（FS-ACC-05 处理逻辑第 3 步）：接任的人成为管理员、操作人成为成员； 作废现有的有效邀请——生成它的管理员不再是管理员（需求 12）。
   * 判断的次序：操作人是管理员；家庭里另有状态正常的成员；接任的是这个家庭里状态正常的成员（接任自己不算）。
   *
   * @param successorId 接任的成员关系的标识
   */
  public void transferAdmin(UUID actor, UUID successorId, Instant now) {
    Objects.requireNonNull(successorId, "接任的成员关系不能为空");
    FamilyMembership membershipOfActor = requireAdmin(actor);
    boolean hasOtherMember =
        memberships.stream()
            .anyMatch(m ->
                m.getStatus() == MembershipStatus.ACTIVE
                    && !m.getId().equals(membershipOfActor.getId()));
    if (!hasOtherMember) {
      throw new FamilyException(
          FamilyErrorCode.ACC_ADMIN_TRANSFER_LAST_MEMBER, "家庭里只有你一位成员，先邀请家人加入再转让");
    }
    FamilyMembership successor =
        memberships.stream()
            .filter(m ->
                m.getId().equals(successorId)
                    && m.getStatus() == MembershipStatus.ACTIVE
                    && !m.getId().equals(membershipOfActor.getId()))
            .findFirst()
            .orElseThrow(() ->
                new FamilyException(
                    FamilyErrorCode.ACC_ADMIN_TRANSFER_TARGET_INVALID,
                    "接任的人不是这个家庭里状态正常的成员，选一位在册的成员再转让"));
    successor.changeRole(FamilyRole.ADMIN, now);
    membershipOfActor.changeRole(FamilyRole.MEMBER, now);
    invalidateActiveInvitations(now);
  }

  /**
   * 移除成员（FS-ACC-08 处理逻辑第 2 步）：目标变为已移除（被移除）；作废现有的有效邀请。
   * 判断的次序：操作人是管理员；目标是这个家庭里状态正常的成员；目标不是管理员（有且只有一位管理员，管理员不能被移除，BR-04）。
   *
   * @param targetId 要移除的成员关系的标识
   */
  public void removeMember(UUID actor, UUID targetId, Instant now) {
    Objects.requireNonNull(targetId, "要移除的成员关系不能为空");
    requireAdmin(actor);
    FamilyMembership target = activeMembershipById(targetId);
    if (target.getRole() == FamilyRole.ADMIN) {
      throw new FamilyException(FamilyErrorCode.ACC_ADMIN_CANNOT_BE_REMOVED, "管理员不能被移除，先转让管理员再操作");
    }
    target.markRemoved(now);
    invalidateActiveInvitations(now);
  }

  /**
   * 退出家庭（FS-ACC-08 处理逻辑第 1 步）：操作人的成员关系变为已退出（主动退出）。
   * 不作废邀请（FAM-U13）：邀请还能给别人用。判断的次序：操作人是状态正常的成员；不是管理员（BR-04： 先转让管理员再退出）。
   */
  public void leave(UUID actor, Instant now) {
    FamilyMembership membership = requireActiveMembership(actor);
    if (membership.getRole() == FamilyRole.ADMIN) {
      throw new FamilyException(FamilyErrorCode.ACC_ADMIN_CANNOT_LEAVE, "管理员不能退出家庭，先转让管理员再退出");
    }
    membership.markLeft(now);
  }

  /**
   * 解散家庭（FS-ACC-09 处理逻辑第 2 到 4 步）：家庭变为已解散；状态正常的成员关系全部变为已移除（家庭解散）；
   * 有效邀请变为已失效。已结束的成员关系和已使用的邀请是历史记录，不变。 账本的数据删除和档案的删除由应用服务在同一事务里编排（决策 06）。
   */
  public void dissolve(UUID actor, Instant now) {
    requireAdmin(actor);
    this.status = FamilyStatus.DISSOLVED;
    this.updatedAt = now;
    memberships.stream()
        .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
        .forEach(m -> m.markDissolved(now));
    invalidateActiveInvitations(now);
  }

  /** 状态正常的成员关系，按加入时间、再按标识排（设计 1.2 节）。返回的是只读副本。 */
  public List<FamilyMembership> activeMemberships() {
    return memberships.stream()
        .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
        .sorted(
            Comparator.comparing(FamilyMembership::getJoinedAt)
                .thenComparing(FamilyMembership::getId))
        .toList();
  }

  /** 现在算数的邀请：状态有效且有效期至不早于 {@code now}（过期的算没有，不改状态）。 同一家庭同时最多一条（聚合保证，数据库的带条件的唯一索引兜底），找到第一条即返回。 */
  public Optional<Invitation> activeInvitation(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    return invitations.stream().filter(invitation -> invitation.isActiveAt(now)).findFirst();
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getAvatar() {
    return avatar;
  }

  public FamilyStatus getStatus() {
    return status;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  /** 全部的成员关系（含已结束的），按加入时间、标识排。包内可见：聚合的内部实体不对外，领域单元测试断言用。 */
  List<FamilyMembership> memberships() {
    List<FamilyMembership> all = new ArrayList<>(memberships);
    all.sort(
        Comparator.comparing(FamilyMembership::getJoinedAt).thenComparing(FamilyMembership::getId));
    return all;
  }

  /** 全部的邀请（含已失效、已使用的），按创建时间、标识排。包内可见：聚合的内部实体不对外，领域单元测试断言用。 */
  List<Invitation> invitations() {
    List<Invitation> all = new ArrayList<>(invitations);
    all.sort(Comparator.comparing(Invitation::getCreatedAt).thenComparing(Invitation::getId));
    return all;
  }

  /**
   * 直接挂一条邀请（不经过 {@link #issueInvitation} 的规则核对）。包内可见的测试辅助： “满员的家庭还挂着一条有效邀请”这个前置状态用公开方法造不出来 （第 10
   * 个成员一加入，最后一条邀请就变成已使用，而满员之后生成邀请又被人数拦下），FAM-U08 的第五行要用它。
   */
  void attachInvitationForTesting(UUID id, String code, UUID createdBy, Instant now) {
    addInvitation(new Invitation(id, code, createdBy, now));
  }

  @PrePersist
  void onCreate() {
    persisted = true;
  }

  /** 从数据库读出时不经过构造方法，“已保存”的标记要在这里补回来。 */
  @PostLoad
  void onLoad() {
    persisted = true;
  }

  /** 把内部的成员关系接进聚合。 */
  private void addMembership(FamilyMembership membership) {
    membership.attachTo(this);
    this.memberships.add(membership);
  }

  /** 把内部的邀请接进聚合。 */
  private void addInvitation(Invitation invitation) {
    invitation.attachTo(this);
    this.invitations.add(invitation);
  }

  /**
   * 操作人必须是管理员（GR-05）：不是状态正常的成员是 {@code ACC_NOT_A_MEMBER}（接口层先判过，这里是第二道保险）， 是成员不是管理员是 {@code
   * ACC_ADMIN_REQUIRED}。返回操作人的成员关系。
   */
  private FamilyMembership requireAdmin(UUID actor) {
    FamilyMembership membership = requireActiveMembership(actor);
    if (membership.getRole() != FamilyRole.ADMIN) {
      throw new FamilyException(FamilyErrorCode.ACC_ADMIN_REQUIRED, "只有管理员能做这个操作，请管理员处理");
    }
    return membership;
  }

  /** 状态正常的成员少于 10 个（ACC-R01）。 */
  private void requireMemberLimitNotReached() {
    if (activeMembershipCount() >= MAX_ACTIVE_MEMBERS) {
      throw new FamilyException(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED, "家庭成员已满 10 人，不能再加入");
    }
  }

  /** 作废状态有效的邀请（重新生成、转让管理员、移除成员、解散都要作废，需求 12；过期但状态还有效的也占唯一的名额）。 */
  private void invalidateActiveInvitations(Instant now) {
    invitations.stream()
        .filter(invitation -> invitation.getStatus() == InvitationStatus.ACTIVE)
        .forEach(invitation -> invitation.invalidate(now));
  }

  /** 用户状态正常的成员关系，没有时为空。直接找状态正常的记录：再次加入的用户同时有已结束的记录和正常的记录（决策 05）。 */
  private Optional<FamilyMembership> activeMembershipOf(UUID userId) {
    return memberships.stream()
        .filter(m -> m.getUserId().equals(userId) && m.getStatus() == MembershipStatus.ACTIVE)
        .findFirst();
  }

  /** 标识对应的状态正常的成员关系，不是或者已结束抛 {@code ACC_NOT_A_MEMBER}（移除的目标核对）。 */
  private FamilyMembership activeMembershipById(UUID membershipId) {
    return memberships.stream()
        .filter(m -> m.getId().equals(membershipId) && m.getStatus() == MembershipStatus.ACTIVE)
        .findFirst()
        .orElseThrow(
            () -> new FamilyException(FamilyErrorCode.ACC_NOT_A_MEMBER, "要操作的不是这个家庭里状态正常的成员"));
  }

  /** 状态正常的成员数（上限的核对用）。 */
  private long activeMembershipCount() {
    return memberships.stream().filter(m -> m.getStatus() == MembershipStatus.ACTIVE).count();
  }

  /** 核对名称：去掉首尾空白后 2 到 20 个字（FS-ACC-03 输入字段；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
  private static String checkName(String name) {
    Objects.requireNonNull(name, "名称不能为空");
    String trimmed = name.trim();
    if (trimmed.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称不能为空",
          List.of(new ErrorDetail("name", "NOT_BLANK", "名称不能为空")));
    }
    int length = trimmed.codePointCount(0, trimmed.length());
    if (length < NAME_MIN_CODE_POINTS || length > NAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称是 2 到 20 个字",
          List.of(new ErrorDetail("name", "SIZE", "名称是 2 到 20 个字")));
    }
    return trimmed;
  }
}
