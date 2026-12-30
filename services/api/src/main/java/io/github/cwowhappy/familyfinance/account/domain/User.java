package io.github.cwowhappy.familyfinance.account.domain;

import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneNotBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatNotBoundException;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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

  /** 默认昵称的前缀，后面接标识字符串的后四位（Q-36 默认处理第 5 条）。 */
  private static final String DEFAULT_NICKNAME_PREFIX = "用户";

  /** 昵称的最长长度，按码点数算（需求第 44 条；设计 5.7 节第三件）。Bean Validation 的 @Size 数的是 UTF-16 单元，这里不靠它。 */
  private static final int NICKNAME_MAX_CODE_POINTS = 20;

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

  /**
   * 绑定的手机号：列里是 AES-256-GCM 的密文（{@code phone_ciphertext}），加解密只发生在转换器里 （需求第 40 条；设计 1.3
   * 节），聚合里持有的是值对象。转换器（{@code PhoneNumberCipherConverter}）以 {@code autoApply} 生效于全部 PhoneNumber
   * 类型的属性，实体上不引用基础设施层的类（架构规则：领域层不依赖任何外层）。 盲索引不在这里算——由应用服务算好经 {@link #bindPhone} 传入（决策 05）。
   */
  @Column(name = "phone_ciphertext")
  private PhoneNumber phone;

  /** 手机号的盲索引：查重和唯一约束用的是它（决策 06），绑定时由应用服务传入。 */
  @Column(name = "phone_blind_index")
  private String phoneBlindIndex;

  /** 绑定手机号的时刻。 */
  @Column(name = "phone_bound_at")
  private Instant phoneBoundAt;

  /** 绑定的微信标识：明文存（需求第 39 条），唯一约束兜底。 */
  @Column(name = "wechat_openid")
  private String wechatOpenid;

  /** 绑定微信的时刻。 */
  @Column(name = "wechat_bound_at")
  private Instant wechatBoundAt;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected User() {}

  /**
   * 注册：保存已经校验过的用户名、口令的散列值和昵称，状态正常（FS-ACC-01 注册第 3 步）。
   *
   * <p>昵称传 {@code null} 时取“用户”加标识字符串的后四位（Q-36 默认处理第 5 条）；传了昵称的按码点计数， 超过 20 个字抛 {@code
   * VALIDATION_FAILED}、明细 {@code nickname}/{@code SIZE}（需求第 44 条）。标识和创建时间在构造时就定下来（决策 13）。
   */
  public static User register(
      UUID id, Username username, String passwordHash, String nickname, Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(username, "用户名不能为空");
    Objects.requireNonNull(passwordHash, "口令的散列值不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    // 昵称按码点计数（需求第 44 条；设计 5.7 节第三件）：请求对象上的宽松上限只挡超长输入，
    // 权威的校验在这里——增补平面的字符（如 emoji）一个占两个 UTF-16 单元，按单元数会多拒；
    // 写法照 PasswordPolicyDomainService 对口令长度的校验
    if (nickname != null
        && nickname.codePointCount(0, nickname.length()) > NICKNAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "昵称最多 20 个字",
          List.of(new ErrorDetail("nickname", "SIZE", "昵称最多 20 个字")));
    }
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
    return user;
  }

  /** 校验口令是否正确，由端口 {@link PasswordHashGateway} 完成（FS-ACC-01 登录第 5 步）。 */
  public boolean matches(String rawPassword, PasswordHashGateway gateway) {
    return gateway.matches(rawPassword, passwordHash);
  }

  /**
   * 记一次登录失败：连续失败的次数加 1，到第 5 次时锁定 15 分钟（FS-ACC-01 异常第 5 条）， 修改时间取 {@code now}。
   *
   * <p>锁定期里再失败不延长锁定；锁过期之后的第一次失败重新锁定——计数在第一次锁定期结束时已经停在第 5 次， 只按“等于
   * 5”判断的话，熬过第一个锁定期之后锁定就再也不生效了（整条分支评审的问题 1）。
   */
  public void recordLoginFailure(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    failedLoginCount++;
    if (failedLoginCount == MAX_FAILED_ATTEMPTS
        || (failedLoginCount > MAX_FAILED_ATTEMPTS && !isLockedAt(now))) {
      lockedUntil = now.plus(LOCK_DURATION);
    }
    updatedAt = now;
  }

  /** 是否在锁定期内（FS-ACC-01 异常第 5 条）。没锁定过，或者已经解锁，都是 {@code false}。 */
  public boolean isLockedAt(Instant now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  /** 锁定的剩余时长：锁定期里是到解锁还剩的时长，没锁定（或已解锁）时是零（FS-ACC-01 异常第 5 条）。 */
  public Duration remainingLockAt(Instant now) {
    if (lockedUntil == null || !now.isBefore(lockedUntil)) {
      return Duration.ZERO;
    }
    return Duration.between(now, lockedUntil);
  }

  /** 登录成功：清零失败的计数，解除锁定（FS-ACC-01 异常第 5 条），修改时间取 {@code now}。 */
  public void recordLoginSuccess(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    failedLoginCount = 0;
    lockedUntil = null;
    this.updatedAt = now;
  }

  /** 改成新的散列值，并取消“必须先改密码”（FS-ACC-01 账号安全第 6 步），修改时间取 {@code now}。 */
  public void changePassword(String newPasswordHash, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.passwordHash = newPasswordHash;
    this.passwordChangeRequired = false;
    this.updatedAt = now;
  }

  /**
   * 运维命令重置密码：换成临时密码的散列值，标记必须先改密码（FS-ACC-01 找回密码第 11 步）， 修改时间取 {@code now}。
   *
   * <p>顺带清零失败的计数并解除锁定，让用户能用临时密码登录。
   */
  public void resetPasswordByOperator(String tempPasswordHash, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.passwordHash = tempPasswordHash;
    this.passwordChangeRequired = true;
    this.failedLoginCount = 0;
    this.lockedUntil = null;
    this.updatedAt = now;
  }

  /**
   * 绑定手机号：写入值对象、盲索引和绑定时刻，修改时间取 {@code now}（需求第 8 条；设计 1.2.2 节）。
   *
   * <p>已绑定再绑抛 {@link PhoneAlreadyBoundException}——规则在聚合里拦（设计 1.7 节）；并发绑同一个号码的
   * 兜底是盲索引列的唯一约束，应用服务在保存时翻译（设计 1.6 节）。盲索引按 E.164 的规范形式算好传入（决策 05、06）。
   */
  public void bindPhone(PhoneNumber phone, String blindIndex, Instant now) {
    Objects.requireNonNull(phone, "手机号不能为空");
    Objects.requireNonNull(blindIndex, "手机号的盲索引不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (this.phone != null) {
      throw new PhoneAlreadyBoundException();
    }
    this.phone = phone;
    this.phoneBlindIndex = blindIndex;
    this.phoneBoundAt = now;
    this.updatedAt = now;
  }

  /**
   * 解绑手机号：清空手机号、盲索引和绑定时刻，修改时间取 {@code now}（需求第 14 条的反向；设计 1.2.2 节）。
   *
   * <p>会话不在聚合上，解绑不动会话（补充说明第 9 条）。解绑的当前口令校验不在这里：应用服务先验口令再调本方法 （设计 1.2.2 节，照 {@code
   * PasswordService.change} 的编排）。
   */
  public void unbindPhone(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (this.phone == null) {
      throw new PhoneNotBoundException();
    }
    this.phone = null;
    this.phoneBlindIndex = null;
    this.phoneBoundAt = null;
    this.updatedAt = now;
  }

  /**
   * 绑定微信：写入标识和绑定时刻，修改时间取 {@code now}（需求第 22 条；设计 1.2.2 节）。
   *
   * <p>与绑手机号互相独立、没有前置条件（决策 04）：只判“已绑定再绑”，不为前置规则留守卫分支。
   */
  public void bindWechat(String openid, Instant now) {
    Objects.requireNonNull(openid, "微信的标识不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (this.wechatOpenid != null) {
      throw new WechatAlreadyBoundException();
    }
    this.wechatOpenid = openid;
    this.wechatBoundAt = now;
    this.updatedAt = now;
  }

  /** 解绑微信：清空标识和绑定时刻，修改时间取 {@code now}（需求第 24 条的反向；设计 1.2.2 节）。 */
  public void unbindWechat(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (this.wechatOpenid == null) {
      throw new WechatNotBoundException();
    }
    this.wechatOpenid = null;
    this.wechatBoundAt = null;
    this.updatedAt = now;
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

  /** 绑定的手机号，没绑定时是 {@code null}。 */
  public PhoneNumber getPhone() {
    return phone;
  }

  /** 手机号的盲索引，没绑定时是 {@code null}。包内可见性不需要，查找由仓储按它做。 */
  public String getPhoneBlindIndex() {
    return phoneBlindIndex;
  }

  /** 绑定手机号的时刻，没绑定时是 {@code null}。 */
  public Instant getPhoneBoundAt() {
    return phoneBoundAt;
  }

  /** 绑定的微信标识，没绑定时是 {@code null}。 */
  public String getWechatOpenid() {
    return wechatOpenid;
  }

  /** 绑定微信的时刻，没绑定时是 {@code null}。 */
  public Instant getWechatBoundAt() {
    return wechatBoundAt;
  }

  public boolean isPasswordChangeRequired() {
    return passwordChangeRequired;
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

  /** 失败的计数。包内可见，给测试断言用。 */
  int failedLoginCount() {
    return failedLoginCount;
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

  /** 默认昵称：“用户”加标识字符串的后四位（Q-36 默认处理第 5 条）。 */
  private static String defaultNickname(UUID id) {
    String idString = id.toString();
    return DEFAULT_NICKNAME_PREFIX + idString.substring(idString.length() - 4);
  }
}
