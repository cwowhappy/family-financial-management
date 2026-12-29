package io.github.cwowhappy.familyfinance.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 微信授权状态：绑定微信的一次性 {@code state}（决策 07，设计 1.2.4 节）。
 *
 * <p>{@code state} 是“数据库里只存散列值”的凭据类（照 {@code SessionToken} 的先例）：聚合里只有 SHA-256 的散列 {@link
 * #hashOf}，原值不落任何字段、不进库；值本身是 32 字节的安全随机数经 base64url 编码（照 {@code SessionToken.generate} 的写法，
 * 由编排层生成后传入）。有效期 {@link #VALIDITY} 10 分钟（和微信 {@code code} 的有效期同窗），一次一用——消费由仓储的一条更新语句完成， 重复回调拿 0
 * 行按“没有完成绑定”重定向。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以和 {@code Session} 一样带一个瞬态的
 * “是否已保存”标记，仓储的实现据此选 persist 或 merge。
 */
@Entity
@Table(name = "wechat_auth_states")
public class WechatAuthState {

  /** 有效期：10 分钟（决策 07，和微信 code 的有效期同窗）。 */
  public static final Duration VALIDITY = Duration.ofMinutes(10);

  @Id private UUID id;

  /** 发起授权的用户：回调按这一行把 openid 绑回发起绑定的人（回调不靠会话）。 */
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  /** state 的 SHA-256 散列：发起落库和回调查行用同一个函数算，原值不进来。 */
  @Column(name = "state_hash", nullable = false)
  private byte[] stateHash;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  /** 用掉的时间，一次一用的标记。 */
  @Column(name = "consumed_at")
  private Instant consumedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected WechatAuthState() {}

  /**
   * 签发：记下发起的用户和 state 的散列，过期时间是 10 分钟后（决策 07），发出时间就是 {@code created_at}。
   *
   * @param state 32 字节安全随机数的 base64url 编码（由编排层生成）；聚合只存 {@link #hashOf(String)} 的结果
   */
  public static WechatAuthState issue(UUID id, UUID userId, String state, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(userId, "用户标识不能为空");
    Objects.requireNonNull(state, "state 不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    WechatAuthState row = new WechatAuthState();
    row.id = id;
    row.userId = userId;
    row.stateHash = hashOf(state);
    row.expiresAt = now.plus(VALIDITY);
    row.consumedAt = null;
    row.createdAt = now;
    row.updatedAt = now;
    return row;
  }

  /** state 的散列：值的 UTF-8 字节的 SHA-256（发起落库和回调查行用同一个函数）。 */
  public static byte[] hashOf(String state) {
    Objects.requireNonNull(state, "state 不能为空");
    try {
      return MessageDigest.getInstance("SHA-256").digest(state.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 在每个 Java 平台上都存在", e);
    }
  }

  /** 是否可用：没用掉且没过期。恰好到过期时刻已不可用（照 {@code VerificationCode.isUsableAt} 的口径）。 */
  public boolean isUsableAt(Instant now) {
    return consumedAt == null && now.isBefore(expiresAt);
  }

  /**
   * 消费：置用掉的时间，修改时间跟着刷新。生产路径的消费由仓储的单语句更新完成（设计 1.6 节，并发下不靠“读出来改回去”）；
   * 聚合上的这一个方法给替身和测试用，规则的表达和仓储的语句保持一致。
   */
  public void consume(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.consumedAt = now;
    this.updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public byte[] getStateHash() {
    return stateHash;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getConsumedAt() {
    return consumedAt;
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
