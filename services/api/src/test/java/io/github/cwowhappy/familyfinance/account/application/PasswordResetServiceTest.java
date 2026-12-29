package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.infrastructure.JacksonAuditDetailSerializer;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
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
import tools.jackson.databind.ObjectMapper;

/**
 * 运维命令重置密码的编排（FS-ACC-01 找回密码第 11 步）。用例是 ACC-U20，见 test-cases/账号安全.md。
 *
 * <p>编排服务不加事务（全局约束的分层一节）：临时密码的生成和散列在事务外做完（代码规范 3.8 第 4 条）。 事务的边界在 {@code
 * UserService.applyOperatorReset}，这里用的是真的 {@code UserService} 和真的审计服务，
 * 只把会话服务、审计仓储和散列换成替身——“撤销全部会话”和“写一条地址为空的审计”因此在替身上可见： 撤销只对这个用户、在 T0 发生，审计的用户、对象、结果、地址（空）、发生时间都核对。
 */
class PasswordResetServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 临时密码允许的字符：字母去掉 O、l、I，数字去掉 0、1（设计 5.2 节）。 */
  private static final String TEMP_PASSWORD_PATTERN = "[A-HJ-NP-Za-km-z2-9]{16}";

  private StubUserRepository users;

  private CountingPasswordHashGateway hashGateway;

  private RecordingSessionService sessionService;

  private RecordingAuditLogRepository auditLogs;

  private PasswordResetService service;

  /** 要重置的用户。 */
  private User user;

  /** 同库里的另一个用户：重置只针对前者。 */
  private User otherUser;

  @BeforeEach
  void setUp() {
    users = new StubUserRepository();
    hashGateway = new CountingPasswordHashGateway();
    sessionService = new RecordingSessionService();
    auditLogs = new RecordingAuditLogRepository();
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    UuidV7Generator idGenerator = new UuidV7Generator(clock);
    // 编排层和事务边界都是真的：撤销会话、审计“运维命令重置密码”的行为才会在替身上可见
    UserService userService =
        new UserService(
            users,
            sessionService,
            new AuditLogService(
                auditLogs,
                idGenerator,
                new RetentionProperties(365, 7, 1),
                new JacksonAuditDetailSerializer(new ObjectMapper())),
            null,
            idGenerator,
            null,
            null);
    service = new PasswordResetService(hashGateway, users, userService, clock);
    user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "旧的散列值", null, T0);
    users.put(user);
    otherUser = User.register(UUID.randomUUID(), Username.of("lisi"), "旧的散列值", null, T0);
    users.put(otherUser);
  }

  @Test
  @DisplayName("重置：换成临时密码、撤销全部会话、写一条地址为空的审计（ACC-U20）")
  void resetsRevokesAllSessionsAndAudits() {
    String tempPassword = service.reset("zhangsan");

    // 临时密码 16 位且不含 0、O、1、l、I（生成器另有专测）
    assertThat(tempPassword).hasSize(16).matches(TEMP_PASSWORD_PATTERN);
    // 换成临时密码：保存下来的散列值就是临时密码的散列值，且标记必须先改密码
    User saved = users.byId.get(user.getId());
    assertThat(saved.getPasswordHash()).isEqualTo(hashGateway.encodedOf(tempPassword));
    assertThat(saved.isPasswordChangeRequired()).isTrue();
    // 撤销全部会话：恰好一次，这个用户、在 T0
    assertThat(sessionService.revokeAllCalls).hasSize(1);
    assertThat(sessionService.revokeAllCalls.get(0).userId()).isEqualTo(user.getId());
    assertThat(sessionService.revokeAllCalls.get(0).at()).isEqualTo(T0);
    // 审计：恰好一条“运维命令重置密码”，用户、对象、结果都对，地址为空（命令不是从 HTTP 请求发起的），发生时间是 T0
    assertThat(auditLogs.saved).hasSize(1);
    AuditLog audit = auditLogs.saved.get(0);
    assertThat(audit.getAction()).isEqualTo(AuditAction.PASSWORD_RESET_BY_OPERATOR);
    assertThat(audit.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(audit.getUserId()).isEqualTo(user.getId());
    assertThat(audit.getTarget()).isEqualTo("zhangsan");
    assertThat(audit.getIpAddress()).isNull();
    assertThat(audit.getCreatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("只重置这个用户的：别的用户的会话没有撤销，密码没有动（ACC-U20 的另一半）")
  void otherUsersSessionsAreUntouched() {
    service.reset("zhangsan");

    // 撤销的是这个用户的全部会话，不是别人的
    assertThat(sessionService.revokeAllCalls).hasSize(1);
    assertThat(sessionService.revokeAllCalls.get(0).userId()).isEqualTo(user.getId());
    // 别的用户的散列值还是原来的
    assertThat(users.byId.get(otherUser.getId()).getPasswordHash()).isEqualTo("旧的散列值");
  }

  @Test
  @DisplayName("用户名不存在时抛出异常：不散列、不撤销会话、不写审计（ACC-I53 的前提）")
  void unknownUsernameThrows() {
    assertThatThrownBy(() -> service.reset("nobody"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("用户不存在");

    assertThat(hashGateway.hashCalls).isZero();
    assertThat(sessionService.revokeAllCalls).isEmpty();
    assertThat(auditLogs.saved).isEmpty();
  }

  /** 会数调用次数的散列替身：记下散列过的口令和对应的散列值。 */
  private static final class CountingPasswordHashGateway implements PasswordHashGateway {

    private final Map<String, String> encoded = new HashMap<>();

    private int hashCalls;

    @Override
    public String hash(String raw) {
      hashCalls++;
      String value = "散列值-" + hashCalls;
      encoded.put(raw, value);
      return value;
    }

    @Override
    public boolean matches(String raw, String hash) {
      return hash.equals(encoded.get(raw));
    }

    /** 口令散列后的值，没散列过时是 null。 */
    String encodedOf(String raw) {
      return encoded.get(raw);
    }
  }

  /** 用户仓储的替身：名字和标识各存一份。 */
  static final class StubUserRepository implements UserRepository {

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

  /** 会话服务的替身：只记录撤销了谁、在什么时刻，不碰真实的仓储。 */
  private static final class RecordingSessionService extends SessionService {

    /** 记录到的撤销：哪个用户、什么时刻。 */
    record RevokedCall(UUID userId, Instant at) {}

    private final List<RevokedCall> revokeAllCalls = new ArrayList<>();

    RecordingSessionService() {
      super(null, null, null);
    }

    @Override
    public int revokeAll(UUID userId, Instant now) {
      revokeAllCalls.add(new RevokedCall(userId, now));
      return 1;
    }
  }

  /** 审计仓储的替身：只收集保存下来的聚合，填字段的是审计服务的真实实现（地址为空是它的一部分）。 */
  private static final class RecordingAuditLogRepository implements AuditLogRepository {

    private final List<AuditLog> saved = new ArrayList<>();

    @Override
    public AuditLog save(AuditLog log) {
      saved.add(log);
      return log;
    }

    @Override
    public int deleteCreatedBefore(Instant threshold) {
      throw new UnsupportedOperationException("重置密码用不到清理");
    }
  }
}
