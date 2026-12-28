package io.github.cwowhappy.familyfinance.family.domain;

import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 成员档案（设计 1.3 节的 {@code member_profiles}）：和家庭分开的聚合根，按标识引用归属的家庭和绑定的成员关系 （跨聚合按标识引用，数据模型 3.7
 * 节；成员关系的标识落在 {@code membership_id}，不是 {@code @ManyToOne}）。
 *
 * <p>姓名去掉首尾空白后 1 到 20 个字；出生日期不晚于“今天”——“今天”是账本时区（{@code BusinessDates.ZONE}）的今天，
 * 由应用服务从注入的时钟取了传进来（{@code now} 是时刻，聚合自己推不出“今天”）。 归档和删除是两回事：归档是状态，数据保留；删除是物理删除，条件由应用服务核对（设计 1.3 节）。
 * 标识在构造时由调用方生成（决策 13），主键由应用赋值，所以带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或
 * merge。写方法的时间由调用方传入，聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记。
 */
@Entity
@Table(name = "member_profiles")
public class MemberProfile {

  /** 姓名的上下限：去掉首尾空白后 1 到 20 个字（FS-ACC-06 输入字段）。 */
  private static final int NAME_MIN_CODE_POINTS = 1;

  private static final int NAME_MAX_CODE_POINTS = 20;

  @Id private UUID id;

  /** 归属的家庭（外键 family_id，设计 3.2 节）：跨聚合按标识引用。 */
  @Column(name = "family_id", nullable = false)
  private UUID familyId;

  @Column(name = "name", length = 20, nullable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(name = "relationship", nullable = false)
  private Relationship relationship;

  /** 出生日期，可空。 */
  @Column(name = "birth_date")
  private LocalDate birthDate;

  /** 绑定的成员关系的标识，可空（外键 membership_id；BR-03：一个成员最多绑定一个档案，数据库的带条件的唯一索引兜底）。 */
  @Column(name = "membership_id")
  private UUID membershipId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private ProfileStatus status;

  @Column(name = "created_by", nullable = false)
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected MemberProfile() {}

  /**
   * 新增一个档案（FS-ACC-06 处理逻辑第 2 步）：状态正常、没有绑定。 家庭的档案上限（20 个，ACC-R01）由应用服务先锁住家庭的行再数（设计 1.3、1.7 节）。
   *
   * @param id 档案的标识，由应用生成（决策 13）
   * @param familyId 归属的家庭
   * @param name 姓名，去掉首尾空白后 1 到 20 个字
   * @param relationship 和本人的关系，以家庭的创建人为准
   * @param birthDate 出生日期，可空，不晚于“今天”
   * @param createdBy 创建人（当前的用户）
   * @param today 账本时区的“今天”，判出生日期用；由应用服务从注入的时钟取了传进来
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static MemberProfile create(
      UUID id,
      UUID familyId,
      String name,
      Relationship relationship,
      LocalDate birthDate,
      UUID createdBy,
      LocalDate today,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(familyId, "归属的家庭不能为空");
    Objects.requireNonNull(relationship, "关系不能为空");
    Objects.requireNonNull(createdBy, "创建人不能为空");
    Objects.requireNonNull(today, "今天的日期不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    MemberProfile profile = new MemberProfile();
    profile.id = id;
    profile.familyId = familyId;
    profile.name = checkName(name);
    profile.relationship = relationship;
    profile.birthDate = checkBirthDate(birthDate, today);
    profile.status = ProfileStatus.ACTIVE;
    profile.createdBy = createdBy;
    profile.createdAt = now;
    profile.updatedAt = now;
    return profile;
  }

  /** 改姓名、关系和出生日期（FS-ACC-06 处理逻辑）：规则和创建的相同，出生日期传 {@code null} 是清掉。 要改的值先核对再赋值：核对不过时对象保持原样。 */
  public void change(
      String name, Relationship relationship, LocalDate birthDate, LocalDate today, Instant now) {
    Objects.requireNonNull(relationship, "关系不能为空");
    Objects.requireNonNull(today, "今天的日期不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    String checkedName = checkName(name);
    LocalDate checkedBirthDate = checkBirthDate(birthDate, today);
    this.name = checkedName;
    this.relationship = relationship;
    this.birthDate = checkedBirthDate;
    this.updatedAt = now;
  }

  /**
   * 绑定到一条成员关系（BR-03，FS-ACC-03 处理逻辑第 3 步、FS-ACC-04 处理逻辑第 8 步）： 还没有绑定、状态正常的档案才能绑（{@code
   * ACC_PROFILE_NOT_BINDABLE}）。
   *
   * @param membershipId 要绑定的成员关系的标识
   */
  public void bind(UUID membershipId, Instant now) {
    Objects.requireNonNull(membershipId, "要绑定的成员关系不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (this.membershipId != null) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE, "档案已经绑定了成员，先解绑才能再绑");
    }
    if (status != ProfileStatus.ACTIVE) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE, "已归档的档案不能绑定成员，先取消归档");
    }
    this.membershipId = membershipId;
    this.updatedAt = now;
  }

