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
 * 家庭的邀请（设计 1.2 节的 {@code invitations}）：家庭聚合的内部实体，随家庭一起创建、修改和保存， 只由聚合构造和变更状态。外键 {@code family_id}
 * 由它自己持有，归属家庭在 {@link #attachTo} 里接上。
 *
 * <p>状态怎么变（设计 1.2 节）：生成时有效；有人凭它加入变已使用；重新生成、生成它的管理员不再是管理员、 移除成员、家庭解散时变已失效。过期不改状态：有效且有效期至早于现在的按无效处理。
 * 邀请码的格式和全局唯一由数据库的 CHECK 和唯一约束兜底（设计 3.2 节），生成前的查重在应用服务（决策 12）。标识由聚合在构造时生成（UUIDv7，决策 13）。
 */
@Entity
@Table(name = "invitations")
public class Invitation {

  @Id private UUID id;

  /** 归属的家庭（外键 family_id，设计 3.2 节）。 */
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "family_id", nullable = false)
  private Family family;

  /** 邀请码：8 位，数字和大写字母，不含 0、O、1、I（FS-ACC-04 输入字段）。 */
  @Column(name = "code", length = 8, nullable = false)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private InvitationStatus status;

  /** 创建人：生成邀请的管理员（操作人不是聚合根，有审计上的含义，设计 3.2 节的说明）。 */
  @Column(name = "created_by", nullable = false)
  private UUID createdBy;

  /** 有效期至：创建时刻加 7 天。 */
  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  /** 使用人，还没有人用的时候为空（CHECK 约束和状态配对，设计 3.2 节）。 */
  @Column(name = "used_by")
  private UUID usedBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected Invitation() {}

  /** 新的一条邀请：有效、有效期 7 天。只由聚合调用，标识由聚合生成；归属的家庭在 {@link #attachTo} 里接上。 */
  Invitation(UUID id, String code, UUID createdBy, Instant now) {
    Objects.requireNonNull(now, "生成的时刻不能为空");
    this.id = Objects.requireNonNull(id, "标识不能为空");
    this.code = Objects.requireNonNull(code, "邀请码不能为空");
    this.createdBy = Objects.requireNonNull(createdBy, "创建人不能为空");
    this.status = InvitationStatus.ACTIVE;
    this.expiresAt = now.plusSeconds(Family.INVITATION_VALIDITY_SECONDS);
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

  public String getCode() {
    return code;
  }

  public InvitationStatus getStatus() {
    return status;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  /** 有效期至。 */
  public Instant getExpiresAt() {
    return expiresAt;
  }

  /** 使用人，还没有人用的时候为空。 */
  public Optional<UUID> getUsedBy() {
    return Optional.ofNullable(usedBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** 这条邀请在 now 这一刻还算不算数：状态有效，而且有效期至不早于 now（过期的算没有，不改状态）。 */
  boolean isActiveAt(Instant now) {
    return status == InvitationStatus.ACTIVE && !expiresAt.isBefore(now);
  }

  /** 有人凭它加入：变已使用、记下使用人。只在聚合内调用。 */
  void markUsed(UUID userId, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.status = InvitationStatus.USED;
    this.usedBy = Objects.requireNonNull(userId, "使用人不能为空");
    this.updatedAt = now;
  }

  /** 变为已失效（重新生成、生成它的管理员不再是管理员、移除成员、家庭解散）。只在聚合内调用。 */
  void invalidate(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.status = InvitationStatus.INVALID;
    this.updatedAt = now;
  }
}
