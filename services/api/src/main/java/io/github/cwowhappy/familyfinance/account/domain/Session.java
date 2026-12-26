package io.github.cwowhappy.familyfinance.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 会话：登录成功后发给用户的令牌的服务端记录（安全设计 3.1）。
 *
 * <p>聚合里只有令牌的散列值（32 字节），令牌本身不进来（ACC-U14）。有效期 {@link #LIFETIME} 30 天；被使用时由仓储的一条更新语句顺延 （{@link
 * #EXTEND_INTERVAL} 满 1 分钟才写库，设计 1.2 节）；退出登录、被结束、改密码或重置密码之后撤销。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以和 {@code User} 一样带一个瞬态的
 * “是否已保存”标记，仓储的实现据此选 persist 或 merge。
 */
@Entity
@Table(name = "sessions")
public class Session {

  /** 有效期：30 天（安全设计 3.1 第 4 条）。 */
  public static final Duration LIFETIME = Duration.ofDays(30);

  /** 顺延的最小间隔：距最近使用满 1 分钟才写库（设计 1.2 节）。 */
  public static final Duration EXTEND_INTERVAL = Duration.ofMinutes(1);

  /** 登录的客户端的上限，和迁移的列宽一致（设计 3.2 节）。 */
  private static final int USER_AGENT_MAX_LENGTH = 255;

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  /** 令牌的散列值。令牌本身不进来（安全设计 3.1 第 2 条）。 */
  @Column(name = "token_hash", nullable = false)
  private byte[] tokenHash;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  /** 最近使用时间。它就是这张表的 updated_at（设计 3.2 节），接口里叫 lastUsedAt。 */
  @Column(name = "last_used_at", nullable = false)
  private Instant lastUsedAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  /** 撤销的时间，没撤销时为空。 */
  @Column(name = "revoked_at")
  private Instant revokedAt;

  /** 登录的地址，取不到时为空（设计 3.2 节）。 */
  @Column(name = "ip_address", length = 45)
  private String ipAddress;

  /** 登录的客户端，请求没带时为空，超过上限截断。 */
  @Column(name = "user_agent", length = 255)
  private String userAgent;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Session() {}

  /**
   * 签发：记下令牌的散列值、登录的地址和客户端，最近使用时间是签发的时刻，过期时间是 30 天后（安全设计 3.1）。
   *
   * @param ipAddress 登录的地址，可空
   * @param userAgent 登录的客户端，可空，超过 255 个字符截断
   */
  public static Session issue(
      UUID id, UUID userId, byte[] tokenHash, String ipAddress, String userAgent, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(userId, "用户标识不能为空");
    Objects.requireNonNull(tokenHash, "令牌的散列值不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    Session session = new Session();
    session.id = id;
    session.userId = userId;
    session.tokenHash = tokenHash;
    session.createdAt = now;
    session.lastUsedAt = now;
    session.expiresAt = now.plus(LIFETIME);
    session.revokedAt = null;
    session.ipAddress = ipAddress;
    session.userAgent = userAgent != null ? truncate(userAgent) : null;
    return session;
  }

  /** 是否可用：没撤销且没过期（安全设计 3.1 第 4 条）。恰好到过期时刻已不可用。 */
  public boolean isUsableAt(Instant now) {
    return revokedAt == null && now.isBefore(expiresAt);
  }

  /** 是否该顺延：距最近使用满 1 分钟（设计 1.2 节）。写库由仓储的一条更新语句完成，不写聚合。 */
  public boolean shouldExtend(Instant now) {
    return !now.isBefore(lastUsedAt.plus(EXTEND_INTERVAL));
  }

  /** 撤销：退出登录、被结束、改密码或重置密码之后失效（安全设计 3.1 第 4 条）。已经撤销的保持原来的撤销时间。 */
  public void revoke(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (revokedAt == null) {
      revokedAt = now;
    }
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public byte[] getTokenHash() {
    return tokenHash;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getLastUsedAt() {
    return lastUsedAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getRevokedAt() {
    return revokedAt;
  }

  public String getIpAddress() {
    return ipAddress;
  }

  public String getUserAgent() {
    return userAgent;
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

  /** 超过上限的客户端截断到上限（设计 3.2 节）。 */
  private static String truncate(String userAgent) {
    return userAgent.length() <= USER_AGENT_MAX_LENGTH
        ? userAgent
        : userAgent.substring(0, USER_AGENT_MAX_LENGTH);
  }
}
