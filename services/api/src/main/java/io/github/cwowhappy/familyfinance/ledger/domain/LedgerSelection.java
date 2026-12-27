package io.github.cwowhappy.familyfinance.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 用户当前选中的账本（设计 3.2 节的 {@code ledger_selections}）：每个用户只有一行（决策 05）， 记上次选中的账本，跨会话都记得（FS-ACC-07 第 2 步）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以和账本聚合一样带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。时间由调用方传入：
 * 工厂方法和修改方法都带 {@code now}， 聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记（照
 * account/domain/Session.java 的写法，设计 1.2 节）。
 */
@Entity
@Table(name = "ledger_selections")
public class LedgerSelection {

  @Id private UUID id;

  /** 选的用户的标识，唯一（设计 3.2 节的 ux_ledger_selections_user_id，每个用户一行）。 */
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  /** 选中的账本的标识（外键 ledger_id，设计 3.2 节）。 */
  @Column(name = "ledger_id", nullable = false)
  private UUID ledgerId;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected LedgerSelection() {}

  /**
   * 记下选中的账本：第一次选择时插入一行（决策 05）。
   *
   * @param id 这一行的标识，由应用生成（决策 13）
   * @param userId 选的用户的标识
   * @param ledgerId 选中的账本的标识
   * @param now 选择的时刻，创建时间和修改时间都取它
   */
  public static LedgerSelection of(UUID id, UUID userId, UUID ledgerId, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(userId, "用户的标识不能为空");
    Objects.requireNonNull(ledgerId, "账本的标识不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    LedgerSelection selection = new LedgerSelection();
    selection.id = id;
    selection.userId = userId;
    selection.ledgerId = ledgerId;
    selection.createdAt = now;
    selection.updatedAt = now;
    return selection;
  }

  /**
   * 改选另一个账本：第二次选择更新已有那一行，不另插一行（决策 05）。
   *
   * @param ledgerId 改选的账本的标识
   * @param now 改选的时刻，修改时间取它
   */
  public void pointTo(UUID ledgerId, Instant now) {
    this.ledgerId = Objects.requireNonNull(ledgerId, "改选的账本的标识不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    this.updatedAt = now;
  }

  /** 选的用户的标识。 */
  public UUID getUserId() {
    return userId;
  }

  /** 选中的账本的标识。 */
  public UUID getLedgerId() {
    return ledgerId;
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
}
