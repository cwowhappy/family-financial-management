package io.github.cwowhappy.familyfinance.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 审计日志：安全相关动作的只追加记录（安全设计第 10 章、安全与隐私规范第 7 章）。
 *
 * <p>只有插入和按时间的清理（设计 1.2 节），没有修改它的接口；发生的时间就是 {@code created_at}。用户可以为空：登录失败时输入的
 * 用户名不存在；地址也可以为空：运维命令写的那些。
 */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

  /** 动作的对象的上限，和迁移的列宽一致（设计 3.2 节）。 */
  private static final int TARGET_MAX_LENGTH = 64;

  @Id private UUID id;

  /** 动作者的用户标识。登录失败时输入的用户名不存在就为空。 */
  @Column(name = "user_id")
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "action", nullable = false)
  private AuditAction action;

  /** 动作的对象：登录相关的是输入的用户名（设计 3.2 节）。 */
  @Column(name = "target", length = 64, nullable = false)
  private String target;

  @Enumerated(EnumType.STRING)
  @Column(name = "result", nullable = false)
  private AuditResult result;

  /** 发起动作的地址。取不到时为空（设计 3.2 节）。 */
  @Column(name = "ip_address", length = 45)
  private String ipAddress;

  /**
   * 动作的正文（F-005 决策 14；设计 5.6 节）：JSON 文本，由 {@code AuditLogService} 序列化好传入—— 账本设置改动的正文只带改前改后启用的币种 （列由
   * V0020 加的 {@code detail text}）。其余动作没有正文，为空。
   */
  @Column(name = "detail", columnDefinition = "text")
  private String detail;

  /** 动作发生的时间，清理按它删（设计 3.2 节）。 */
  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  /** 和 {@code created_at} 相同：这张表没有修改它的接口，每张表都有这一列（设计 3.2 节）。 */
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected AuditLog() {}

  /**
   * 记一条审计日志：发生的时间就是 {@code created_at}（设计 3.2 节）。
   *
   * <p>对象超过 64 个码点截断到 64 个（按码点数算，不把表情截成两半）：登录失败时存的是未校验的外部输入，垃圾用户名也要能记进去。
   *
   * @param userId 动作者的用户标识，可空
   * @param ipAddress 发起动作的地址，可空
   */
  public static AuditLog record(
      UUID id,
      UUID userId,
      AuditAction action,
      String target,
      AuditResult result,
      String ipAddress,
      Instant at) {
    // 没有正文的动作走这里，正文为空；带正文的（LEDGER_SETTINGS_CHANGED）用下面的重载
    return record(id, userId, action, target, result, ipAddress, null, at);
  }

  /**
   * 记一条带正文的审计日志（F-005 决策 14；设计 5.6 节）：其余同上面的工厂， {@code detail} 是序列化好的 JSON 文本（账本设置改动的改前改后）。
   *
   * @param detail 动作的正文，JSON 文本；没有正文传 null
   */
  public static AuditLog record(
      UUID id,
      UUID userId,
      AuditAction action,
      String target,
      AuditResult result,
      String ipAddress,
      String detail,
      Instant at) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(action, "动作不能为空");
    Objects.requireNonNull(target, "对象不能为空");
    Objects.requireNonNull(result, "结果不能为空");
    Objects.requireNonNull(at, "发生时间不能为空");
    AuditLog log = new AuditLog();
    log.id = id;
    log.userId = userId;
    log.action = action;
    log.target = truncate(target);
    log.result = result;
    log.ipAddress = ipAddress;
    log.detail = detail;
    log.createdAt = at;
    log.updatedAt = at;
    return log;
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public AuditAction getAction() {
    return action;
  }

  public String getTarget() {
    return target;
  }

  public AuditResult getResult() {
    return result;
  }

  public String getIpAddress() {
    return ipAddress;
  }

  /** 动作的正文（JSON 文本），没有正文的动作为空。 */
  public Optional<String> getDetail() {
    return Optional.ofNullable(detail);
  }

  /** 动作发生的时间。 */
  public Instant getCreatedAt() {
    return createdAt;
  }

  /** 超过上限的对象截断到上限，按码点数算，和 PostgreSQL 的 varchar(n) 一致。 */
  private static String truncate(String target) {
    return target.codePointCount(0, target.length()) <= TARGET_MAX_LENGTH
        ? target
        : target.substring(0, target.offsetByCodePoints(0, TARGET_MAX_LENGTH));
  }
}
