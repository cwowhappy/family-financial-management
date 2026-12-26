package io.github.cwowhappy.familyfinance.account.domain;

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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/**
 * 用户：登录的账号（{@code Account} 专指资金账户，代码规范 3.12）。
 *
 * <p>注册、登录失败的锁定、改密码的规则都在聚合里（FS-ACC-01；业务规则的落点见设计 1.6 节）。标识在构造时由应用生成（决策 13），
 * 主键由应用赋值。聚合里只有口令的散列值，明文口令不进来；校验口令走端口 {@link PasswordHashGateway}（安全设计 3.3）。
 */
@Entity
@Table(name = "users")
public class User {

  /** 连续登录失败达到这个次数就锁定（FS-ACC-01 异常第 5 条）。 */
  public static final int MAX_FAILED_ATTEMPTS = 5;

  /** 锁定的时长。 */
  public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

  /** 时间戳的精度：微秒，和 PostgreSQL 的 timestamptz 一致。 */
  private static final Duration TIMESTAMP_PRECISION = Duration.ofNanos(1_000);

  /** 默认昵称的前缀，后面接标识字符串的后四位（Q-36 默认处理第 5 条）。 */
  private static final String DEFAULT_NICKNAME_PREFIX = "用户";

  @Id private UUID id;

  @Column(name = "username", length = 32, nullable = false)
  private String username;

  @Column(name = "password_hash", length = 255, nullable = false)
  private String passwordHash;

  @Column(name = "nickname", length = 20, nullable = false)
  private String nickname;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private UserStatus status;

  @Column(name = "is_password_change_required", nullable = false)
  private boolean passwordChangeRequired;

  @Column(name = "failed_login_count", nullable = false)
  private int failedLoginCount;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  private Instant createdAt;

  private Instant updatedAt;

  /** 取当前时间用的时钟。不保存。 */
  @Transient private transient Clock clock;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected User() {}

  /**
   * 注册：保存已经校验过的用户名、口令的散列值和昵称，状态正常（FS-ACC-01 注册第 3 步）。
   *
   * <p>昵称传 {@code null} 时取“用户”加标识字符串的后四位（Q-36 默认处理第 5 条）。标识和创建时间在构造时就定下来（决策 13）。
   */
  public static User register(
      UUID id, Username username, String passwordHash, String nickname, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(username, "用户名不能为空");
    Objects.requireNonNull(passwordHash, "口令的散列值不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    User user = new User();
    user.id = id;
    user.username = username.value();
    user.passwordHash = passwordHash;
    user.nickname = nickname != null ? nickname : defaultNickname(id);
    user.status = UserStatus.ACTIVE;
    user.passwordChangeRequired = false;
    user.failedLoginCount = 0;
    user.lockedUntil = null;
    user.createdAt = now;
    user.updatedAt = now;
    // 注册时的时钟固定在 now 上：首次保存时 @PrePersist 重算出的时间就是注册那一刻；更新用的时钟由 @PostLoad 补回
    user.clock = Clock.fixed(now, ZoneOffset.UTC);
    return user;
  }

  /** 校验口令是否正确，由端口 {@link PasswordHashGateway} 完成（FS-ACC-01 登录第 5 步）。 */
  public boolean matches(String rawPassword, PasswordHashGateway gateway) {
    return gateway.matches(rawPassword, passwordHash);
  }

  /**
   * 记一次登录失败：连续失败的次数加 1，到第 5 次时锁定 15 分钟（FS-ACC-01 异常第 5 条）。
   *
   * <p>锁定期里再失败不延长锁定。
   */
  public void recordLoginFailure(Instant now) {
    failedLoginCount++;
    if (failedLoginCount == MAX_FAILED_ATTEMPTS) {
      lockedUntil = now.plus(LOCK_DURATION);
    }
  }

  /** 是否在锁定期内（FS-ACC-01 异常第 5 条）。没锁定过，或者已经解锁，都是 {@code false}。 */
  public boolean isLockedAt(Instant now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  /** 登录成功：清零失败的计数，解除锁定（FS-ACC-01 异常第 5 条）。 */
  public void recordLoginSuccess() {
    failedLoginCount = 0;
    lockedUntil = null;
  }

  /** 改成新的散列值，并取消“必须先改密码”（FS-ACC-01 账号安全第 6 步）。 */
  public void changePassword(String newPasswordHash) {
    this.passwordHash = newPasswordHash;
    this.passwordChangeRequired = false;
  }

  /**
   * 运维命令重置密码：换成临时密码的散列值，标记必须先改密码（FS-ACC-01 找回密码第 11 步）。
   *
   * <p>顺带清零失败的计数并解除锁定，让用户能用临时密码登录。
   */
  public void resetPasswordByOperator(String tempPasswordHash) {
    this.passwordHash = tempPasswordHash;
    this.passwordChangeRequired = true;
    this.failedLoginCount = 0;
    this.lockedUntil = null;
  }

  public UUID getId() {
    return id;
  }

  /** 用户名的值对象。表里存的是小写字符串。 */
  public Username getUsername() {
    return new Username(username);
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getNickname() {
    return nickname;
  }

  public UserStatus getStatus() {
    return status;
  }

  public boolean isPasswordChangeRequired() {
    return passwordChangeRequired;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  /** 失败的计数。包内可见，给测试断言用。 */
  int failedLoginCount() {
    return failedLoginCount;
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
    clock = truncatedToMicroseconds(Clock.systemUTC());
    persisted = true;
  }

  /** 默认昵称：“用户”加标识字符串的后四位（Q-36 默认处理第 5 条）。 */
  private static String defaultNickname(UUID id) {
    String idString = id.toString();
    return DEFAULT_NICKNAME_PREFIX + idString.substring(idString.length() - 4);
  }

  /**
   * 把时钟的精度截断到微秒。
   *
   * <p>数据库的时间戳只存到微秒，而 Linux 上的系统时钟精确到纳秒。不截断的话，时间写进数据库再读出来，会和保存时不一致。
   */
  private static Clock truncatedToMicroseconds(Clock clock) {
    return Clock.tick(clock, TIMESTAMP_PRECISION);
  }
}
