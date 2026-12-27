package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * 账本的标签（设计 3.2 节的 {@code tags}）：归属的账本、名称、创建人、创建时间和修改时间。标签没有状态， 删除是物理删除（决策 10）。
 *
 * <p>归属的账本只持标识：领域层不需要知道账本的聚合。M1 里没有交易引用标签（设计 1.3 节）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以和分类聚合一样带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。 写方法（{@link
 * #create}、{@link #rename}）的时间由调用方传入， 聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记。
 */
@Entity
@Table(name = "tags")
public class Tag {

  /** 名称的上限：20 个字，和迁移的列宽一致（FS-SET-02 输入字段）。 */
  private static final int NAME_MAX_CODE_POINTS = 20;

  @Id private UUID id;

  /** 归属的账本（外键 ledger_id，设计 3.2 节）。 */
  @Column(name = "ledger_id", nullable = false)
  private UUID ledgerId;

  @Column(name = "name", length = 20, nullable = false)
  private String name;

  /** 创建人。列可空（设计 3.2 节），不过当前只有用户建标签这一条入口，工厂要求必须有创建人。 */
  @Column(name = "created_by")
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Tag() {}

  /**
   * 新增一个标签（FS-SET-02 处理逻辑第 8 步；验收 27）。名称去掉首尾空白后 1 到 20 个字。 有没有重名、有没有到上限（50 个）由应用服务先核对（设计 1.3 节）。
   *
   * @param id 标签的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param name 名称，去掉首尾空白后 1 到 20 个字
   * @param createdBy 创建人（当前的用户）
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Tag create(UUID id, UUID ledgerId, String name, UUID createdBy, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(createdBy, "创建人不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    Tag tag = new Tag();
    tag.id = id;
    tag.ledgerId = ledgerId;
    tag.name = checkName(name);
    tag.createdBy = createdBy;
    tag.createdAt = now;
    tag.updatedAt = now;
    return tag;
  }

  /**
   * 改名（FS-SET-02 处理逻辑第 8 步；验收 28）：名称去掉首尾空白后 1 到 20 个字。 有没有重名由应用服务先核对（排除自己，设计 1.3
   * 节）。要改的值先核对再赋值：核对不过时对象保持原样。
   */
  public void rename(String name, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    String checkedName = checkName(name);
    this.name = checkedName;
    this.updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getLedgerId() {
    return ledgerId;
  }

  public String getName() {
    return name;
  }

  /** 创建人，列为可空（设计 3.2 节）。 */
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

  /** 核对名称：去掉首尾空白后 1 到 20 个字（FS-SET-02 输入字段；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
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
          "名称最多 20 个字",
          List.of(new ErrorDetail("name", "SIZE", "名称最多 20 个字")));
    }
    return trimmed;
  }
}
