package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.dto.BindPhoneRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.SendPhoneCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UnbindByPasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.WechatAuthorizationResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthState;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthStateRepository;
import io.github.cwowhappy.familyfinance.account.domain.WechatGateway;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneTakenException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsSendFailedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeInvalidException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeRevokedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatNotBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WechatTakenException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WrongCurrentPasswordException;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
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
 * 账号安全的编排（发码、绑定、解绑的口令校验，微信的发起授权与回调）：验证码的散列、发送失败的补偿删行和解绑的口令校验都在落库事务之外 （设计 1.5、1.6 节）。用例是
 * VC-U05、BND-U04、BND-U08、BND-I21（单元半条），见 test-cases/手机号与验证码.md、绑定与解绑.md； 另有四条只靠替身造得出时序的分支用例（state
 * 消费拿 0、目标用户已绑、落库守卫的竞争、未绑定解绑——修复轮，控制者点名）。
 *
 * <p>协作者全部用替身，不连数据库（照 {@code PasswordServiceTest} 的写法）：验证码仓储的替身按真实实现的语义做计数和删行，
 * 事务边界的替身只记录收到了什么。审计失败的次序（先记审计、再抛）用编排与替身共用的一张调用次序表钉住。
 */
class AccountSecurityServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  private static final ClientInfo CLIENT = new ClientInfo("192.0.2.1", "测试的客户端");

  /** 编排、审计替身、事务边界替身共用的调用次序表（BND-U04 的次序断言用它）。 */
  private List<String> sequence;

  private StubVerificationCodeRepository codes;

  private StubUserService userService;

  private StubSmsGateway smsGateway;

  private StubPasswordHashGateway passwordHash;

  private StubWechatGateway wechatGateway;

  private StubWechatAuthStateRepository wechatStates;

  private AccountSecurityService service;

  /** 甲：没绑定的用户。 */
  private User jia;

  /** 乙：绑定了 13900000001 的用户。 */
  private User yi;

  @BeforeEach
  void setUp() {
    sequence = new ArrayList<>();
    StubVerificationCodeRepository stubCodes = new StubVerificationCodeRepository();
    codes = stubCodes;
    smsGateway = new StubSmsGateway();
    passwordHash = new StubPasswordHashGateway();
    wechatGateway = new StubWechatGateway();
    wechatStates = new StubWechatAuthStateRepository();
    userService = new StubUserService(sequence, stubCodes, wechatStates);
    StubUserRepository users = new StubUserRepository();
    service =
        new AccountSecurityService(
            codes,
            new RetentionProperties(365, 7, 1),
            users,
            userService,
            new RecordingAuditLogService(sequence),
            smsGateway,
            passwordHash,
            new StubFieldCipher(),
            new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC)),
            wechatStates,
            wechatGateway,
            new WechatProperties("fixed", "", "", "http://localhost:3000"),
            Clock.fixed(T0, ZoneOffset.UTC));
    jia = User.register(UUID.randomUUID(), Username.of("jiajia"), "散列值", null, T0);
    users.put(jia);
    yi = User.register(UUID.randomUUID(), Username.of("yiyi"), "散列值", null, T0);
    yi.bindPhone(PhoneNumber.of("13900000001"), "盲索引-0001", T0);
    users.put(yi);
  }

  @Test
  @DisplayName("短信发送失败删掉刚插的验证码行，紧接着重发不被 60 秒卡住（VC-U05）")
  void sendFailureDeletesTheRowAndRetryIsNotBlocked() {
    // VC-U05（需求第 10 条；设计 1.5 节第 4 步、1.6 节）：发送在落库事务提交之后；失败删行让用户立刻可重试
    smsGateway.failNext();
    assertThatThrownBy(() ->
            service.sendPhoneCode(jia.getId(), new SendPhoneCodeRequest("13900000002"), CLIENT))
        .isInstanceOf(SmsSendFailedException.class);

    // 刚插的行删掉了：仓储里没有甲的验证码行，删除是经 UserService 的事务方法走的
    assertThat(codes.rows).isEmpty();
    assertThat(userService.deletedCodeIds).hasSize(1);
    assertThat(userService.issuedCodes).hasSize(1);

    // 不拨时钟紧接着重发：60 秒的计数按仓储里剩下的行数出来（0 条），窗口卡不住重试；这一次发送成功
    service.sendPhoneCode(jia.getId(), new SendPhoneCodeRequest("13900000002"), CLIENT);

    assertThat(codes.rows).hasSize(1);
    assertThat(codes.rows.get(0).getPurpose()).isEqualTo(VerificationCodePurpose.BIND_PHONE);
    assertThat(codes.rows.get(0).getPhoneBlindIndex()).isEqualTo("盲索引:+8613900000002");
    assertThat(smsGateway.sentCodes).hasSize(1);
    assertThat(smsGateway.sentCodes.get(0)).matches("\\d{6}");
    assertThat(userService.issuedCodes).hasSize(2);
    assertThat(userService.deletedCodeIds).hasSize(1);
  }

  @Test
  @DisplayName("解绑口令不对：先记一条 PHONE_UNBOUND 的失败审计、再抛，落库没有被调；口令对时走落库（BND-U04）")
  void unbindAuditsFailureBeforeThrowingAndDelegatesWhenPasswordMatches() {
    // BND-U04（需求第 13 条；设计 1.2.2、1.6 节）：口令的校验和审计失败在落库事务之外独立发生，次序用共用的调用次序表钉住
    passwordHash.matchesAnswer = false;
    assertThatThrownBy(() ->
            service.unbindPhone(yi.getId(), new UnbindByPasswordRequest("wrong-pass"), CLIENT))
        .isInstanceOf(WrongCurrentPasswordException.class);

    // 审计在抛之前：次序表里只有审计这一条（抛发生在审计之后），落库的调用没出现
    assertThat(sequence).containsExactly("audit:PHONE_UNBOUND:FAILURE:139****0001");
    assertThat(userService.removePhoneBindingCalls).isZero();
    assertThat(yi.getPhone()).isNotNull();

    // 口令对：走落库（解绑的聚合方法在落库事务里），审计成功由落库方法写
    passwordHash.matchesAnswer = true;
    service.unbindPhone(yi.getId(), new UnbindByPasswordRequest("Correct-horse-9"), CLIENT);

    assertThat(userService.removePhoneBindingCalls).isEqualTo(1);
    assertThat(sequence)
        .containsExactly("audit:PHONE_UNBOUND:FAILURE:139****0001", "removePhoneBinding");
  }

  @Test
  @DisplayName("绑定手机号没有可用的验证码：输错 5 次作废的报 REVOKED，从没发过码的号码报 INVALID（BND-I21）")
  void bindPhoneDistinguishesRevokedFromNeverIssued() {
    // BND-I21（需求第 6 条；设计 1.6 节）：没有可用的行时照找回密码的提交查最近一条——次数到上限是输错作废，
    // 过期、重放、从没发过统一报无效。过期和重放由集成用例钉（这里时钟是固定的），钉这两种
    service.sendPhoneCode(jia.getId(), new SendPhoneCodeRequest("13900000002"), CLIENT);
    VerificationCode issued = codes.rows.get(0);
    for (int attempt = 1; attempt <= VerificationCode.MAX_ATTEMPTS; attempt++) {
      issued.recordFailedAttempt(T0);
    }

    assertThatThrownBy(() ->
            service.bindPhone(jia.getId(), new BindPhoneRequest("13900000002", "000000"), CLIENT))
        .isInstanceOf(VerificationCodeRevokedException.class);

    // 从没发过码的号码：没有行可查，报无效而不是作废；两种情形落库都没有被调
    assertThatThrownBy(() ->
            service.bindPhone(jia.getId(), new BindPhoneRequest("13900000009", "000000"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);
    assertThat(userService.sequence).doesNotContain("applyPhoneBinding");
  }

  @Test
  @DisplayName("绑定撞 phone_blind_index 的唯一约束：违例从落库事务的提交冒出来，编排翻成 PhoneTakenException（BND-U08）")
  void bindPhoneTranslatesUniqueConstraintViolation() {
    // BND-U08（需求第 38 条；决策 06；设计 1.6 节）：并发绑同一个号码的兜底约束撞了之后统一翻译，
    // 不在应用层按约束名甄别（照 AuthService.register 在编排层捕获后抛 UsernameTakenException 的先例）；
    // 这个分支在接口上只有真并发撞唯一约束时才走到（BND-C01 的失败方多半在校验层就失败），这里钉翻译本身。
    // 走真实的编排：发码 → 取码 → 绑定；替身的落库在“提交”时抛违例（和真实路径一致）
    service.sendPhoneCode(jia.getId(), new SendPhoneCodeRequest("13900000002"), CLIENT);
    String code = smsGateway.sentCodes.get(0);
    userService.throwOnApply = new DataIntegrityViolationException("ux_users_phone_blind_index");

    Throwable thrown =
        assertThatThrownBy(() ->
                service.bindPhone(jia.getId(), new BindPhoneRequest("13900000002", code), CLIENT))
            .isInstanceOf(PhoneTakenException.class)
            .hasMessage("这个手机号已被其它账号使用")
            .actual();

    // 挂的错误码是 ACC_PHONE_TAKEN（用例原文钉的码）
    assertThat(((DomainException) thrown).getErrorCode().code()).isEqualTo("ACC_PHONE_TAKEN");

    // 落库被调到了（违例从它的提交冒出来），验证码行还没被消费（替身的落库不真消费）
    assertThat(userService.sequence).contains("applyPhoneBinding");
  }

  @Test
  @DisplayName("绑定微信撞 wechat_openid 的唯一约束：违例从落库事务的提交冒出来，编排翻成 WechatTakenException（BND-U08）")
  void completeWechatBindingTranslatesUniqueConstraintViolation() {
    // BND-U08（需求第 22、38 条；决策 07；设计 1.6 节）的微信一半：并发绑同一个微信的兜底约束撞了之后统一翻译，
    // 位置和注释口径照手机号那一半（围着事务方法捕获）；这个分支经接口只在真并发撞约束时走到（BND-C02 的失败方
    // 多半在查重就命中），这里钉翻译本身。走真实的编排：发起授权（state 落库）→ 回调；替身的落库在“提交”时抛违例
    WechatAuthorizationResponse started = service.startWechatBinding(jia.getId(), CLIENT);
    String state = wechatGateway.states.get(0);
    userService.throwOnApplyWechat = new DataIntegrityViolationException("ux_users_wechat_openid");

    Throwable thrown =
        assertThatThrownBy(() -> service.completeWechatBinding("test-" + state, state, CLIENT))
            .isInstanceOf(WechatTakenException.class)
            .hasMessage("这个微信已被其它账号使用")
            .actual();

    // 挂的错误码是 ACC_WECHAT_TAKEN（用例原文钉的码）
    assertThat(((DomainException) thrown).getErrorCode().code()).isEqualTo("ACC_WECHAT_TAKEN");

    // 落库被调到了（违例从它的提交冒出来），state 行已被原子消费（消费在换取 openid 之前，一次性）
    assertThat(userService.sequence).contains("applyWechatBinding");
    assertThat(userService.issuedStates).hasSize(1);
  }

  @Test
  @DisplayName("state 消费拿 0 行（并发回调的第二个）：completeWechatBinding 返回 empty，落库没有被调")
  void consumeLosingRaceYieldsEmpty() {
    // 用例编号之外的分支用例（修复轮，控制者点名）：消费是 state 一次性的关口（设计 1.6 节）。
    // 如果实现错了会红：把 0 行当成功继续走（换取 openid、落库绑定）的话，empty 的断言和
    // “落库没有被调”都会失败——失败方会把 openid 绑到自己的账号上
    service.startWechatBinding(jia.getId(), CLIENT);
    String state = wechatGateway.states.get(0);
    wechatStates.consumeReturnsZero = true;

    Optional<UserResponse> completed =
        service.completeWechatBinding("test-" + state, state, CLIENT);

    assertThat(completed).as("后到的回调拿 0 行，按“没有完成绑定”处理").isEmpty();
    assertThat(userService.sequence).as("落库没有被调").doesNotContain("applyWechatBinding");
  }

  @Test
  @DisplayName("目标用户已绑微信（另一个 state 刚绑上）：completeWechatBinding 返回 empty，落库没有被调")
  void targetUserAlreadyBoundYieldsEmpty() {
    // completeWechatBinding 第 4 步的守卫（设计 2.2 节的竞争分支；集成造不出时序，单元替身两行造出来）。
    // 如果实现错了会红：漏了这个守卫的话，编排继续走查重（这个 openid 没绑过谁）→ 落库 →
    // 替身返回绑定后的用户，empty 的断言失败
    service.startWechatBinding(jia.getId(), CLIENT);
    String state = wechatGateway.states.get(0);
    jia.bindWechat("openid-其它state刚绑上的", T0);

    Optional<UserResponse> completed =
        service.completeWechatBinding("test-" + state, state, CLIENT);

    assertThat(completed).as("这边的 openid 没有绑到任何人，按“没有完成绑定”处理").isEmpty();
    assertThat(userService.sequence).as("落库没有被调").doesNotContain("applyWechatBinding");
  }

  @Test
  @DisplayName("落库事务里 bindWechat 的守卫抛 WechatAlreadyBoundException：wechatCallbackRedirect 回 failed")
  void applyBindingGuardRaceRedirectsToFailed() {
    // wechatCallbackRedirect 对“第 4 步之后、落库事务里”的竞争回 failed（补充说明第 4 条的第四种结局）。
    // 如果实现错了会红：wechatCallbackRedirect 没接 WechatAlreadyBoundException 的话，
    // 异常从回调入口冒出去，返回值断言之前就失败
    service.startWechatBinding(jia.getId(), CLIENT);
    String state = wechatGateway.states.get(0);
    userService.throwWechatAlreadyBound = true;

    String redirect = service.wechatCallbackRedirect("test-" + state, state, CLIENT);

    assertThat(redirect).endsWith("/settings/account?wechat=failed");
  }

  @Test
  @DisplayName("没绑定微信就解绑：抛 WechatNotBoundException，审计没有新行（BND-I09 的微信同型）")
  void unbindWechatWithoutBoundWechatIsRejectedWithoutAudit() {
    // BND-I09 的微信同型（用例表没有单独编号；需求第 23 条的反向，设计 2.2 节）。
    // 如果实现错了会红：实现没拦的话会走到落库（次序表里出现 removeWechatBinding），
    // 实现先审计了的话次序表里出现 audit:WECHAT_UNBOUND——两个断言各钉一边
    passwordHash.matchesAnswer = true;

    assertThatThrownBy(() ->
            service.unbindWechat(
                jia.getId(), new UnbindByPasswordRequest("Correct-horse-9"), CLIENT))
        .isInstanceOf(WechatNotBoundException.class);

    assertThat(sequence)
        .as("没绑定的解绑：无审计新行、不落库")
        .doesNotContain("audit:WECHAT_UNBOUND", "removeWechatBinding");
  }

  /** 盲索引的替身：固定前缀加规范形式，恒等可查。 */
  private static final class StubFieldCipher implements FieldCipher {

    @Override
    public String encrypt(String plaintext) {
      return "密文:" + plaintext;
    }

    @Override
    public String decrypt(String stored) {
      return stored.substring("密文:".length());
    }

    @Override
    public String blindIndex(String normalized) {
      return "盲索引:" + normalized;
    }
  }

  /** 散列的替身：matches 由用例拨开关（聚合的散列比较由聚合自己的测试钉）。 */
  private static final class StubPasswordHashGateway implements PasswordHashGateway {

    private boolean matchesAnswer;

    @Override
    public String hash(String raw) {
      return "散列:" + raw;
    }

    @Override
    public boolean matches(String raw, String encoded) {
      return matchesAnswer;
    }
  }

  /** 短信网关的替身：第一次发送按用例的开关抛 {@link SmsDeliveryException}，之后成功并记下发出的码。 */
  private static final class StubSmsGateway implements SmsGateway {

    private boolean failNext;

    private final List<String> sentCodes = new ArrayList<>();

    void failNext() {
      this.failNext = true;
    }

    @Override
    public void send(PhoneNumber to, String code) {
      if (failNext) {
        failNext = false;
        throw new SmsDeliveryException();
      }
      sentCodes.add(code);
    }
  }

  /** 验证码仓储的替身：计数按“仓储里还剩的行”算——VC-U05 靠“删行之后计数为 0”成立，替身的计数语义必须和真的仓储一致。 */
  private static final class StubVerificationCodeRepository implements VerificationCodeRepository {

    private final List<VerificationCode> rows = new ArrayList<>();

    @Override
    public VerificationCode save(VerificationCode code) {
      rows.add(code);
      return code;
    }

    @Override
    public Optional<VerificationCode> findLatestUsable(
        String phoneBlindIndex, VerificationCodePurpose purpose, Instant now) {
      return rows.stream()
          .filter(code ->
              code.getPhoneBlindIndex().equals(phoneBlindIndex)
                  && code.getPurpose() == purpose
                  && code.isUsableAt(now))
          .findFirst();
    }

    @Override
    public Optional<VerificationCode> findLatest(
        String phoneBlindIndex, VerificationCodePurpose purpose) {
      // 绑定和找回的提交都靠它区分“输错作废”和“过期/重放/没发过”（BND-I21、RST-I08）；替身照真实的口径取最近一条
      return rows.stream()
          .filter(code ->
              code.getPhoneBlindIndex().equals(phoneBlindIndex) && code.getPurpose() == purpose)
          .reduce((first, second) -> second);
    }

    @Override
    public int consumeIfUsable(UUID id, Instant now) {
      return 0;
    }

    @Override
    public int recordFailedAttempt(UUID id, Instant now) {
      return 0;
    }

    @Override
    public int countSentByPhoneSince(String phoneBlindIndex, Instant since) {
      return (int)
          rows.stream().filter(code -> code.getPhoneBlindIndex().equals(phoneBlindIndex)).count();
    }

    @Override
    public int countSentByUserSince(UUID userId, Instant since) {
      return (int) rows.stream().filter(code -> code.getUserId().equals(userId)).count();
    }

    @Override
    public void deleteById(UUID id) {
      rows.removeIf(code -> code.getId().equals(id));
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
      return 0;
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

  /** 事务边界的替身：记录调用并往共用的次序表里写（审计的替身也往这张表里写）。发码的落库按真实行为委托给验证码仓储的替身， 删除只记录删了谁。 */
  private static final class StubUserService extends UserService {

    private final List<String> sequence;

    private final StubVerificationCodeRepository codes;

    private final StubWechatAuthStateRepository wechatStates;

    private final List<VerificationCode> issuedCodes = new ArrayList<>();

    private final List<WechatAuthState> issuedStates = new ArrayList<>();

    private final List<UUID> deletedCodeIds = new ArrayList<>();

    private int removePhoneBindingCalls;

    /** 打开之后 {@code applyPhoneBinding} 往上抛唯一约束的违例：模拟违例从事务的提交冒出来（BND-U08）。 */
    private DataIntegrityViolationException throwOnApply;

    /** 打开之后 {@code applyWechatBinding} 往上抛唯一约束的违例（BND-U08 的微信一半）。 */
    private DataIntegrityViolationException throwOnApplyWechat;

    /** 打开之后 {@code applyWechatBinding} 往上抛“已绑定”的守卫异常：模拟落库事务里的竞争（修复轮的分支用例）。 */
    private boolean throwWechatAlreadyBound;

    StubUserService(
        List<String> sequence,
        StubVerificationCodeRepository codes,
        StubWechatAuthStateRepository wechatStates) {
      super(null, null, null, null, null, codes, null);
      this.sequence = sequence;
      this.codes = codes;
      this.wechatStates = wechatStates;
    }

    @Override
    public VerificationCode issueVerificationCode(VerificationCode code) {
      issuedCodes.add(code);
      sequence.add("issueCode");
      return codes.save(code);
    }

    @Override
    public void deleteVerificationCode(UUID id) {
      deletedCodeIds.add(id);
      sequence.add("deleteCode");
      codes.deleteById(id);
    }

    @Override
    public WechatAuthState issueWechatAuthState(WechatAuthState state) {
      issuedStates.add(state);
      sequence.add("issueState");
      return wechatStates.save(state);
    }

    @Override
    public UserResponse applyPhoneBinding(
        UUID userId,
        PhoneNumber phone,
        String blindIndex,
        UUID verificationCodeId,
        ClientInfo client,
        Instant now) {
      sequence.add("applyPhoneBinding");
      if (throwOnApply != null) {
        throw throwOnApply;
      }
      return new UserResponse(userId, "yi", "昵称", false, now, phone.value(), now, false);
    }

    @Override
    public UserResponse applyWechatBinding(
        UUID userId, String openid, ClientInfo client, Instant now) {
      sequence.add("applyWechatBinding");
      if (throwOnApplyWechat != null) {
        throw throwOnApplyWechat;
      }
      if (throwWechatAlreadyBound) {
        throw new WechatAlreadyBoundException();
      }
      return new UserResponse(userId, "jia", "昵称", false, now, null, null, true);
    }

    @Override
    public UserResponse removePhoneBinding(UUID userId, ClientInfo client, Instant now) {
      removePhoneBindingCalls++;
      sequence.add("removePhoneBinding");
      return new UserResponse(userId, "yi", "昵称", false, now, null, null, false);
    }

    @Override
    public UserResponse removeWechatBinding(UUID userId, ClientInfo client, Instant now) {
      sequence.add("removeWechatBinding");
      return new UserResponse(userId, "jia", "昵称", false, now, null, null, false);
    }
  }

  /** 微信网关的替身：记下 {@code authorizationUrl} 收到的 state（拼法由 BND-U05/U06 钉），换 openid 回一个固定的派生值。 */
  private static final class StubWechatGateway implements WechatGateway {

    private final List<String> states = new ArrayList<>();

    @Override
    public String authorizationUrl(String state) {
      states.add(state);
      return "授权地址:" + state;
    }

    @Override
    public Optional<String> exchangeOpenid(String code) {
      return Optional.of("openid-" + code);
    }
  }

  /** 微信授权状态仓储的替身：按聚合的散列找行，消费按真实语义返回受影响行数（可用例的开关改写返回值）。 */
  private static final class StubWechatAuthStateRepository implements WechatAuthStateRepository {

    private final Map<UUID, WechatAuthState> rows = new HashMap<>();

    /** 打开之后 {@code consumeIfUsable} 固定回 0：模拟并发回调的第二个拿 0 行（修复轮的分支用例）。 */
    private boolean consumeReturnsZero;

    @Override
    public WechatAuthState save(WechatAuthState state) {
      rows.put(state.getId(), state);
      return state;
    }

    @Override
    public Optional<WechatAuthState> findByStateHash(byte[] stateHash) {
      return rows.values().stream()
          .filter(row -> Arrays.equals(row.getStateHash(), stateHash))
          .findFirst();
    }

    @Override
    public int consumeIfUsable(UUID id, Instant now) {
      if (consumeReturnsZero) {
        return 0;
      }
      WechatAuthState row = rows.get(id);
      if (row != null && row.isUsableAt(now)) {
        row.consume(now);
        return 1;
      }
      return 0;
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
      return 0;
    }
  }

  /** 审计的替身：往共用的次序表里写一条，钉住“先审计、再抛”的次序（BND-U04）。 */
  private static final class RecordingAuditLogService extends AuditLogService {

    private final List<String> sequence;

    RecordingAuditLogService(List<String> sequence) {
      super(null, null, null, null);
      this.sequence = sequence;
    }

    @Override
    public void recordPhoneUnbound(
        UUID userId, String maskedPhone, AuditResult result, ClientInfo client, Instant now) {
      sequence.add("audit:PHONE_UNBOUND:" + result + ":" + maskedPhone);
    }

    @Override
    public void recordWechatUnbound(
        UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
      sequence.add("audit:WECHAT_UNBOUND:" + result + ":" + username);
    }
  }
}
