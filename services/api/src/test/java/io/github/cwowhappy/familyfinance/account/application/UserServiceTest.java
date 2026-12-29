package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneTakenException;
import io.github.cwowhappy.familyfinance.account.infrastructure.JacksonAuditDetailSerializer;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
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
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code UserService} 的落库方法（绑定的落库事务）和两个用户映射（“本人”填完整号码、“看别人”不填）。 用例是 BND-U08 的手机号那一半、ENC-U09，见
 * test-cases/绑定与解绑.md、加密与盲索引.md。
 *
 * <p>仓储替身按真实实现的行为实现：保存按用例的开关抛唯一约束的违例（照注册并发同名用户的既有做法，违例翻译成业务异常的先例是 {@code
 * AuthService.register}）。审计替身把落库的审计行记下来。
 */
class UserServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  private static final ClientInfo CLIENT = new ClientInfo("192.0.2.1", "测试的客户端");

  private StubUserRepository users;

  private RecordingAuditLogRepository auditLogs;

  private StubVerificationCodeRepository codes;

  private UserService service;

  /** 乙：绑定了 13900000001 和微信的用户。 */
  private User yi;

  @BeforeEach
  void setUp() {
    users = new StubUserRepository();
    auditLogs = new RecordingAuditLogRepository();
    codes = new StubVerificationCodeRepository();
    service =
        new UserService(
            users,
            null,
            new AuditLogService(
                auditLogs,
                new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC)),
                new RetentionProperties(365, 7, 1),
                new JacksonAuditDetailSerializer(new ObjectMapper())),
            null,
            new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC)),
            codes);
    // 乙先造成未绑定：绑定的落库测试自己绑（聚合的“已绑定再绑”守卫要先放行）
    yi = User.register(UUID.randomUUID(), Username.of("yiyi"), "散列值", "小乙", T0);
    users.put(yi);
  }

  @Test
  @DisplayName(
      "绑定的落库撞 phone_blind_index 的唯一约束：DataIntegrityViolationException 翻成 PhoneTakenException（BND-U08）")
  void applyPhoneBindingTranslatesUniqueConstraintViolation() {
    // BND-U08（需求第 38 条；决策 06；设计 1.6 节）：并发绑同一个号码的兜底约束撞了之后统一翻译，
    // 不在应用层按约束名甄别（照 AuthService.register 捕获后抛 UsernameTakenException 的先例）；
    // 这个分支经接口不可达（BND-C01 钉的是校验层的失败），这里钉翻译本身
    users.throwOnSave = new DataIntegrityViolationException("ux_users_phone_blind_index");
    codes.consumeAnswer = 1;

    assertThatThrownBy(() ->
            service.applyPhoneBinding(
                yi.getId(),
                PhoneNumber.of("13900000002"),
                "盲索引-0002",
                UUID.randomUUID(),
                CLIENT,
                T0))
        .isInstanceOf(PhoneTakenException.class);

    // 约束撞了就是绑定没成：没有“绑定成功”的审计行
    assertThat(auditLogs.saved).isEmpty();
  }

  @Test
  @DisplayName("绑定的落库顺利时：消费验证码、改聚合、审计 PHONE_BOUND，返回“本人”的映射（BND-U08 的对照）")
  void applyPhoneBindingHappyPathBindsAndAudits() {
    codes.consumeAnswer = 1;

    UserResponse response =
        service.applyPhoneBinding(
            yi.getId(), PhoneNumber.of("13900000002"), "盲索引-0002", UUID.randomUUID(), CLIENT, T0);

    assertThat(response.phone()).isEqualTo("+8613900000002");
    assertThat(codes.consumedId).isNotNull();
    assertThat(auditLogs.saved).hasSize(1);
    assertThat(auditLogs.saved.get(0).getAction()).isEqualTo(AuditAction.PHONE_BOUND);
    assertThat(auditLogs.saved.get(0).getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(auditLogs.saved.get(0).getTarget()).isEqualTo("139****0002");
  }

  @Test
  @DisplayName("“本人”的映射填完整号码，“看别人”的映射（listByIds）不填 phone、绑定时刻也不填（ENC-U09）")
  void selfMappingFillsPhoneAndLookupMappingLeavesItOut() {
    // 乙绑定手机号和微信（聚合方法，Task 3 的 BND-U01..U03 钉过）
    yi.bindPhone(PhoneNumber.of("13900000001"), "盲索引-0001", T0);
    yi.bindWechat("openid-yi", T0);
    // ENC-U09（需求第 36 条；设计 2.3 节）：family 的两个服务经 listByIds 取用户名和昵称，是“看别人”的上下文——
    // 别人的号码不解密、不出 account；绑定时刻同属别人的账号信息，查找映射同样不需要
    UserResponse self = service.get(yi.getId());
    assertThat(self.phone()).isEqualTo("+8613900000001");
    assertThat(self.phoneBoundAt()).isEqualTo(T0);
    assertThat(self.wechatBound()).isTrue();

    List<UserResponse> looked = service.listByIds(List.of(yi.getId()));
    assertThat(looked).hasSize(1);
    assertThat(looked.get(0).username()).isEqualTo("yiyi");
    assertThat(looked.get(0).nickname()).isEqualTo("小乙");
    assertThat(looked.get(0).phone()).isNull();
    assertThat(looked.get(0).phoneBoundAt()).isNull();
    // 微信的标记照实：只给标记，不返回微信标识（需求第 21 条）
    assertThat(looked.get(0).wechatBound()).isTrue();
  }

  /** 用户仓储的替身：名字和标识各存一份，保存按开关抛唯一约束的违例。 */
  private static final class StubUserRepository implements UserRepository {

    private final Map<String, User> byUsername = new HashMap<>();

    private final Map<UUID, User> byId = new HashMap<>();

    private DataIntegrityViolationException throwOnSave;

    void put(User user) {
      byUsername.put(user.getUsername().value(), user);
      byId.put(user.getId(), user);
    }

    @Override
    public User save(User user) {
      if (throwOnSave != null) {
        throw throwOnSave;
      }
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
    public List<User> findByIds(Collection<UUID> ids) {
      return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    @Override
    public Optional<User> findByPhoneBlindIndex(String phoneBlindIndex) {
      return byId.values().stream()
          .filter(user -> phoneBlindIndex.equals(user.getPhoneBlindIndex()))
          .findFirst();
    }

    @Override
    public Optional<User> findByWechatOpenid(String openid) {
      return byId.values().stream()
          .filter(user -> openid.equals(user.getWechatOpenid()))
          .findFirst();
    }
  }

  /** 审计仓储的替身：把落库的审计行记下来（AuditLogService 真的跑，动作和对象的映射才被盖到）。 */
  private static final class RecordingAuditLogRepository implements AuditLogRepository {

    private final List<AuditLog> saved = new ArrayList<>();

    @Override
    public AuditLog save(AuditLog log) {
      saved.add(log);
      return log;
    }

    @Override
    public int deleteCreatedBefore(Instant threshold) {
      return 0;
    }
  }

  /** 验证码仓储的替身：消费按开关返回受影响行数，记下消费的是哪一行。 */
  private static final class StubVerificationCodeRepository implements VerificationCodeRepository {

    private int consumeAnswer;

    private UUID consumedId;

    @Override
    public VerificationCode save(VerificationCode code) {
      return code;
    }

    @Override
    public Optional<VerificationCode> findLatestUsable(
        String phoneBlindIndex, VerificationCodePurpose purpose, Instant now) {
      return Optional.empty();
    }

    @Override
    public int consumeIfUsable(UUID id, Instant now) {
      consumedId = id;
      return consumeAnswer;
    }

    @Override
    public int recordFailedAttempt(UUID id, Instant now) {
      return 0;
    }

    @Override
    public int countSentByPhoneSince(String phoneBlindIndex, Instant since) {
      return 0;
    }

    @Override
    public int countSentByUserSince(UUID userId, Instant since) {
      return 0;
    }

    @Override
    public void deleteById(UUID id) {
      // 没有用例走到这里
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
      return 0;
    }
  }
}
