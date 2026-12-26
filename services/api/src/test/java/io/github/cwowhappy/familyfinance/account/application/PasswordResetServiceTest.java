package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 运维命令重置密码的编排（FS-ACC-01 找回密码第 11 步）。用例是 ACC-U20，见 test-cases/账号安全.md。
 *
 * <p>协作者全部用替身，不连数据库：散列的替身记下散列过的口令，事务边界的替身只记录收到了什么。 编排服务不加事务（全局约束的分层一节）：临时密码的生成和散列在事务外（代码规范 3.8 第 4
 * 条）， 事务的边界在 {@code UserService.applyOperatorReset}——换成临时密码、撤销全部会话、写一条地址为空的审计 都是这个事务的内容，落库的效果由集成用例
 * ACC-I51 和 ACC-D01 验证。
 */
class PasswordResetServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 临时密码允许的字符：字母去掉 O、l、I，数字去掉 0、1（设计 5.2 节）。 */
  private static final String TEMP_PASSWORD_PATTERN = "[A-HJ-NP-Za-km-z2-9]{16}";

  private StubUserRepository users;

  private CountingPasswordHashGateway hashGateway;

  private StubUserService userService;

  private PasswordResetService service;

  /** 要重置的用户。 */
  private User user;

  /** 同库里的另一个用户：重置只针对前者。 */
  private User otherUser;

  @BeforeEach
  void setUp() {
    users = new StubUserRepository();
    hashGateway = new CountingPasswordHashGateway();
    userService = new StubUserService();
    service =
        new PasswordResetService(hashGateway, users, userService, Clock.fixed(T0, ZoneOffset.UTC));
    user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "旧的散列值", null, T0);
    users.put(user);
    otherUser = User.register(UUID.randomUUID(), Username.of("lisi"), "旧的散列值", null, T0);
    users.put(otherUser);
  }

  @Test
  @DisplayName("重置：临时密码 16 位且不含 0、O、1、l、I，事务收到的这个用户的标识和临时密码的散列值（ACC-U20）")
  void resetsRevokesAllSessionsAndAudits() {
    // “换成临时密码、撤销全部会话、写一条地址为空的审计”是 applyOperatorReset 这个事务的内容；
    // 编排的任务是找到用户、在事务外生成并散列临时密码、把散列值交给事务
    String tempPassword = service.reset("zhangsan");

    assertThat(tempPassword).hasSize(16).matches(TEMP_PASSWORD_PATTERN);
    assertThat(userService.resetCalls).isEqualTo(1);
    assertThat(userService.resetUserId).isEqualTo(user.getId());
    // 交进事务的散列值就是临时密码的散列值：用户用临时密码能登录（ACC-I51 验证）
    assertThat(userService.resetPasswordHash).isEqualTo(hashGateway.encodedOf(tempPassword));
    assertThat(userService.resetAt).isEqualTo(T0);
  }

  @Test
  @DisplayName("只重置这个用户的：别的用户没有进事务，密码没有动（ACC-U20 的另一半）")
  void otherUsersSessionsAreUntouched() {
    service.reset("zhangsan");

    assertThat(userService.resetCalls).isEqualTo(1);
    assertThat(userService.resetUserId).isEqualTo(user.getId());
    assertThat(userService.resetUserId).isNotEqualTo(otherUser.getId());
    // 别的用户的散列值还是原来的
    assertThat(users.byId.get(otherUser.getId()).getPasswordHash()).isEqualTo("旧的散列值");
  }

  @Test
  @DisplayName("用户名不存在时抛出异常：不散列，也不进事务（ACC-I53 的前提）")
  void unknownUsernameThrows() {
    assertThatThrownBy(() -> service.reset("nobody"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("用户不存在");

    assertThat(hashGateway.hashCalls).isZero();
    assertThat(userService.resetCalls).isZero();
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
  }

  /** 事务边界的替身：只记录收到了什么，不碰会话和审计的真实实现。 */
  private static final class StubUserService extends UserService {

    private int resetCalls;

    private UUID resetUserId;

    private String resetPasswordHash;

    private Instant resetAt;

    StubUserService() {
      super(null, null, null, null, null);
    }

    @Override
    public void applyOperatorReset(UUID userId, String tempPasswordHash, Instant now) {
      resetCalls++;
      resetUserId = userId;
      resetPasswordHash = tempPasswordHash;
      resetAt = now;
    }
  }
}
