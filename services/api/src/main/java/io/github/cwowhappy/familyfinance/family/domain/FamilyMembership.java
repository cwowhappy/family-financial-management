package io.github.cwowhappy.familyfinance.family.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 家庭的成员关系（设计 1.2 节的 {@code family_memberships}）：家庭聚合的内部实体， 随家庭一起创建、修改和保存，只由聚合构造和变更状态。外键 {@code
 * family_id} 由它自己持有，归属家庭在 {@link #attachTo} 里接上。
 *
 * <p>状态怎么变（设计 1.2 节）：创建和接受邀请时是正常；退出变已退出、被移除和家庭解散变已移除； 已结束的记录不再变，再次加入是新增一条记录（决策
 * 05）。标识由聚合在构造时生成（UUIDv7，决策 13）。
 */
@Entity
@Table(name = "family_memberships")
public class FamilyMembership {

  @Id private UUID id;

  /** 归属的家庭（外键 family_id，设计 3.2 节）。 */
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "family_id", nullable = false)
  private Family family;

  /** 成员的用户。 */
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false)
  private FamilyRole role;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private MembershipStatus status;

  @Enumerated(EnumType.STRING)
  @Column(name = "join_method", nullable = false)
  private JoinMethod joinMethod;

  /** 加入的时刻。 */
  @Column(name = "joined_at", nullable = false)
  private Instant joinedAt;

  /** 离开的时刻，状态正常时为空（CHECK 约束和状态配对，设计 3.2 节）。 */
  @Column(name = "left_at")
  private Instant leftAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "left_reason")
  private LeaveReason leftReason;

  /** 创建人：这一行的操作人不是聚合根，而是不同的成员（加入的人），有审计上的含义（设计 3.2 节的说明）。 */
  @Column(name = "created_by", nullable = false)
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected FamilyMembership() {}

  /** 新的一条成员关系：正常、加入时刻是 now。只由聚合调用，标识由聚合生成；归属的家庭在 {@link #attachTo} 里接上。 */
  FamilyMembership(
      UUID id, UUID userId, FamilyRole role, JoinMethod joinMethod, UUID createdBy, Instant now) {
    this.id = Objects.requireNonNull(id, "标识不能为空");
    this.userId = Objects.requireNonNull(userId, "用户不能为空");
    this.role = Objects.requireNonNull(role, "角色不能为空");
    this.joinMethod = Objects.requireNonNull(joinMethod, "加入方式不能为空");
    this.createdBy = Objects.requireNonNull(createdBy, "创建人不能为空");
    this.status = MembershipStatus.ACTIVE;
    this.joinedAt = Objects.requireNonNull(now, "加入的时刻不能为空");
    this.createdAt = now;
    this.updatedAt = now;
  }

  /** 接进聚合：归属的家庭在这里接上。聚合的工厂调用。 */
  void attachTo(Family family) {
    this.family = Objects.requireNonNull(family, "归属的家庭不能为空");
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public FamilyRole getRole() {
    return role;
  }

  public MembershipStatus getStatus() {
    return status;
  }

  public JoinMethod getJoinMethod() {
    return joinMethod;
  }

  /** 加入的时刻。 */
  public Instant getJoinedAt() {
    return joinedAt;
  }

  /** 离开的时刻，状态正常时为空。 */
  public Optional<Instant> getLeftAt() {
    return Optional.ofNullable(leftAt);
  }

  /** 离开的原因，状态正常时为空。 */
  public Optional<LeaveReason> getLeftReason() {
    return Optional.ofNullable(leftReason);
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

  /** 升降角色（转让管理员用）：只在聚合内调用。 */
  void changeRole(FamilyRole role, Instant now) {
    this.role = Objects.requireNonNull(role, "角色不能为空");
    this.updatedAt = Objects.requireNonNull(now, "当前时间不能为空");
  }

  /** 主动退出（BR-04：管理员不能退出，由聚合判断）。只在聚合内调用。 */
  void markLeft(Instant now) {
    end(MembershipStatus.LEFT, LeaveReason.VOLUNTARY, now);
  }

  /** 被移除。只在聚合内调用。 */
  void markRemoved(Instant now) {
    end(MembershipStatus.REMOVED, LeaveReason.REMOVED, now);
  }

  /** 家庭解散时结束（和被移除同状态，离开原因不同）。只在聚合内调用。 */
  void markDissolved(Instant now) {
    end(MembershipStatus.REMOVED, LeaveReason.DISSOLVED, now);
  }

  /** 结束这条记录：状态、离开时间、离开原因一起写下；已结束的记录不再变（决策 05）。 */
  private void end(MembershipStatus status, LeaveReason reason, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.status = status;
    this.leftAt = now;
    this.leftReason = reason;
    this.updatedAt = now;
  }
}
