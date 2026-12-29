package io.github.cwowhappy.familyfinance.bookkeeping.domain;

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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 账本的分类（设计 3.2 节的 {@code categories}）：每个账本一套，创建账本时从预置的种子表复制（BR-09）。
 *
 * <p>归属的账本和父分类只持标识：父分类必须在同一个账本里（BR-08），由数据库的复合外键兜底（设计 3.2 节）， 领域层不需要知道账本和父分类的聚合。
 *
 * <p>从预置行复制出的分类带着预置行的标识（{@code templateId}，V0019；F-005 决策 18）：系统代建的行（手续费、汇兑损益， 设计 1.4.2
 * 节“系统代建的行怎么找分类”）按这个链接找回分类——分类可以改名、隐藏、合并、删除， 按名字找会落空；用户自己建的分类这一列是空。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以和账本聚合一样带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。 写方法（{@link
 * #create}、{@link #change}、{@link #hide}、{@link #unhide}）的时间由调用方传入，
 * 聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记。
 */
@Entity
@Table(name = "categories")
public class Category {

  /** 名称的上限：10 个字，和迁移的列宽一致（FS-TXN-02 输入字段）。 */
  private static final int NAME_MAX_CODE_POINTS = 10;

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

  /**
   * 预置行的标识（外键 template_id，V0019；F-005 决策 18）：复制预置分类时写入（{@link #copyOfTemplate}）， 用户自己建的是空（{@link
   * #create} 不写）；改名、隐藏、取消隐藏都不碰它（系统代建的行按这个链接找回分类，设计 1.4.2 节）。 只持标识、不建关联，照 {@code ledgerId}、{@code
   * parentId} 的写法。
   */
  @Column(name = "template_id")
  private UUID templateId;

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

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Category() {}

  /**
   * 从预置分类复制（BR-09；设计 3.3 节）：一级分类，图标为空，预置标记为真，状态正常，创建人为空， 排序和两个标记照种子行；预置行的标识写进 {@code
   * templateId}（F-005 决策 18，系统代建的行按它找回分类）。
   *
   * @param id 分类的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param template 预置分类的种子行
   * @param now 复制的时刻（创建账本的事务里的那个时刻），创建时间和修改时间都取它
   */
  public static Category copyOfTemplate(
      UUID id, UUID ledgerId, CategoryTemplateView template, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(template, "预置分类的种子行不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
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
    category.templateId = template.id();
    category.status = CategoryStatus.ACTIVE;
    category.sortOrder = template.sortOrder();
    category.createdBy = null;
    category.createdAt = now;
    category.updatedAt = now;
    return category;
  }

  /**
   * 新增一个自定义分类（FS-TXN-02 处理逻辑第 2 步；验收 2）：预置标记为假，状态正常，创建人是当前的用户。 名称去掉首尾空白后 1 到 10 个字；支出分类不能带被动收入标记（验收
   * 4）。 有没有重名（{@code CategoryPolicyDomainService.checkName}）、父分类能不能挂、排序取多少由应用服务先核对（设计 1.2 节）。
   *
   * @param id 分类的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param type 分类的类型，决定记账时能不能引用
   * @param name 名称，去掉首尾空白后 1 到 10 个字
   * @param parentId 父分类，一级分类传 {@code Optional.empty()}
   * @param icon 图标，预置图标集里的键，不选传 {@code Optional.empty()}
   * @param passiveIncome 是否标记为被动收入（只有收入分类能带）
   * @param principalFlow 是否标记为本金往来
   * @param createdBy 创建人（当前的用户）
   * @param sortOrder 排序，新建的排在同类型、同父分类的最后（应用服务用 {@code nextSortOrder} 算好传入）
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Category create(
      UUID id,
      UUID ledgerId,
      CategoryType type,
      String name,
      Optional<UUID> parentId,
      Optional<String> icon,
      boolean passiveIncome,
      boolean principalFlow,
      UUID createdBy,
      int sortOrder,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(type, "分类类型不能为空");
    Objects.requireNonNull(parentId, "父分类不能为空");
    Objects.requireNonNull(icon, "图标不能为空");
    Objects.requireNonNull(createdBy, "创建人不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    Category category = new Category();
    category.id = id;
    category.ledgerId = ledgerId;
    category.type = type;
    category.name = checkName(name);
    checkPassiveIncome(type, passiveIncome);
    category.parentId = parentId.orElse(null);
    category.icon = icon.orElse(null);
    category.passiveIncome = passiveIncome;
    category.principalFlow = principalFlow;
    category.preset = false;
    category.status = CategoryStatus.ACTIVE;
    category.sortOrder = sortOrder;
    category.createdBy = createdBy;
    category.createdAt = now;
    category.updatedAt = now;
    return category;
  }

  /**
   * 改名称、图标、父分类、排序和两个标记（FS-TXN-02 处理逻辑第 3 步；SET-R01；验收 7）：类型和状态不改， 预置标记、创建人也不改。已隐藏的也可以改（验收
   * 10）。排序值由应用服务算好传入（换了父分类就排新父分类的最后， 设计 1.2 节）。要改的值先全部核对再赋值：核对不过时对象保持原样。
   */
  public void change(
      Optional<UUID> parentId,
      int sortOrder,
      String name,
      Optional<String> icon,
      boolean passiveIncome,
      boolean principalFlow,
      Instant now) {
    Objects.requireNonNull(parentId, "父分类不能为空");
    Objects.requireNonNull(icon, "图标不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    String checkedName = checkName(name);
    checkPassiveIncome(type, passiveIncome);
    this.parentId = parentId.orElse(null);
    this.sortOrder = sortOrder;
    this.name = checkedName;
    this.icon = icon.orElse(null);
    this.passiveIncome = passiveIncome;
    this.principalFlow = principalFlow;
    this.updatedAt = now;
  }

  /**
   * 隐藏（FS-TXN-02 处理逻辑第 4 步；验收 11）：状态改为已隐藏。已隐藏的保持不变（幂等）。 有没有状态正常的下级由应用服务先核对（设计 1.2
   * 节）。隐藏后引用它的历史交易不受影响。
   */
  public void hide(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == CategoryStatus.HIDDEN) {
      return;
    }
    status = CategoryStatus.HIDDEN;
    updatedAt = now;
  }

  /** 取消隐藏（FS-SET-02 处理逻辑第 5 步；验收 13）：状态改回正常。已正常的保持不变（幂等）。 父分类是否状态正常由应用服务先核对（设计 1.2 节）。 */
  public void unhide(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == CategoryStatus.ACTIVE) {
      return;
    }
    status = CategoryStatus.ACTIVE;
    updatedAt = now;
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

  /** 预置行的标识，用户自己建的分类为空（F-005 决策 18：系统代建的行按它找回分类）。 */
  public Optional<UUID> getTemplateId() {
    return Optional.ofNullable(templateId);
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

  /** 核对名称：去掉首尾空白后 1 到 10 个字（FS-TXN-02 输入字段；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
  private static String checkName(String name) {
    Objects.requireNonNull(name, "名称不能为空");
    String trimmed = name.trim();
    if (trimmed.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称不能为空",
          List.of(new ErrorDetail("name", "NOT_BLANK", "名称不能为空")));
    }
    if (trimmed.codePointCount(0, trimmed.length()) > NAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称最多 10 个字",
          List.of(new ErrorDetail("name", "SIZE", "名称最多 10 个字")));
    }
    return trimmed;
  }

  /** 支出分类不能带被动收入标记（FS-TXN-02 输入字段；验收 4），数据库的 CHECK 兜底（设计 3.2 节）。 */
  private static void checkPassiveIncome(CategoryType type, boolean passiveIncome) {
    if (type == CategoryType.EXPENSE && passiveIncome) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "支出分类不能标记为被动收入",
          List.of(new ErrorDetail("passiveIncome", "UNEXPECTED", "只有收入分类能标记为被动收入")));
    }
  }
}
