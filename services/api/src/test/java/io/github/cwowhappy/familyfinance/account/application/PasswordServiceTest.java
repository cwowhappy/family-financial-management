package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.dto.ChangePasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordWeakException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WrongCurrentPasswordException;
import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import java.time.Clock;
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

/**
 * 修改密码的编排（FS-ACC-01 账号安全第 6 步，设计 2.2 节）。用例是 ACC-I36 到 ACC-I38 在应用层的部分， 见 test-cases/账号安全.md。
 *
 * <p>协作者全部用替身，不连数据库：散列的替身会数调用次数，事务边界的替身只记录收到了什么。 当前口令的校验、新口令的规则校验和散列都在事务外（代码规范 3.8 第 4 条），事务的边界在
 * {@code UserService.changePassword}（改密码、撤销其它会话、审计成功在同一个事务里）。
 */
class PasswordServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 散列的替身只认这个口令，当作已注册的当前口令。 */
  private static final String CURRENT_PASSWORD = "correct-horse-9";

  private StubUserRepository users;

  private CountingPasswordHashGateway hashGateway;

  private StubUserService userService;

  private RecordingAuditLogService auditLogs;

  private PasswordService service;

  /** 修改密码发起的位置。 */
  private final ClientInfo client = new ClientInfo("192.0.2.1", "测试的客户端");

  /** 发起修改的会话：改完密码后它保持有效。 */
  private final UUID sessionId = UUID.randomUUID();

  private User user;

  @BeforeEach
  void setUp() {
    users = new StubUserRepository();
    hashGateway = new CountingPasswordHashGateway();
    userService = new StubUserService();
    auditLogs = new RecordingAuditLogService();
    service =
        new PasswordService(
            new PasswordPolicyDomainService(),
            hashGateway,
            users,
            userService,
            auditLogs,
            Clock.fixed(T0, ZoneOffset.UTC));
    user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "旧的散列值", null, T0);
    users.put(user);
  }

  @Test
  @DisplayName("当前口令不对时不散列新口令，审计记一条失败（ACC-I36 的前提）")
  void wrongCurrentPasswordIsRejectedBeforeHashingNew() {
    // FS-ACC-01 账号安全第 6 步：当前口令是第一道检查，散列新口令（几十毫秒）发生在它之后
    assertThatThrownBy(() ->
            service.change(
                user.getId(),
                sessionId,
                new ChangePasswordRequest("wrong-current-1", "correct-horse-10"),
                client))
        .isInstanceOf(WrongCurrentPasswordException.class);

    assertThat(hashGateway.hashCalls).isZero();
    assertThat(userService.changePasswordCalls).isZero();
    assertThat(auditLogs.recordedActions).containsExactly(AuditAction.PASSWORD_CHANGE);
    assertThat(auditLogs.recordedResults).containsExactly(AuditResult.FAILURE);
  }

  @Test
  @DisplayName("新口令是常见弱口令时拒绝：不散列、不进事务，也没有审计（ACC-I37 的前提）")
  void weakNewPasswordIsRejected() {
    // FS-ACC-01 异常第 3 条：新口令的规则和注册用的是同一个领域服务
    assertThatThrownBy(() ->
            service.change(
                user.getId(),
                sessionId,
                new ChangePasswordRequest(CURRENT_PASSWORD, "password"),
                client))
        .isInstanceOf(PasswordWeakException.class);

    assertThat(hashGateway.hashCalls).isZero();
    assertThat(userService.changePasswordCalls).isZero();
    assertThat(auditLogs.recordedActions).isEmpty();
  }

  @Test
  @DisplayName("当前口令对、新口令合规时委托给事务：散列一次，把散列值和保留的会话交给 UserService")
  void validChangeDelegatesToTransaction() {
    // FS-ACC-01 账号安全第 6 步：事务的边界在 UserService.changePassword，
    // 编排只做校验和散列（代码规范 3.8 第 4 条），不自己调自己的事务方法
    UserResponse response =
        service.change(
            user.getId(),
            sessionId,
            new ChangePasswordRequest(CURRENT_PASSWORD, "correct-horse-10"),
            client);

    assertThat(hashGateway.hashCalls).isEqualTo(1);
    assertThat(userService.changePasswordCalls).isEqualTo(1);
    assertThat(userService.changedUserId).isEqualTo(user.getId());
    assertThat(userService.changedPasswordHash).isEqualTo("散列值-1");
    assertThat(userService.keptSessionId).isEqualTo(sessionId);
    assertThat(response.mustChangePassword()).isFalse();
    // 失败的审计只在当前口令不对时写；成功的审计由事务里的 UserService 写
    assertThat(auditLogs.recordedActions).isEmpty();
  }

  /** 会数调用次数的散列替身：matches 只认“correct-horse-9”。 */
  private static final class CountingPasswordHashGateway implements PasswordHashGateway {

    private int hashCalls;

    @Override
    public String hash(String raw) {
      hashCalls++;
      return "散列值-" + hashCalls;
    }

    @Override
    public boolean matches(String raw, String encoded) {
      return CURRENT_PASSWORD.equals(raw);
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

  /** 事务边界的替身：只记录收到了什么，不碰会话和审计的真实实现。 */
  private static final class StubUserService extends UserService {

    private int changePasswordCalls;

    private UUID changedUserId;

    private String changedPasswordHash;

    private UUID keptSessionId;

    StubUserService() {
      super(null, null, null, null, null, null, null);
    }

    @Override
    public UserResponse changePassword(
        UUID userId, String newPasswordHash, UUID keepSessionId, ClientInfo client, Instant now) {
      changePasswordCalls++;
      changedUserId = userId;
      changedPasswordHash = newPasswordHash;
      keptSessionId = keepSessionId;
      return new UserResponse(userId, "zhangsan", "昵称", false, now, null, null, false);
    }
  }

  /** 审计的替身：只记录动作和结果，不写库。 */
  private static final class RecordingAuditLogService extends AuditLogService {

    private final List<AuditAction> recordedActions = new ArrayList<>();

    private final List<AuditResult> recordedResults = new ArrayList<>();

    RecordingAuditLogService() {
      super(null, null, null, null);
    }

    @Override
    public void recordPasswordChange(
        UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
      recordedActions.add(AuditAction.PASSWORD_CHANGE);
      recordedResults.add(result);
    }
  }
}
