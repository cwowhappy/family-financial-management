package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.dto.LoginRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.LoginResult;
import io.github.cwowhappy.familyfinance.account.application.dto.RegisterRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.LoginFailureGateway;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.exception.AccountLockedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.InvalidCredentialsException;
import io.github.cwowhappy.familyfinance.account.domain.exception.InviteCodeInvalidException;
import io.github.cwowhappy.familyfinance.account.domain.exception.UsernameTakenException;
import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 注册、登录、退出的编排。用例是 ACC-U19 和登录在事务外的两道检查（FS-ACC-01 登录第 5 步、设计 1.2 节），见 test-cases/账号安全.md。
 *
 * <p>协作者全部用替身，不连数据库：散列的替身会数调用次数，编排的替身只记录收到了什么。事务的边界在协作者上， 这里验证的是编排的顺序和异常的翻译。
 */
class AuthServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 配置里的注册邀请码。 */
  private static final String INVITE_CODE = "test-invite";

  private StubUserRepository users;

  private CountingPasswordHashGateway hashGateway;

  private StubUserService userService;

  private RecordingAuditLogService auditLogs;

  private RecordingLoginFailureGateway loginFailures;

  private AuthService service;

  /** 登录、注册发起的位置。 */
  private final ClientInfo client = new ClientInfo("192.0.2.1", "测试的客户端");

  @BeforeEach
  void setUp() {
    users = new StubUserRepository();
    hashGateway = new CountingPasswordHashGateway();
    userService = new StubUserService();
    auditLogs = new RecordingAuditLogService();
    loginFailures = new RecordingLoginFailureGateway();
    service =
        new AuthService(
            INVITE_CODE,
            new PasswordPolicyDomainService(),
            hashGateway,
            users,
            userService,
            auditLogs,
            loginFailures,
            Clock.fixed(T0, ZoneOffset.UTC));
    // 构造时为“用户名不存在”的假散列值散列过一次（设计 1.2 节），计数归零，用例从零断言
    hashGateway.reset();
  }

  @Test
  @DisplayName("用户名不存在时也对一个固定的假散列值校验一次口令，替身的校验恰好被调用 1 次（ACC-U19）")
  void unknownUsernameStillVerifiesAgainstDummyHash() {
    // ACC-U19（FS-ACC-01 登录第 5 步；设计 1.2 节）：耗时和用户名存在时一样
    assertThatThrownBy(() -> service.login(new LoginRequest("nobody", "随便的口令一"), client))
        .isInstanceOf(InvalidCredentialsException.class);

    assertThat(hashGateway.matchesCalls).isEqualTo(1);
    // 不存在的用户名，失败的计数记在计数表里，恰好一次
    assertThat(loginFailures.recordedFailures).containsExactly("nobody");
    // 没有真实用户，编排的记失败不会被调用
    assertThat(userService.recordLoginFailureCalls).isZero();
  }

  @Test
  @DisplayName("锁定的账号在口令校验之前就被拒绝：不校验口令，审计一条登录失败")
  void lockedAccountIsRejectedBeforePasswordCheck() {
    // FS-ACC-01 异常第 5 条：锁定期的检查在散列之前，锁定的尝试不耗时
    User user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "散列值", null, T0);
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      user.recordLoginFailure(T0);
    }
    users.put(user);

    assertThatThrownBy(() -> service.login(new LoginRequest("zhangsan", "正确的口令八"), client))
        .isInstanceOf(AccountLockedException.class)
        .hasMessageContaining("15");

    assertThat(hashGateway.matchesCalls).isZero();
    assertThat(auditLogs.recordedActions).containsExactly(AuditAction.LOGIN_FAILURE);
  }

  @Test
  @DisplayName("邀请码不对就拒绝，口令的散列和用户的保存都不会发生")
  void wrongInviteCodeIsRejected() {
    // FS-ACC-01 异常第 1 条：邀请码是注册的第一道检查，用恒定时间的比较
    RegisterRequest request = new RegisterRequest("wrong-code", "zhangsan", "正确的口令八", "昵称");

    assertThatThrownBy(() -> service.register(request, client))
        .isInstanceOf(InviteCodeInvalidException.class);

    assertThat(hashGateway.hashCalls).isZero();
    assertThat(userService.registerCalls).isZero();
  }

  @Test
  @DisplayName("并发注册撞了唯一约束时翻译成“用户名已占用”，不报 500（ACC-I58 的前提）")
  void concurrentDuplicateIsTranslatedToUsernameTaken() {
    // FS-ACC-01 异常第 2 条：唯一约束兜底，违例在事务提交时冒出来，翻译给调用方的是领域异常
    userService.exceptionOnRegister = new DataIntegrityViolationException("ux_users_username");
    RegisterRequest request = new RegisterRequest(INVITE_CODE, "zhangsan", "correct-horse-9", null);

    assertThatThrownBy(() -> service.register(request, client))
        .isInstanceOf(UsernameTakenException.class);
  }

  /** 会数调用次数的散列替身：matches 只认“correct-horse-9”。 */
  private static final class CountingPasswordHashGateway implements PasswordHashGateway {

    private int hashCalls;

    private int matchesCalls;

    void reset() {
      hashCalls = 0;
      matchesCalls = 0;
    }

    @Override
    public String hash(String raw) {
      hashCalls++;
      return "散列值-" + hashCalls;
    }

    @Override
    public boolean matches(String raw, String encoded) {
      matchesCalls++;
      return "correct-horse-9".equals(raw);
    }
  }

  /** 用户仓储的替身：名字和标识各存一份。 */
  private static final class StubUserRepository implements UserRepository {

    private final Map<String, User> byUsername = new HashMap<>();

    private final Map<UUID, User> byId = new HashMap<>();

    void put(User user) {
      byUsername.put(user.getUsername().value(), user);
      byId.put(user.getId(), user);
    }

    @Override
    public User save(User user) {
      put(user);
      return user;
    }

    @Override
    public Optional<User> findById(UUID id) {
      return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<User> findByUsername(Username username) {
      return Optional.ofNullable(byUsername.get(username.value()));
    }

    @Override
    public Optional<User> findByPhoneBlindIndex(String phoneBlindIndex) {
      return Optional.empty();
    }

    @Override
    public Optional<User> findByWechatOpenid(String openid) {
      return Optional.empty();
    }

    @Override
    public List<User> findByIds(Collection<UUID> ids) {
      return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }
  }

  /** 编排的替身：只记录调用，不碰会话和审计的真实实现。 */
  private static final class StubUserService extends UserService {

    private int registerCalls;

    private int recordLoginFailureCalls;

    private DataIntegrityViolationException exceptionOnRegister;

    StubUserService() {
      super(null, null, null, null, null, null, null);
    }

    @Override
    public LoginResult register(
        Username username, String passwordHash, String nickname, ClientInfo client, Instant now) {
      registerCalls++;
      if (exceptionOnRegister != null) {
        throw exceptionOnRegister;
      }
      return new LoginResult(
          new UserResponse(
              UUID.randomUUID(), username.value(), nickname, false, now, null, null, false),
          "令牌");
    }

    @Override
    public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now) {
      recordLoginFailureCalls++;
    }
  }

  /** 审计的替身：只记录动作，不写库。 */
  private static final class RecordingAuditLogService extends AuditLogService {

    private final List<AuditAction> recordedActions = new ArrayList<>();

    RecordingAuditLogService() {
      super(null, null, null, null);
    }

    @Override
    public void recordLoginSuccess(UUID userId, String username, ClientInfo client, Instant now) {
      recordedActions.add(AuditAction.LOGIN_SUCCESS);
    }

    @Override
    public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now) {
      recordedActions.add(AuditAction.LOGIN_FAILURE);
    }

    @Override
    public void recordLogout(UUID userId, String username, ClientInfo client, Instant now) {
      recordedActions.add(AuditAction.LOGOUT);
    }

    @Override
    public void recordPasswordChange(
        UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
      recordedActions.add(AuditAction.PASSWORD_CHANGE);
    }

    @Override
    public void recordPasswordResetByOperator(UUID userId, String username, Instant now) {
      recordedActions.add(AuditAction.PASSWORD_RESET_BY_OPERATOR);
    }
  }

  /** 登录失败计数的替身：只记录记过谁，不锁定。 */
  private static final class RecordingLoginFailureGateway implements LoginFailureGateway {

    private final List<String> recordedFailures = new ArrayList<>();

    @Override
    public void recordFailure(String username, Instant now) {
      recordedFailures.add(username);
    }

    @Override
    public boolean isLocked(String username, Instant now) {
      return false;
    }

    @Override
    public Duration remainingLock(String username, Instant now) {
      return Duration.ZERO;
    }
  }
}