  /** 解绑（成员离开家庭时由应用服务调，FS-ACC-08）：没有绑定时不做任何事、不抛（FAM-U22）。 */
  public void unbind(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (membershipId == null) {
      return;
    }
    this.membershipId = null;
    this.updatedAt = now;
  }

  /** 归档（FS-ACC-06 处理逻辑第 2 步）：绑定中的档案不能归档（{@code ACC_PROFILE_IN_USE}）；已经归档时不变（FAM-U23）。 */
  public void archive(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == ProfileStatus.ARCHIVED) {
      return;
    }
    if (membershipId != null) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_IN_USE, "档案绑定着成员，先解绑（成员离开时自动解绑）再归档");
    }
    this.status = ProfileStatus.ARCHIVED;
    this.updatedAt = now;
  }

  /** 取消归档：已经是正常状态时不变（FAM-U23）。 */
  public void unarchive(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == ProfileStatus.ACTIVE) {
      return;
    }
    this.status = ProfileStatus.ACTIVE;
    this.updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getFamilyId() {
    return familyId;
  }

  public String getName() {
    return name;
  }

  public Relationship getRelationship() {
    return relationship;
  }

  /** 出生日期，可空。 */
  public Optional<LocalDate> getBirthDate() {
    return Optional.ofNullable(birthDate);
  }

  /** 绑定的成员关系的标识，没有绑定时为空。 */
  public Optional<UUID> getMembershipId() {
    return Optional.ofNullable(membershipId);
  }

  public ProfileStatus getStatus() {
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

  @PrePersist
  void onCreate() {
    persisted = true;
  }

  /** 从数据库读出时不经过构造方法，“已保存”的标记要在这里补回来。 */
  @PostLoad
  void onLoad() {
    persisted = true;
  }

  /** 核对姓名：去掉首尾空白后 1 到 20 个字（FS-ACC-06 输入字段；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
  private static String checkName(String name) {
    Objects.requireNonNull(name, "姓名不能为空");
    String trimmed = name.trim();
    if (trimmed.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "姓名不能为空",
          List.of(new ErrorDetail("name", "NOT_BLANK", "姓名不能为空")));
    }
    int length = trimmed.codePointCount(0, trimmed.length());
    if (length < NAME_MIN_CODE_POINTS || length > NAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "姓名是 1 到 20 个字",
          List.of(new ErrorDetail("name", "SIZE", "姓名是 1 到 20 个字")));
    }
    return trimmed;
  }

  /** 核对出生日期：不晚于“今天”（FS-ACC-06 输入字段；正好是今天通过）。 */
  private static LocalDate checkBirthDate(LocalDate birthDate, LocalDate today) {
    if (birthDate != null && birthDate.isAfter(today)) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "出生日期不能晚于今天",
          List.of(new ErrorDetail("birthDate", "AFTER_TODAY", "出生日期不能晚于今天")));
    }
    return birthDate;
  }
}
