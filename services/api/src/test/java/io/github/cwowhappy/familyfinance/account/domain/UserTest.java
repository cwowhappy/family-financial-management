package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneNotBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatNotBoundException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 用户聚合。用例是 ACC-U03 到 ACC-U09（FS-ACC-01），见 test-cases/账号安全.md。 */
class UserTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 修改发生时拨到的时刻。 */
  private static final Instant T1 = Instant.parse("2026-01-02T00:00:00Z");

  /** T2：BND-U03 里第二次绑微信的时刻。 */
  private static final Instant T2 = Instant.parse("2026-01-03T00:00:00Z");

  /** T3：BND-U03 里解绑微信的时刻。 */
  private static final Instant T3 = Instant.parse("2026-01-04T00:00:00Z");

  /** T0 加 14 分钟，还在锁定期里。 */
  private static final Duration FOURTEEN_MINUTES = Duration.ofMinutes(14);

  /** 锁定的时长，和聚合的常量一致。 */
  private static final Duration LOCK_DURATION = User.LOCK_DURATION;

  /** 以 1a2b 结尾的标识，用来验证默认昵称（ACC-U03）。 */
  private static final UUID ID_ENDING_WITH_1A2B =
      UUID.fromString("00000000-0000-0000-0000-000000001a2b");

  @Test
  @DisplayName("昵称缺省时取“用户”加标识的后四位")
  void defaultNicknameUsesLastFourOfId() {
    // ACC-U03（Q-36 默认处理第 5 条）
    User user = User.register(ID_ENDING_WITH_1A2B, Username.of("zhangsan"), "散列值", null, T0);

    assertThat(user.getNickname()).isEqualTo("用户1a2b");
    assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
    assertThat(user.isPasswordChangeRequired()).isFalse();
    assertThat(user.failedLoginCount()).isZero();
  }

  @Test
  @DisplayName("注册时传了昵称就原样保留，口令存的是散列值")
  void keepsGivenNickname() {
    // ACC-U04（FS-ACC-01 注册第 3 步）
    User user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "散列值", "小明", T0);

    assertThat(user.getNickname()).isEqualTo("小明");
    assertThat(user.getPasswordHash()).isEqualTo("散列值");
  }

  @Test
  @DisplayName("昵称按码点计数：20 个 emoji（40 个 UTF-16 单元、20 个码点）注册成功（HRD-U02）")
  void nicknameOfTwentyEmojiRegisters() {
    // HRD-U02（需求第 44 条；设计 5.7 节第三件）：按 UTF-16 计数时会被多拒的昵称现在能保存
    String nickname = "🙂".repeat(20);
    User user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "散列值", nickname, T0);

    assertThat(user.getNickname()).isEqualTo(nickname);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nicknamesBeyondTwentyCodePoints")
  @DisplayName("昵称超过 20 个码点：VALIDATION_FAILED，明细恰好一条 nickname/SIZE（HRD-U02）")
  void nicknameBeyondTwentyCodePointsIsRejected(String description, String nickname) {
    // HRD-U02（需求第 44 条；设计 5.7 节第三件）：按码点算超长的由聚合拦，写法照口令长度（PasswordPolicyDomainService）
    assertThatThrownBy(
            () -> User.register(UUID.randomUUID(), Username.of("zhangsan"), "散列值", nickname, T0))
        .isInstanceOfSatisfying(
            DomainException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(e.getMessage()).isEqualTo("昵称最多 20 个字");
              assertThat(e.getDetails()).hasSize(1);
              assertThat(e.getDetails().get(0).field()).isEqualTo("nickname");
              assertThat(e.getDetails().get(0).code()).isEqualTo("SIZE");
            });
  }

  static Stream<Arguments> nicknamesBeyondTwentyCodePoints() {
    return Stream.of(
        arguments("21 个 emoji（增补平面，42 个 UTF-16 单元）", "🙂".repeat(21)),
        arguments("21 个“二”（BMP 内，21 个 UTF-16 单元）", "二".repeat(21)));
  }

  @Test
  @DisplayName("口令的校验交给网关：每次调用恰好问一次，正确通过、错误不通过")
  void matchesChecksPasswordThroughGateway() {
    // ACC-U05（FS-ACC-01 登录第 5 步）
    CountingGateway gateway = new CountingGateway();
    User user =
        User.register(UUID.randomUUID(), Username.of("zhangsan"), gateway.hash("正确的口令"), null, T0);

    assertThat(user.matches("正确的口令", gateway)).isTrue();
    assertThat(gateway.matchesCalls).isEqualTo(1);

    assertThat(user.matches("错误的口令", gateway)).isFalse();
    assertThat(gateway.matchesCalls).isEqualTo(2);
  }

  @Test
  @DisplayName("第 5 次失败锁定 15 分钟，锁定期里继续失败不延长")
  void locksOnFifthFailureForFifteenMinutes() {
    // ACC-U06（FS-ACC-01 异常第 5 条）
    User user = newRegisteredUser();
    for (int i = 0; i < 4; i++) {
      user.recordLoginFailure(T0);
    }
    assertThat(user.isLockedAt(T0)).isFalse();

    user.recordLoginFailure(T0); // 第 5 次：锁定到 T0 加 15 分钟
    user.recordLoginFailure(T0.plus(FOURTEEN_MINUTES)); // 锁定期里的失败不再延长
    user.recordLoginFailure(T0.plus(FOURTEEN_MINUTES));

    assertThat(user.isLockedAt(T0.plus(FOURTEEN_MINUTES))).isTrue();
    assertThat(user.isLockedAt(T0.plus(LOCK_DURATION))).isFalse();
  }

  @Test
  @DisplayName("锁过期后再失败重新锁定：新的锁定期里的失败照旧不延长（ACC-U06 沿用，分支评审补充）")
  void rearmsLockWhenFailureHappensAfterLockExpired() {
    // ACC-U06（FS-ACC-01 异常第 5 条，整条分支评审补充）：上面的断言只覆盖锁内和成功后的行为，
    // 漏了锁过期后的第一次失败——按旧实现计数已不等于 5，之后再也不会锁定，第一个锁定期一过锁定就失效了
    User user = newRegisteredUser();
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      user.recordLoginFailure(T0);
    }
    Instant lockEnd = T0.plus(LOCK_DURATION);
    assertThat(user.isLockedAt(lockEnd)).isFalse();

    user.recordLoginFailure(lockEnd); // 锁过期后的第一次失败：重新锁定

    assertThat(user.failedLoginCount()).isEqualTo(User.MAX_FAILED_ATTEMPTS + 1);
    assertThat(user.remainingLockAt(lockEnd)).isEqualTo(LOCK_DURATION);
    assertThat(user.isLockedAt(lockEnd.plus(LOCK_DURATION))).isFalse();

    // 新的锁定期里的失败照旧不延长
    user.recordLoginFailure(lockEnd.plus(FOURTEEN_MINUTES));
    assertThat(user.remainingLockAt(lockEnd.plus(FOURTEEN_MINUTES)))
        .isEqualTo(Duration.ofMinutes(1));
  }

  @Test
  @DisplayName("锁定的剩余时长：锁定期里是到解锁的时长，没锁定或已解锁是零")
  void remainingLockIsZeroUnlessLocked() {
    // FS-ACC-01 异常第 5 条：锁定提示里的分钟数按剩余时长向上取整（设计 1.2 节）
    User user = newRegisteredUser();
    assertThat(user.remainingLockAt(T0)).isEqualTo(Duration.ZERO);

    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      user.recordLoginFailure(T0);
    }
    assertThat(user.remainingLockAt(T0)).isEqualTo(LOCK_DURATION);
    assertThat(user.remainingLockAt(T0.plus(FOURTEEN_MINUTES))).isEqualTo(Duration.ofMinutes(1));
    assertThat(user.remainingLockAt(T0.plus(LOCK_DURATION))).isEqualTo(Duration.ZERO);
  }

  @Test
  @DisplayName("登录成功清零失败的计数并解除锁定")
  void loginSuccessClearsLockAndCount() {
    // ACC-U07（FS-ACC-01 异常第 5 条）
    User user = newRegisteredUser();
    for (int i = 0; i < 5; i++) {
      user.recordLoginFailure(T0);
    }
    assertThat(user.isLockedAt(T0)).isTrue();

    user.recordLoginSuccess(T0);

    assertThat(user.isLockedAt(T0)).isFalse();
    assertThat(user.failedLoginCount()).isZero();
  }

  @Test
  @DisplayName("修改密码换成新的散列值，并取消“必须先改密码”")
  void changePasswordClearsFlag() {
    // ACC-U08（FS-ACC-01 账号安全第 6 步）
    User user = newRegisteredUser();
    user.resetPasswordByOperator("临时散列", T0);

    user.changePassword("新的散列值", T0);

    assertThat(user.getPasswordHash()).isEqualTo("新的散列值");
    assertThat(user.isPasswordChangeRequired()).isFalse();
  }

  @Test
  @DisplayName("运维命令重置密码：换成临时散列值，标记必须先改密码，计数清零")
  void operatorResetSetsFlagAndClearsCount() {
    // ACC-U09（FS-ACC-01 找回密码第 11 步）
    User user = newRegisteredUser();
    for (int i = 0; i < 3; i++) {
      user.recordLoginFailure(T0);
    }

    user.resetPasswordByOperator("临时散列", T0);

    assertThat(user.getPasswordHash()).isEqualTo("临时散列");
    assertThat(user.isPasswordChangeRequired()).isTrue();
    assertThat(user.failedLoginCount()).isZero();
    assertThat(user.isLockedAt(T0)).isFalse();
  }

  private static User newRegisteredUser() {
    return User.register(UUID.randomUUID(), Username.of("zhangsan"), "散列值", "张三", T0);
  }

  @Test
  @DisplayName("注册把创建时间和修改时间都写成传入的 now")
  void registerWritesTimestampsFromNow() {
    // 全局约束的“时间”一条：工厂方法把两个时间戳都定下来，不由 @PrePersist 取
    User user = newRegisteredUser();

    assertThat(user.getCreatedAt()).isEqualTo(T0);
    assertThat(user.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("登录失败把修改时间更新成传入的 now，创建时间不变")
  void loginFailureUpdatesUpdatedAt() {
    User user = newRegisteredUser();

    user.recordLoginFailure(T1);

    assertThat(user.getCreatedAt()).isEqualTo(T0);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("登录成功把修改时间更新成传入的 now，创建时间不变")
  void loginSuccessUpdatesUpdatedAt() {
    User user = newRegisteredUser();

    user.recordLoginSuccess(T1);

    assertThat(user.getCreatedAt()).isEqualTo(T0);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("改密码把修改时间更新成传入的 now，创建时间不变")
  void changePasswordUpdatesUpdatedAt() {
    User user = newRegisteredUser();

    user.changePassword("新的散列值", T1);

    assertThat(user.getCreatedAt()).isEqualTo(T0);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("运维命令重置密码把修改时间更新成传入的 now，创建时间不变")
  void operatorResetUpdatesUpdatedAt() {
    User user = newRegisteredUser();

    user.resetPasswordByOperator("临时散列", T1);

    assertThat(user.getCreatedAt()).isEqualTo(T0);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("绑定手机号：写入值对象、盲索引和绑定时刻，修改时间是绑定时刻；已绑定再绑被聚合拦下（BND-U01）")
  void bindPhoneWritesFieldsAndRejectsSecondBinding() {
    // BND-U01（需求第 8 条；FS-ACC-01 处理逻辑第 7 步；设计 1.2.2 节）
    User user = newRegisteredUser();
    user.bindPhone(PhoneNumber.of("13900000002"), "盲索引-0002", T1);

    assertThat(user.getPhone()).isEqualTo(PhoneNumber.of("13900000002"));
    assertThat(user.getPhone().value()).isEqualTo("+8613900000002");
    assertThat(user.getPhoneBlindIndex()).isEqualTo("盲索引-0002");
    assertThat(user.getPhoneBoundAt()).isEqualTo(T1);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);
    assertThat(user.getCreatedAt()).isEqualTo(T0);

    // 已绑定再绑抛 PhoneAlreadyBoundException，聚合里还是原来的号码
    assertThatThrownBy(() -> user.bindPhone(PhoneNumber.of("13900000009"), "盲索引-0009", T1))
        .isInstanceOf(PhoneAlreadyBoundException.class);
    assertThat(user.getPhone().value()).isEqualTo("+8613900000002");
    assertThat(user.getPhoneBlindIndex()).isEqualTo("盲索引-0002");
  }

  @Test
  @DisplayName("解绑手机号：清空手机号、盲索引和绑定时刻，修改时间是解绑时刻；没绑定就解绑被聚合拦下（BND-U02）")
  void unbindPhoneClearsFieldsAndRejectsWhenNotBound() {
    // BND-U02（需求第 14 条；补充说明第 9 条；设计 1.2.2 节）：会话不在聚合上，解绑不动会话
    User unbound = newRegisteredUser();
    assertThatThrownBy(() -> unbound.unbindPhone(T1)).isInstanceOf(PhoneNotBoundException.class);

    User bound = newRegisteredUser();
    bound.bindPhone(PhoneNumber.of("13900000002"), "盲索引-0002", T0);

    bound.unbindPhone(T1);

    assertThat(bound.getPhone()).isNull();
    assertThat(bound.getPhoneBlindIndex()).isNull();
    assertThat(bound.getPhoneBoundAt()).isNull();
    assertThat(bound.getUpdatedAt()).isEqualTo(T1);
    assertThat(bound.getCreatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("绑微信与绑手机号互相独立、没有前置条件；重复绑与未绑解绑各自被拦（BND-U03）")
  void wechatBindingIsIndependentOfPhone() {
    // BND-U03（需求第 12、23 条；补充说明第 5 条；决策 04；设计 1.2.2 节）
    User user = newRegisteredUser();
    // 没绑定手机号的用户直接绑微信：没有前置条件（决策 04）
    user.bindWechat("openid-a", T1);
    assertThat(user.getWechatOpenid()).isEqualTo("openid-a");
    assertThat(user.getWechatBoundAt()).isEqualTo(T1);
    assertThat(user.getUpdatedAt()).isEqualTo(T1);

    // 已绑微信再绑抛 WechatAlreadyBoundException，标识不变
    assertThatThrownBy(() -> user.bindWechat("openid-b", T2))
        .isInstanceOf(WechatAlreadyBoundException.class);
    assertThat(user.getWechatOpenid()).isEqualTo("openid-a");

    // 解绑成功清两个字段；没绑微信的解绑抛 WechatNotBoundException
    user.unbindWechat(T3);
    assertThat(user.getWechatOpenid()).isNull();
    assertThat(user.getWechatBoundAt()).isNull();
    assertThat(user.getUpdatedAt()).isEqualTo(T3);

    assertThatThrownBy(() -> user.unbindWechat(T3)).isInstanceOf(WechatNotBoundException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("mutatorsGivenNullNow")
  @DisplayName("修改方法传空的当前时间被拦下：抛异常，修改时间还是原来的值")
  void mutatorsRejectNullNow(String description, Consumer<User> mutator) {
    // 修改方法和工厂一样要求当前时间非空：不拦的话 updatedAt 被静默写成 null，拖到 flush 才被非空约束拦下
    User user = newRegisteredUser();

    assertThatThrownBy(() -> mutator.accept(user))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("当前时间不能为空");

    assertThat(user.getUpdatedAt()).isEqualTo(T0);
  }

  static Stream<Arguments> mutatorsGivenNullNow() {
    return Stream.of(
        arguments("记一次登录失败", (Consumer<User>) user -> user.recordLoginFailure(null)),
        arguments("登录成功", (Consumer<User>) user -> user.recordLoginSuccess(null)),
        arguments("改密码", (Consumer<User>) user -> user.changePassword("新的散列值", null)),
        arguments("运维命令重置密码", (Consumer<User>) user -> user.resetPasswordByOperator("临时散列", null)),
        arguments(
            "绑定手机号",
            (Consumer<User>) user -> user.bindPhone(PhoneNumber.of("13900000002"), "盲索引", null)),
        arguments("解绑手机号", (Consumer<User>) user -> user.unbindPhone(null)),
        arguments("绑定微信", (Consumer<User>) user -> user.bindWechat("openid-a", null)),
        arguments("解绑微信", (Consumer<User>) user -> user.unbindWechat(null)));
  }

  /** 计数的替身：散列值加上前缀，matches 时按前缀判断，并记下被调用的次数。 */
  private static final class CountingGateway implements PasswordHashGateway {

    private int matchesCalls;

    @Override
    public String hash(String raw) {
      return "散列:" + raw;
    }

    @Override
    public boolean matches(String raw, String encoded) {
      matchesCalls++;
      return encoded.equals("散列:" + raw);
    }
  }
}
