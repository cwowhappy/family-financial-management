package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetSubmitRequest;
import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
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
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordEqualsUsernameException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordWeakException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDailyLimitReachedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsSendFailedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsTooFrequentException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeInvalidException;
import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.account.infrastructure.JacksonAuditDetailSerializer;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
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
 * 找回密码的编排（发码、提交重置）和运维命令重置密码（FS-ACC-01 找回密码）。用例是 RST-U01、RST-U02 和 ACC-U20，见
 * test-cases/找回密码.md、test-cases/账号安全.md。
 *
 * <p>发码和提交的编排不加事务（设计 1.5 节）：验证码的散列、短信的发送和新口令的 Argon2 散列在事务外做完（代码规范 3.8 第 4 条）， 事务的边界在 {@code
 * UserService} 的落库方法上——编排层和事务边界都是真的，只把仓储、网关和审计仓储换成替身， “原子消费 + 改密码 + 撤会话 + 审计”因此在替身上可见，
 * 次序用编排与替身共用的一张调用次序表钉住（RST-U02）。 口令规则用真的 {@code PasswordPolicyDomainService}——它只读类路径上的弱口令清单，不起容器。
 */
class PasswordResetServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  /** 临时密码允许的字符：字母去掉 O、l、I，数字去掉 0、1（设计 5.2 节）。 */
  private static final String TEMP_PASSWORD_PATTERN = "[A-HJ-NP-Za-km-z2-9]{16}";

  private static final ClientInfo CLIENT = new ClientInfo("192.0.2.1", "测试的客户端");

  /** 编排、散列、验证码仓储、会话与审计替身共用的调用次序表（RST-U02 的次序断言用它）。 */
  private List<String> sequence;

  private StubUserRepository users;

  private StubVerificationCodeRepository codes;

  private StubSmsGateway smsGateway;

  private CountingPasswordHashGateway hashGateway;

  private RecordingSessionService sessionService;

  private RecordingAuditLogRepository auditLogs;

  private UserService userService;

  private PasswordResetService service;

  /** 要重置的用户。 */
  private User user;

  /** 同库里的另一个用户：重置只针对前者。 */
  private User otherUser;

  /** 乙：绑定了 13900000001 的用户（RST-U01、RST-U02 的已绑定分支用它）。 */
  private User yi;

  @BeforeEach
  void setUp() {
    sequence = new ArrayList<>();
    users = new StubUserRepository(sequence);
    codes = new StubVerificationCodeRepository(sequence);
    smsGateway = new StubSmsGateway(sequence);
    hashGateway = new CountingPasswordHashGateway(sequence);
    sessionService = new RecordingSessionService(sequence);
    auditLogs = new RecordingAuditLogRepository(sequence);
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    UuidV7Generator idGenerator = new UuidV7Generator(clock);
    // 编排层和事务边界都是真的：撤销会话、审计、原子消费的行为才会在替身上可见
    userService =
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
            codes,
            null);
    service =
        new PasswordResetService(
            hashGateway,
            users,
            userService,
            codes,
            smsGateway,
            new AuditLogService(
                auditLogs,
                idGenerator,
                new RetentionProperties(365, 7, 1),
                new JacksonAuditDetailSerializer(new ObjectMapper())),
            new PasswordPolicyDomainService(),
            idGenerator,
            clock);
    user = User.register(UUID.randomUUID(), Username.of("zhangsan"), "旧的散列值", null, T0);
    users.put(user);
    otherUser = User.register(UUID.randomUUID(), Username.of("lisi"), "旧的散列值", null, T0);
    users.put(otherUser);
    yi = User.register(UUID.randomUUID(), Username.of("yiyi"), "旧的散列值", null, T0);
    yi.bindPhone(PhoneNumber.of("13900000001"), "盲索引-0001", T0);
    users.put(yi);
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

  @Test
  @DisplayName("发码：用户名不存在、格式不合法、没绑定三种情形同一形状 phoneMasked = null，不发短信、不写验证码行、不记审计（RST-U01）")
  void sendResetCodeThreeMissingBranchesShareTheSameNullShape() {
    // RST-U01（需求第 26、27 条；决策 02；设计 1.5 节第 1 步）：不让未登录的人试出哪些用户名存在。
    // 如果实现错了会红：三个分支有一个走了配额核对或落库，次序表和仓储里就会出现对应的痕迹
    for (String username : List.of("nobody123", "ab", "zhangsan")) {
      sequence.clear();

      PasswordResetCodeResponse response =
          service.sendResetCode(new PasswordResetCodeRequest(username), CLIENT);

      assertThat(response.phoneMasked()).as("用户名「%s」的三种情形同一形状（需求第 27 条）", username).isNull();
      // 不发短信、不写验证码行、不记审计，连配额核对都没有走到：次序表里只有查用户（zhangsan 那一行）
      assertThat(sequence)
          .doesNotContain("countSentByPhoneSince", "countSentByUserSince", "save", "send");
    }

    assertThat(smsGateway.sentCodes).isEmpty();
    assertThat(codes.rows).isEmpty();
    assertThat(auditLogs.saved).isEmpty();
  }

  @Test
  @DisplayName("发码（已绑定）：配额核对 → 生成落库（RESET_PASSWORD）→ 提交后发送，响应是掩码（RST-U01）")
  void sendResetCodeForBoundUserChecksQuotaIssuesThenSendsAfterCommit() {
    // RST-U01（需求第 26、29 条；设计 1.5 节第 2 到 5 步）：次序表钉“配额核对 → 落库 → 提交后发送”——
    // 如果实现错了会红：发送在落库之前（出网进了事务）、或者跳过配额直接发，次序表都不是这一串
    PasswordResetCodeResponse response =
        service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);

    assertThat(response.phoneMasked()).as("响应是 PhoneNumber.masked() 的掩码").isEqualTo("139****0001");
    // 查用户、配额三道核对在前（60 秒 → 每号每天 → 每用户每天），落库在发送之前（出网不在事务里，设计 1.5 节第 3、4 步）
    assertThat(sequence)
        .containsExactly(
            "findByUsername",
            "countSentByPhoneSince",
            "countSentByPhoneSince",
            "countSentByUserSince",
            "save",
            "send");
    // 写出的行：用途 RESET_PASSWORD、盲索引取聚合里绑定时算好的那份、盐 16 字节、码 6 位数字
    assertThat(codes.rows).hasSize(1);
    VerificationCode issued = codes.rows.get(0);
    assertThat(issued.getPurpose()).isEqualTo(VerificationCodePurpose.RESET_PASSWORD);
    assertThat(issued.getPhoneBlindIndex())
        .isEqualTo(yi.getPhoneBlindIndex())
        .isEqualTo("盲索引-0001");
    assertThat(issued.getUserId()).isEqualTo(yi.getId());
    assertThat(issued.getCodeSalt()).hasSize(16);
    assertThat(issued.getExpiresAt()).isEqualTo(T0.plus(VerificationCode.VALIDITY));
    assertThat(smsGateway.sentCodes.get(0)).matches("\\d{6}");
  }

  @Test
  @DisplayName("提交重置：口令规则 → 查用户 → 验证码校验 → 事务外散列 → 事务里消费 + 改密码 + 撤会话 + 审计成功（RST-U02）")
  void resetPasswordHappyPathFollowsTheDocumentedOrder() {
    // RST-U02（需求第 30、31 条；补充说明第 9 条；决策 02；设计 1.5 节）：次序表钉全链路。
    // 如果实现错了会红：散列进了落库事务、或者审计与撤销次序颠倒，次序表都不是这一串
    service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);
    String code = smsGateway.sentCodes.get(0);
    sequence.clear();

    service.resetPassword(new PasswordResetSubmitRequest("yiyi", code, "Reset-Passw0rd!"), CLIENT);

    // 口令规则在最前（真的 PasswordPolicyDomainService 没抛，走到查用户）；
    // 查用户 → 取可用的验证码行 → Argon2 散列（事务外）→ 事务里：findById、原子消费、保存、撤会话、审计
    assertThat(sequence)
        .containsExactly(
            "findByUsername",
            "findLatestUsable",
            "hash",
            "findById",
            "consume",
            "save",
            "revokeAll",
            "audit:PASSWORD_RESET_BY_SMS:SUCCESS:yiyi");
    // 改密码：散列值换成新的，“必须先改密码”清掉
    User saved = users.byId.get(yi.getId());
    assertThat(saved.getPasswordHash()).isEqualTo(hashGateway.encodedOf("Reset-Passw0rd!"));
    assertThat(saved.isPasswordChangeRequired()).isFalse();
    // 撤销全部会话：这个用户、在 T0
    assertThat(sessionService.revokeAllCalls).hasSize(1);
    assertThat(sessionService.revokeAllCalls.get(0).userId()).isEqualTo(yi.getId());
    assertThat(sessionService.revokeAllCalls.get(0).at()).isEqualTo(T0);
    // 审计一行 SUCCESS、对象是用户名
    assertThat(auditLogs.saved).hasSize(1);
    AuditLog audit = auditLogs.saved.get(0);
    assertThat(audit.getAction()).isEqualTo(AuditAction.PASSWORD_RESET_BY_SMS);
    assertThat(audit.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(audit.getUserId()).isEqualTo(yi.getId());
    assertThat(audit.getTarget()).isEqualTo("yiyi");
  }

  @Test
  @DisplayName("提交重置：弱口令、与用户名同名、太短都在查用户之前抛，验证码不动、不记审计（RST-U02）")
  void resetPasswordRejectsBadPasswordsBeforeUserLookup() {
    // RST-U02（需求第 30 条；决策 02；设计 1.5 节第 1 步）：存在与不存在的用户名对弱口令一视同仁。
    // 如果实现错了会红：先查用户再验口令的话，case 抛完之后紧跟着的次序表断言里会出现 findByUsername——
    // 每个 case 的证据都留在这个 case 里（修复轮 B 路重要 1：断言挪进循环）
    record Case(String username, String password, Class<? extends Exception> expected) {}
    List<Case> cases =
        List.of(
            new Case("nobody123", "12345678", PasswordWeakException.class),
            new Case("yiyi", "12345678", PasswordWeakException.class),
            // 长度先过（zhangsan 是 8 个字符），再在“与用户名相同”上拦（规则的次序见 PasswordPolicyDomainService）
            new Case("zhangsan", "zhangsan", PasswordEqualsUsernameException.class),
            new Case("yiyi", "1234567", DomainException.class));
    for (Case c : cases) {
      sequence.clear();
      auditLogs.saved.clear();

      assertThatThrownBy(() ->
              service.resetPassword(
                  new PasswordResetSubmitRequest(c.username(), "000001", c.password()), CLIENT))
          .as("用户名「%s」口令长度 %s", c.username(), c.password().length())
          .isInstanceOf(c.expected());

      // 口令规则在查用户之前抛：这个 case 的次序表是空的、也没有审计——
      // （口令规则的错误发生在任何账号相关信息之前，控制者裁决：不记审计）
      assertThat(sequence).as("用户名「%s」的次序表", c.username()).isEmpty();
      assertThat(auditLogs.saved).as("用户名「%s」的审计", c.username()).isEmpty();
    }

    assertThat(codes.rows).as("验证码没有被动过").isEmpty();
    assertThat(hashGateway.hashCalls).isZero();

    // “7 个字符”那一行的精度（A 路轻微 1）：不满足长度规则的是 VALIDATION_FAILED，明细恰好一条 password/SIZE——
    // 明细字段是 PasswordPolicyDomainService 里写死的 password、不是请求字段 newPassword，把“8 到 64 个码点”在找回路径钉住
    Throwable tooShort =
        assertThatThrownBy(() ->
                service.resetPassword(
                    new PasswordResetSubmitRequest("yiyi", "000001", "1234567"), CLIENT))
            .isInstanceOf(DomainException.class)
            .actual();
    assertThat(((DomainException) tooShort).getErrorCode())
        .isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
    assertThat(((DomainException) tooShort).getDetails()).as("明细恰好一条 password/SIZE").hasSize(1);
    assertThat(((DomainException) tooShort).getDetails().get(0).field()).isEqualTo("password");
    assertThat(((DomainException) tooShort).getDetails().get(0).code()).isEqualTo("SIZE");
  }

  @Test
  @DisplayName("提交重置（用户名不存在）：不查验证码行，审计 FAILURE 的 userId 是 null、对象是输入的用户名，抛 INVALID（RST-U02）")
  void resetPasswordUnknownUsernameAuditsFailureWithNullUserId() {
    // 补充说明第 4 条的钉子（RST-I11 的乙由集成钉）：用户不存在时验证码校验失败也记一条，
    // userId 传 null（audit_logs.user_id 可空，登录失败的审计就是这么记的）、target 是输入的用户名。
    // 如果实现错了会红：提前返回的话没有审计行；去查了验证码行的话次序表里出现 findLatestUsable
    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("nobody123", "000001", "Test-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);

    assertThat(sequence).doesNotContain("findLatestUsable", "hash");
    assertThat(auditLogs.saved).hasSize(1);
    AuditLog audit = auditLogs.saved.get(0);
    assertThat(audit.getAction()).isEqualTo(AuditAction.PASSWORD_RESET_BY_SMS);
    assertThat(audit.getResult()).isEqualTo(AuditResult.FAILURE);
    assertThat(audit.getUserId()).as("不存在的用户名没有 userId 可记").isNull();
    assertThat(audit.getTarget()).isEqualTo("nobody123");
  }

  @Test
  @DisplayName("提交重置（验证码错）：记失败次数、记审计 FAILURE、再抛 INVALID，Argon2 没有被调（RST-U02）")
  void resetPasswordWrongCodeCountsAndAuditsBeforeThrowing() {
    // RST-U02 的校验一半（RST-I11 在集成钉）：错码走“失败一次”——计数独立提交（设计 1.6 节），
    // 审计在抛之前（照 PasswordService.change 的“先记审计再抛”），散列在失败路径上不发生。
    // 如果实现错了会红：先抛后审计的话次序表以 recordFailedAttempt 结尾（audit 条目缺失）；散列提前的话 hashCalls 不为零
    service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);
    sequence.clear();

    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("yiyi", "000000", "Reset-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);

    assertThat(sequence)
        .containsExactly(
            "findByUsername",
            "findLatestUsable",
            "recordFailedAttempt",
            "audit:PASSWORD_RESET_BY_SMS:FAILURE:yiyi");
    assertThat(codes.rows.get(0).getAttemptCount()).isEqualTo(1);
    assertThat(hashGateway.hashCalls).as("失败的提交不做 Argon2 散列").isZero();
  }

  @Test
  @DisplayName("发码的配额三道核对：60 秒内再发 TOO_FREQUENT、每号每天、每用户每天用满 DAILY_LIMIT（设计 1.5 节第 2 步）")
  void sendResetCodeQuotasAreCheckedInOrder() {
    // 第一道：60 秒窗口——发一条之后不拨时钟再发，第二发在第一道上拦住
    service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);
    sequence.clear();
    assertThatThrownBy(() -> service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT))
        .isInstanceOf(SmsTooFrequentException.class);
    assertThat(sequence)
        .as("60 秒这一道拦住了，后面的核对与落库没有走到")
        .containsExactly("findByUsername", "countSentByPhoneSince");

    // 第二道：每号每天 10 条——时钟拨过窗口，往同一个盲索引塞满当天的 10 行（都早于窗口起点），第 11 条被每日这道拦住
    Clock later = Clock.fixed(T0.plusSeconds(61), ZoneOffset.UTC);
    PasswordResetService afterWindow =
        new PasswordResetService(
            hashGateway,
            users,
            userService,
            codes,
            smsGateway,
            auditLogService(),
            new PasswordPolicyDomainService(),
            new UuidV7Generator(later),
            later);
    for (int i = 0; i < 10; i++) {
      codes.rows.add(
          VerificationCode.issue(
              UUID.randomUUID(),
              yi.getId(),
              VerificationCodePurpose.BIND_PHONE,
              "盲索引-0001",
              new byte[16],
              new byte[16],
              T0));
    }
    sequence.clear();
    assertThatThrownBy(
            () -> afterWindow.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT))
        .isInstanceOf(SmsDailyLimitReachedException.class);

    // 第三道：每用户每天 10 条换号码也算——10 行换个盲索引（每号这道放行），第 11 条被按用户这道拦住
    codes.rows.clear();
    codes.rows.add(
        VerificationCode.issue(
            UUID.randomUUID(),
            yi.getId(),
            VerificationCodePurpose.RESET_PASSWORD,
            "盲索引-0001",
            new byte[16],
            new byte[16],
            T0));
    for (int i = 0; i < 10; i++) {
      codes.rows.add(
          VerificationCode.issue(
              UUID.randomUUID(),
              yi.getId(),
              VerificationCodePurpose.BIND_PHONE,
              "盲索引-别的号",
              new byte[16],
              new byte[16],
              T0));
    }
    sequence.clear();
    assertThatThrownBy(
            () -> afterWindow.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT))
        .isInstanceOf(SmsDailyLimitReachedException.class);
    assertThat(sequence)
        .as("前两道都放行，拦在按用户这道")
        .containsExactly(
            "findByUsername",
            "countSentByPhoneSince",
            "countSentByPhoneSince",
            "countSentByUserSince");
  }

  @Test
  @DisplayName("提交重置（用户名格式不合法 / 没绑定）：不查验证码行、统一 INVALID，审计的对象是输入的用户名（RST-U02）")
  void resetPasswordInvalidUsernameAndUnboundUserShareTheSameShape() {
    // 格式不合法按“用户不存在”走（RST-I02 的提交一半在单元侧的钉子）：不查行、审计 userId 传 null
    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("ab", "000001", "Test-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);
    AuditLog invalid = auditLogs.saved.get(0);
    assertThat(invalid.getResult()).isEqualTo(AuditResult.FAILURE);
    assertThat(invalid.getUserId()).isNull();
    assertThat(invalid.getTarget()).isEqualTo("ab");

    // 没绑定的用户名：查了用户、不查验证码行（聚合上没有手机号就没有盲索引），同一句 INVALID，审计带这个用户的标识
    sequence.clear();
    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("zhangsan", "000001", "Test-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);
    assertThat(sequence).as("没有绑定就没有可查的行").doesNotContain("findLatestUsable");
    AuditLog unbound = auditLogs.saved.get(1);
    assertThat(unbound.getResult()).isEqualTo(AuditResult.FAILURE);
    assertThat(unbound.getUserId()).isEqualTo(user.getId());
    assertThat(unbound.getTarget()).isEqualTo("zhangsan");
  }

  @Test
  @DisplayName("提交重置：消费拿 0 行（验证码刚被别人用掉）抛 INVALID，改密码、撤会话、审计都没有发生（RST-U02）")
  void resetPasswordLosingConsumeThrowsAndChangesNothing() {
    // 落库事务的回滚分支（设计 1.5 节第 5 步）：消费是原子性的关口。
    // 如果实现错了会红：把 0 行当成功继续走的话，密码被改、会话被撤、审计写出——三个断言都会失败
    service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);
    String code = smsGateway.sentCodes.get(0);
    codes.consumeReturnsZero = true;
    sequence.clear();

    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("yiyi", code, "Reset-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);

    assertThat(sequence)
        .containsExactly("findByUsername", "findLatestUsable", "hash", "findById", "consume");
    assertThat(users.byId.get(yi.getId()).getPasswordHash()).as("密码没有变").isEqualTo("旧的散列值");
    assertThat(sessionService.revokeAllCalls).isEmpty();
    assertThat(auditLogs.saved).isEmpty();
  }

  @Test
  @DisplayName("提交重置（已绑定但从没发过码）：可用的行、任何行都没有，统一 INVALID、审计 FAILURE（RST-U02）")
  void resetPasswordWithoutAnyCodeRowIsInvalid() {
    // 补充说明第 3 条的“从没发过”分支：findLatestUsable 和 findLatest 都是空——如果实现错了会红：
    // 把空当成作废报 REVOKED 的话，异常类型断言失败；跳过 findLatest 直接报 INVALID 的话，次序表缺 findLatest
    assertThatThrownBy(() ->
            service.resetPassword(
                new PasswordResetSubmitRequest("yiyi", "000001", "Test-Passw0rd!"), CLIENT))
        .isInstanceOf(VerificationCodeInvalidException.class);

    assertThat(sequence)
        .containsExactly(
            "findByUsername",
            "findLatestUsable",
            "findLatest",
            "audit:PASSWORD_RESET_BY_SMS:FAILURE:yiyi");
    assertThat(hashGateway.hashCalls).isZero();
  }

  @Test
  @DisplayName("发码：替身网关失败删掉刚插的验证码行再抛 SmsSendFailed，不拨时钟立刻重发就成功（设计 1.5 节第 4 步）")
  void sendFailureDeletesTheRowAndRetryIsNotBlocked() {
    // RST-U01 的补偿分支（需求第 10 条；VC-U05 的找回归同型）：发送在落库提交之后，失败删行让用户立刻可重试。
    // 如果实现错了会红：不删行的话仓储里还剩一行，第二次发送撞 60 秒的计数抛 TOO_FREQUENT；不抛 SmsSendFailed 的话异常类型不对
    smsGateway.failNext();
    assertThatThrownBy(() -> service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT))
        .isInstanceOf(SmsSendFailedException.class);

    assertThat(codes.rows).as("刚插的行删掉了").isEmpty();
    assertThat(sequence)
        .containsExactly(
            "findByUsername",
            "countSentByPhoneSince",
            "countSentByPhoneSince",
            "countSentByUserSince",
            "save",
            "send",
            "delete");
    assertThat(auditLogs.saved).as("发码不记审计").isEmpty();

    // 不拨时钟立刻重发：行删掉了、计数为 0，窗口卡不住重试；这一次发送成功
    sequence.clear();
    PasswordResetCodeResponse response =
        service.sendResetCode(new PasswordResetCodeRequest("yiyi"), CLIENT);

    assertThat(response.phoneMasked()).isEqualTo("139****0001");
    assertThat(codes.rows).hasSize(1);
    assertThat(smsGateway.sentCodes.get(0)).matches("\\d{6}");
  }

  /** 给配额用例再建一个审计替身共用的 AuditLogService（审计仓储同一个，写进同一张表）。 */
  private AuditLogService auditLogService() {
    UuidV7Generator idGenerator = new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC));
    return new AuditLogService(
        auditLogs,
        idGenerator,
        new RetentionProperties(365, 7, 1),
        new JacksonAuditDetailSerializer(new ObjectMapper()));
  }

  /** 会数调用次数的散列替身：记下散列过的口令和对应的散列值。 */
  private static final class CountingPasswordHashGateway implements PasswordHashGateway {

    private final List<String> sequence;

    private final Map<String, String> encoded = new HashMap<>();

    private int hashCalls;

    CountingPasswordHashGateway(List<String> sequence) {
      this.sequence = sequence;
    }

    @Override
    public String hash(String raw) {
      hashCalls++;
      sequence.add("hash");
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

  /** 用户仓储的替身：名字和标识各存一份，查询和保存往共用的次序表里写。 */
  static final class StubUserRepository implements UserRepository {

    private final List<String> sequence;

    private final Map<String, User> byUsername = new HashMap<>();

    private final Map<UUID, User> byId = new HashMap<>();

    StubUserRepository(List<String> sequence) {
      this.sequence = sequence;
    }

    void put(User user) {
      byUsername.put(user.getUsername().value(), user);
      byId.put(user.getId(), user);
    }

    @Override
    public User save(User user) {
      sequence.add("save");
      put(user);
      return user;
    }

    @Override
    public Optional<User> findById(UUID id) {
      sequence.add("findById");
      return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<User> findByUsername(Username username) {
      sequence.add("findByUsername");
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

    private final List<String> sequence;

    RecordingSessionService(List<String> sequence) {
      super(null, null, null);
      this.sequence = sequence;
    }

    @Override
    public int revokeAll(UUID userId, Instant now) {
      sequence.add("revokeAll");
      revokeAllCalls.add(new RevokedCall(userId, now));
      return 1;
    }
  }

  /** 审计仓储的替身：只收集保存下来的聚合并往次序表里写一行，填字段的是审计服务的真实实现。 */
  private static final class RecordingAuditLogRepository implements AuditLogRepository {

    private final List<AuditLog> saved = new ArrayList<>();

    private final List<String> sequence;

    RecordingAuditLogRepository(List<String> sequence) {
      this.sequence = sequence;
    }

    @Override
    public AuditLog save(AuditLog log) {
      sequence.add("audit:" + log.getAction() + ":" + log.getResult() + ":" + log.getTarget());
      saved.add(log);
      return log;
    }

    @Override
    public int deleteCreatedBefore(Instant threshold) {
      throw new UnsupportedOperationException("重置密码用不到清理");
    }
  }

  /** 短信网关的替身：按用例的开关抛发送失败，其余记下发出的码（绑定路径的同款补偿由 VC-U05 钉）。 */
  private static final class StubSmsGateway implements SmsGateway {

    private boolean failNext;

    private final List<String> sentCodes = new ArrayList<>();

    private final List<String> sequence;

    StubSmsGateway(List<String> sequence) {
      this.sequence = sequence;
    }

    void failNext() {
      this.failNext = true;
    }

    @Override
    public void send(PhoneNumber to, String code) {
      sequence.add("send");
      if (failNext) {
        failNext = false;
        throw new SmsDeliveryException();
      }
      sentCodes.add(code);
    }
  }

  /**
   * 验证码仓储的替身：按真实实现的语义做查询、计数、失败计数和消费（消费过的行记在一个集合里——聚合没有“消费”的修改方法， 真实的消费由仓储的单条 {@code UPDATE}
   * 完成），查询和写入往共用的次序表里写。
   */
  private static final class StubVerificationCodeRepository implements VerificationCodeRepository {

    private final List<VerificationCode> rows = new ArrayList<>();

    private final java.util.Set<UUID> consumedIds = new java.util.HashSet<>();

    /** 打开之后 {@code consumeIfUsable} 固定回 0：模拟验证码刚被别人消费掉（落库事务的回滚分支）。 */
    private boolean consumeReturnsZero;

    private final List<String> sequence;

    StubVerificationCodeRepository(List<String> sequence) {
      this.sequence = sequence;
    }

    @Override
    public VerificationCode save(VerificationCode code) {
      sequence.add("save");
      rows.add(code);
      return code;
    }

    @Override
    public Optional<VerificationCode> findLatestUsable(
        String phoneBlindIndex, VerificationCodePurpose purpose, Instant now) {
      sequence.add("findLatestUsable");
      // 按 createdAt 倒序的第一条就是最近一条：替身里的行按发出次序追加，倒着找
      for (int i = rows.size() - 1; i >= 0; i--) {
        VerificationCode code = rows.get(i);
        if (code.getPhoneBlindIndex().equals(phoneBlindIndex)
            && code.getPurpose() == purpose
            && !consumedIds.contains(code.getId())
            && code.isUsableAt(now)) {
          return Optional.of(code);
        }
      }
      return Optional.empty();
    }

    @Override
    public Optional<VerificationCode> findLatest(
        String phoneBlindIndex, VerificationCodePurpose purpose) {
      sequence.add("findLatest");
      for (int i = rows.size() - 1; i >= 0; i--) {
        VerificationCode code = rows.get(i);
        if (code.getPhoneBlindIndex().equals(phoneBlindIndex) && code.getPurpose() == purpose) {
          return Optional.of(code);
        }
      }
      return Optional.empty();
    }

    @Override
    public int consumeIfUsable(UUID id, Instant now) {
      sequence.add("consume");
      if (consumeReturnsZero) {
        return 0;
      }
      VerificationCode code = findById(id);
      if (code != null && code.isUsableAt(now)) {
        consumedIds.add(id);
        return 1;
      }
      return 0;
    }

    @Override
    public int recordFailedAttempt(UUID id, Instant now) {
      sequence.add("recordFailedAttempt");
      VerificationCode code = findById(id);
      if (code == null || code.getConsumedAt() != null) {
        return 0;
      }
      code.recordFailedAttempt(now);
      return 1;
    }

    @Override
    public int countSentByPhoneSince(String phoneBlindIndex, Instant since) {
      sequence.add("countSentByPhoneSince");
      // 计数按真实语义只数 since 之后发出的行（含边界）——配额用例靠它分清 60 秒窗口和每日两道
      return (int)
          rows.stream()
              .filter(code ->
                  code.getPhoneBlindIndex().equals(phoneBlindIndex)
                      && !code.getCreatedAt().isBefore(since))
              .count();
    }

    @Override
    public int countSentByUserSince(UUID userId, Instant since) {
      sequence.add("countSentByUserSince");
      return (int)
          rows.stream()
              .filter(
                  code -> code.getUserId().equals(userId) && !code.getCreatedAt().isBefore(since))
              .count();
    }

    @Override
    public void deleteById(UUID id) {
      sequence.add("delete");
      rows.removeIf(code -> code.getId().equals(id));
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
      return 0;
    }

    private VerificationCode findById(UUID id) {
      return rows.stream().filter(code -> code.getId().equals(id)).findFirst().orElse(null);
    }
  }
}
