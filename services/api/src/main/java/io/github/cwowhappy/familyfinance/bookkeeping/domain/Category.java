package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.shared.domain.MicrosecondClock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 账本的分类（设计 3.2 节的 {@code categories}）：每个账本一套，创建账本时从预置的种子表复制（BR-09）。
 *
 * <p>归属的账本和父分类只持标识：父分类必须在同一个账本里（BR-08），由数据库的复合外键兜底（设计 3.2 节）， 领域层不需要知道账本和父分类的聚合。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以和账本聚合一样带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。
 */
@Entity
@Table(name = "categories")
public class Category {

  @Id private UUID id;

  /** 归属的账本（外键 ledger_id，设计 3.2 节）。 */
  @Column(name = "ledger_id", nullable = false)
  private UUID ledgerId;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private CategoryType type;

  /** 父分类，一级分类为空（复合外键 (parent_id, ledger_id)，父分类必须在同一个账本里，BR-08）。 */
  @Column(name = "parent_id")
  private UUID parentId;

  @Column(name = "name", length = 10, nullable = false)
  private String name;

  /** 图标：预置图标集里的键，复制预置分类时为空，用户自己建分类时可选（设计 3.2 节）。 */
  @Column(name = "icon", length = 64)
  private String icon;

  @Column(name = "is_passive_income", nullable = false)
  private boolean passiveIncome;

  @Column(name = "is_principal_flow", nullable = false)
  private boolean principalFlow;

  /** 是否预置的：从种子表复制出来的分类为真，用户自己建的为假（设计 3.2 节）。 */
  @Column(name = "is_preset", nullable = false)
  private boolean preset;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private CategoryStatus status;

  /** 在同一个账本、同一类型、同一父分类里的排序，从 1 起（设计 3.2 节）。 */
  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  /** 创建人，复制预置分类时为空（发生在创建账本的事务里，操作人不是任何用户，设计 3.2 节）。 */
  @Column(name = "created_by")
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 取当前时间用的时钟。不保存。 */
  @Transient private transient Clock clock;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Category() {}

  /**
   * 从预置分类复制（BR-09；设计 3.3 节）：一级分类，图标为空，预置标记为真，状态正常，创建人为空， 排序和两个标记照种子行。
   *
   * @param id 分类的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param template 预置分类的种子行
   */
  public static Category copyOfTemplate(UUID id, UUID ledgerId, CategoryTemplateView template) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(template, "预置分类的种子行不能为空");
    Category category = new Category();
    category.id = id;
    category.ledgerId = ledgerId;
    category.type = template.type();
    category.parentId = null;
    category.name = template.name();
    category.icon = null;
    category.passiveIncome = template.passiveIncome();
    category.principalFlow = template.principalFlow();
    category.preset = true;
    category.status = CategoryStatus.ACTIVE;
    category.sortOrder = template.sortOrder();
    category.createdBy = null;
    // 复制发生在创建账本的同一个事务里（BR-09），创建时刻就是保存那一刻：时钟不固定，@PrePersist 取当前时刻
    category.clock = new MicrosecondClock(Clock.systemUTC());
    return category;
  }

  public UUID getId() {
    return id;
  }

  public UUID getLedgerId() {
    return ledgerId;
  }

  public CategoryType getType() {
    return type;
  }

  /** 父分类，一级分类为空。 */
  public Optional<UUID> getParentId() {
    return Optional.ofNullable(parentId);
  }

  public String getName() {
    return name;
  }

  /** 图标，复制预置分类时为空。 */
  public Optional<String> getIcon() {
    return Optional.ofNullable(icon);
  }

  /** 是否标记为被动收入。 */
  public boolean isPassiveIncome() {
    return passiveIncome;
  }

  /** 是否标记为本金往来。 */
  public boolean isPrincipalFlow() {
    return principalFlow;
  }

  /** 是否预置的。 */
  public boolean isPreset() {
    return preset;
  }

  public CategoryStatus getStatus() {
    return status;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  /** 创建人，复制预置分类时为空。 */
  public Optional<UUID> getCreatedBy() {
    return Optional.ofNullable(createdBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  @PrePersist
  void onCreate() {
    createdAt = Instant.now(clock);
    updatedAt = createdAt;
    persisted = true;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now(clock);
  }

  /** 从数据库读出时不经过构造方法，时钟要在这里补回来，否则修改之后保存会出错。 */
  @PostLoad
  void onLoad() {
    clock = new MicrosecondClock(Clock.systemUTC());
    persisted = true;
  }
}
