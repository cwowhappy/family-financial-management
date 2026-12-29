package io.github.cwowhappy.familyfinance.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 验证码：绑定手机号和找回密码的一次性短信验证码（决策 01，设计 1.2.3 节）。
 *
 * <p>聚合里只有验证码的散列值（每行随机盐的 HMAC-SHA256），6 位的验证码本身不进来（安全与隐私规范第 2 章第 5 条）；散列在事务外算好传给聚合
 * （照口令散列的先例，聚合只接收结果）。有效期 {@link #VALIDITY} 5 分钟，一次一用（消费由仓储的一条更新语句完成），输错 {@link #MAX_ATTEMPTS}
 * 次作废。“60 秒内只能发一次”和两个每天 10 条的配额不在聚合里：靠数这张表的行（决策 01），常量放在这里、由应用服务经仓储的计数查询核对。
 *
 * <p>主键由应用赋值（决策 13）：Spring Data 会把没保存过的聚合当成已存在的实体去 merge，所以和 {@code Session} 一样带一个瞬态的
 * “是否已保存”标记，仓储的实现据此选 persist 或 merge。
 */
@Entity
@Table(name = "verification_codes")
public class VerificationCode {

  /** 有效期：5 分钟（需求第 6 条）。 */
  public static final Duration VALIDITY = Duration.ofMinutes(5);

  /** 发送的间隔：同一个手机号 60 秒内只能发一次（需求第 7 条）。 */
  public static final Duration SEND_INTERVAL = Duration.ofSeconds(60);

  /** 同一个手机号每天最多发的条数（需求第 7 条）。 */
  public static final int MAX_PER_PHONE_PER_DAY = 10;

  /** 每个用户每天最多发的条数，换号码也算在内（需求第 7 条）。 */
  public static final int MAX_PER_USER_PER_DAY = 10;

  /** 验证码输错的次数上限：到 5 次作废，要重新获取（需求第 6 条）。 */
  public static final int MAX_ATTEMPTS = 5;

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "purpose", nullable = false)
  private VerificationCodePurpose purpose;

  /** 手机号的盲索引：校验时按“这个号码、这个用途”取最近的可用行（查找键，不是密文）。 */
  @Column(name = "phone_blind_index", nullable = false)
  private String phoneBlindIndex;

  /** 散列的每行随机盐（16 字节，由应用服务生成后传入）。 */
  @Column(name = "code_salt", nullable = false)
  private byte[] codeSalt;

  /** 验证码的散列值：HMAC-SHA256(盐, 验证码字符串)。验证码本身不进来。 */
  @Column(name = "code_hash", nullable = false)
  private byte[] codeHash;

  /** 已校验的失败次数，到 {@link #MAX_ATTEMPTS} 行作废。 */
  @Column(name = "attempt_count", nullable = false)
  private int attemptCount;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  /** 用掉（或作废）的时间，一次一用的标记。 */
  @Column(name = "consumed_at")
  private Instant consumedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected VerificationCode() {}

  /**
   * 签发：记下用途、盲索引和散列，过期时间是 5 分钟后（需求第 6 条），发出时间就是 {@code created_at}。
   *
   * @param salt 散列的每行随机盐
   * @param codeHash HMAC-SHA256(盐, 验证码字符串)，散列在事务外算好传入
   */
  public static VerificationCode issue(
      UUID id,
      UUID userId,
      VerificationCodePurpose purpose,
      String phoneBlindIndex,
      byte[] salt,
      byte[] codeHash,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(userId, "用户标识不能为空");
    Objects.requireNonNull(purpose, "用途不能为空");
    Objects.requireNonNull(phoneBlindIndex, "手机号的盲索引不能为空");
    Objects.requireNonNull(salt, "散列的盐不能为空");
    Objects.requireNonNull(codeHash, "验证码的散列不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    VerificationCode code = new VerificationCode();
    code.id = id;
    code.userId = userId;
    code.purpose = purpose;
    code.phoneBlindIndex = phoneBlindIndex;
    code.codeSalt = salt;
    code.codeHash = codeHash;
    code.attemptCount = 0;
    code.expiresAt = now.plus(VALIDITY);
    code.consumedAt = null;
    code.createdAt = now;
    code.updatedAt = now;
    return code;
  }

  /** 验证码对不对：散列用恒定时间的比较（照注册邀请码的比较，不因比较耗时泄露前缀）。 */
  public boolean matches(byte[] hash) {
    return MessageDigest.isEqual(this.codeHash, Objects.requireNonNull(hash, "散列不能为空"));
  }

  /**
   * 记一次校验失败：次数加一，到 {@link #MAX_ATTEMPTS} 次把 {@code consumedAt} 置为当次的时刻——作废，要重新获取（需求第 6 条）。
   * 已作废（或已用掉）的再调不再变。
   *
   * <p>校验和计数在落库事务边界之外独立提交（设计 1.6 节）；并发落库时仓储的语句是同一条规则的表达，阈值从这里的常量取。
   */
  public void recordFailedAttempt(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (consumedAt != null) {
      return;
    }
    attemptCount++;
    if (attemptCount >= MAX_ATTEMPTS) {
      consumedAt = now;
    }
  }

  /** 是否可用：没用掉（也没作废）且没过期。恰好到过期时刻已不可用（照 {@code Session.isUsableAt} 的口径）。 */
  public boolean isUsableAt(Instant now) {
    return consumedAt == null && now.isBefore(expiresAt);
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public VerificationCodePurpose getPurpose() {
    return purpose;
  }

  /** 散列的每行随机盐：校验时应用服务用它重算提交的验证码的散列，再交给 {@link #matches} 恒定时间比较。 */
  public byte[] getCodeSalt() {
    return codeSalt;
  }

  public String getPhoneBlindIndex() {
    return phoneBlindIndex;
  }

  public int getAttemptCount() {
    return attemptCount;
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
