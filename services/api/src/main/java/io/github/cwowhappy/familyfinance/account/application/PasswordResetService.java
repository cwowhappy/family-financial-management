package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetSubmitRequest;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDailyLimitReachedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsSendFailedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsTooFrequentException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeInvalidException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeRevokedException;
import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 找回密码的编排（发验证码、提交重置，F-006 设计 1.5 节）和运维命令重置密码（FS-ACC-01 找回密码第 11 步，决策 07）。
 *
 * <p>编排服务不加事务（全局约束的分层一节）：验证码的散列、短信的发送和新口令的 Argon2 散列在事务外面做完（代码规范 3.8 第 4 条）， 事务的边界在 {@link
 * UserService} 的落库方法上——运维重置在 {@code applyOperatorReset}、找回归在 {@code applySmsPasswordReset}，
 * 删验证码行的补偿在 {@code deleteVerificationCode}，各自独立提交。
 *
 * <p>运维重置返回的临时密码明文只给运维命令打印（决策 07），不写日志、不落库。
 */
@Service
public class PasswordResetService {

  private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

  /** 生成临时密码和验证码用的随机数：{@code nextInt}/{@code nextBytes} 线程安全，整个应用共用一个。 */
  private final SecureRandom random = new SecureRandom();

  private final TempPasswordGenerator tempPasswords = new TempPasswordGenerator();

  private final PasswordHashGateway passwordHash;

  private final UserRepository users;

  private final UserService userService;

  private final VerificationCodeRepository verificationCodes;

  private final SmsGateway smsGateway;

  private final AuditLogService auditLogs;

  private final PasswordPolicyDomainService passwordPolicy;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  PasswordResetService(
      PasswordHashGateway passwordHash,
      UserRepository users,
      UserService userService,
      VerificationCodeRepository verificationCodes,
      SmsGateway smsGateway,
      AuditLogService auditLogs,
      PasswordPolicyDomainService passwordPolicy,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.passwordHash = passwordHash;
    this.users = users;
    this.userService = userService;
    this.verificationCodes = verificationCodes;
    this.smsGateway = smsGateway;
    this.auditLogs = auditLogs;
    this.passwordPolicy = passwordPolicy;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 重置用户的密码：找到用户，生成并散列临时密码，交给 {@link UserService#applyOperatorReset} 落库。
   *
   * <p>用户名不存在或格式不合法时抛 {@link IllegalArgumentException}，说明由运维命令的入口打到标准错误（ACC-I53）。
   *
   * @param username 运维命令参数里的用户名，不区分大小写
   * @return 临时密码的明文，只给运维命令打印
   */
  public String reset(String username) {
    Username normalized = Username.of(username);
    User user =
        users
            .findByUsername(normalized)
            .orElseThrow(() -> new IllegalArgumentException("用户不存在：" + username));
    String tempPassword = tempPasswords.generate(random);
    String tempPasswordHash = passwordHash.hash(tempPassword);
    userService.applyOperatorReset(user.getId(), tempPasswordHash, Instant.now(clock));
    return tempPassword;
  }

  /**
   * 发找回验证码（FS-ACC-01 处理逻辑第 10 步的更正口径；需求第 26、27 条；F-006 设计 1.5、2.1 节）。
   *
   * <p>防枚举（决策 02）：用户名格式不合法、不存在或没绑定手机号三种情形走同一条路——响应 {@code phoneMasked = null}， 不发短信、不写验证码行、也不记审计（设计
   * 5.5 节：审计只落在提交接口的成功与失败上），不让未登录的人试出哪些用户名存在。 已绑定的账号核对配额（照 {@code
   * AccountSecurityService.sendPhoneCode}：60 秒窗口 → 每号每天 → 每用户每天）→ 生成 6 位码、按行里的算法散列 → 落库（事务边界在
   * {@code UserService.issueVerificationCode}）→ 提交后发送。发送失败删掉刚插的行再抛 {@link
   * SmsSendFailedException}，让用户立刻可重试、不被 60 秒的间隔卡住（需求第 10 条）。
   *
   * <p>验证码只发到账号绑定的号码：请求体里没有号码，盲索引取聚合里绑定时算好的那份（与现算恒等，ENC-D01 钉过）。
   *
   * @param request 要找回的用户名（接口层已做过必填校验和 trim）
   * @param client 发起请求的客户端（发码不记审计，参数是接口形状的一部分）
   * @return 掩码号码；三种缺失情形是 null（正常分支，200）
   */
  public PasswordResetCodeResponse sendResetCode(
      PasswordResetCodeRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    Username normalized;
    try {
      normalized = Username.of(request.username());
    } catch (IllegalArgumentException e) {
      // 格式不合法与“不存在”同一响应（需求第 27 条，RST-I02）
      return new PasswordResetCodeResponse(null);
    }
    User user = users.findByUsername(normalized).orElse(null);
    if (user == null || user.getPhone() == null) {
      return new PasswordResetCodeResponse(null);
    }
    checkQuotas(user.getId(), user.getPhoneBlindIndex(), now);
    String code = String.format("%06d", random.nextInt(1_000_000));
    byte[] salt = new byte[16];
    random.nextBytes(salt);
    VerificationCode issued =
        VerificationCode.issue(
            idGenerator.next(),
            user.getId(),
            VerificationCodePurpose.RESET_PASSWORD,
            user.getPhoneBlindIndex(),
            salt,
            hmac(salt, code),
            now);
    userService.issueVerificationCode(issued);
    try {
      // 出网在事务之外（代码规范 3.8 第 4 条）：落库已经提交，发送失败删行补偿（设计 1.5 节第 4 步）
      smsGateway.send(user.getPhone(), code);
    } catch (SmsDeliveryException e) {
      userService.deleteVerificationCode(issued.getId());
      throw new SmsSendFailedException();
    }
    // 日志里只有掩码（PhoneNumber.toString，需求第 37 条）；验证码的值不进日志
    log.info("已向 {} 发出找回密码的验证码", user.getPhone());
    return new PasswordResetCodeResponse(user.getPhone().masked());
  }

  /**
   * 提交重置密码（FS-ACC-01 处理逻辑第 11 步；需求第 30、31 条；F-006 设计 1.5、2.1 节）。
   *
   * <p>次序（设计 1.5 节，决策 02）：新口令先过 {@code PasswordPolicyDomainService.validate}——“不能和用户名相同”那条用请求里的
   * {@code username}，存在与不存在的用户名对弱口令一视同仁（不给未登录的人留下枚举用户名的通道）；此时验证码未消费、不作废（需求第 30
   * 条），也不记审计——错误发生在查用户之前、没有任何账号相关的信息（控制者对设计 5.5 节的裁决）。 用户名不存在、格式不合法或没绑定：不查验证码行，照常走到验证码校验这一步、统一
   * {@code ACC_VERIFICATION_CODE_INVALID}，失败记一条审计（{@code userId} 传 null、对象是输入的用户名，RST-I11）。
   * 没有可用的验证码行分两种（设计 1.5 节的执行期澄清）：次数到上限的“输错作废”报 REVOKED，其余（过期、成功后消费掉、从没发过）报 INVALID。 散列在新口令的 Argon2
   * 上、事务之外；落库事务 {@code UserService.applySmsPasswordReset} 只装“原子消费 + 改密码 + 撤会话 + 审计成功”，不自动登录、不发
   * Cookie（需求第 31 条）。
   *
   * @param request 用户名、收到的验证码和新口令（接口层已做过必填校验、trim 和宽松上限）
   * @param client 发起请求的客户端
   */
  public void resetPassword(PasswordResetSubmitRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    // 口令规则最先（RST-I07）：弱口令、与用户名同名、长度不合都在查用户之前抛
    passwordPolicy.validate(request.newPassword(), request.username());
    Username normalized;
    try {
      normalized = Username.of(request.username());
    } catch (IllegalArgumentException e) {
      // 格式不合法按“用户不存在”走（RST-I02 的提交一半）
      normalized = null;
    }
    User user = normalized == null ? null : users.findByUsername(normalized).orElse(null);
    if (user == null || user.getPhone() == null) {
      // 用户不存在或没绑定：不查行、与验证码错误统一同一句（设计 1.5 节第 2 步）。
      // 失败的审计对象是输入的用户名；userId 有就传、没有传 null（补充说明第 4 条的口径，照登录失败的记法）
      auditLogs.recordPasswordResetBySms(
          user == null ? null : user.getId(), request.username(), AuditResult.FAILURE, client, now);
      throw new VerificationCodeInvalidException();
    }
    VerificationCode issued =
        verificationCodes
            .findLatestUsable(
                user.getPhoneBlindIndex(), VerificationCodePurpose.RESET_PASSWORD, now)
            .orElse(null);
    if (issued == null) {
      // 没有可用的行：次数到上限的是“输错作废”（RST-I08 的②），过期、重放、从没发过与验证码错误统一（RST-I08 的③④）
      VerificationCode latest =
          verificationCodes
              .findLatest(user.getPhoneBlindIndex(), VerificationCodePurpose.RESET_PASSWORD)
              .orElse(null);
      if (latest != null && latest.getAttemptCount() >= VerificationCode.MAX_ATTEMPTS) {
        auditLogs.recordPasswordResetBySms(
            user.getId(), request.username(), AuditResult.FAILURE, client, now);
        throw new VerificationCodeRevokedException();
      }
      auditLogs.recordPasswordResetBySms(
          user.getId(), request.username(), AuditResult.FAILURE, client, now);
      throw new VerificationCodeInvalidException();
    }
    if (!issued.matches(hmac(issued.getCodeSalt(), request.code()))) {
      // 失败计数独立提交（设计 1.6 节）：输错的计数不随落库事务回滚；第 5 次也是 INVALID——作废发生在这次计数里（RST-I08 的①）
      verificationCodes.recordFailedAttempt(issued.getId(), now);
      auditLogs.recordPasswordResetBySms(
          user.getId(), request.username(), AuditResult.FAILURE, client, now);
      throw new VerificationCodeInvalidException();
    }
    // Argon2 在事务之外（设计 1.5 节第 4 步）：口令的散列要几十毫秒，不占着落库事务
    String newPasswordHash = passwordHash.hash(request.newPassword());
    userService.applySmsPasswordReset(
        user.getId(), newPasswordHash, issued.getId(), request.username(), client, now);
  }

  /**
   * 配额的三道核对（FS-ACC-01 异常第 7 条、需求第 7 条；设计 1.5 节第 2 步）：60 秒 → 每号每天 → 每用户每天。 与 {@code
   * AccountSecurityService} 的发码共用同一套规则和计数（找回归码和绑定码按同一个盲索引、同一张表数）； 设计把两条流程放在两个服务里、没有抽公共组件，照设计落。
   */
  private void checkQuotas(UUID userId, String blindIndex, Instant now) {
    // 60 秒的窗口左闭右开（VC-I02）：计数查询按“含”的边界，起点挪后一微秒让恰好 60 秒前发的那条不再计入
    Instant windowStart = now.minus(VerificationCode.SEND_INTERVAL).plusNanos(1_000);
    if (verificationCodes.countSentByPhoneSince(blindIndex, windowStart) > 0) {
      throw new SmsTooFrequentException();
    }
    Instant dayStart = BusinessDates.today(clock).atStartOfDay(BusinessDates.ZONE).toInstant();
    if (verificationCodes.countSentByPhoneSince(blindIndex, dayStart)
        >= VerificationCode.MAX_PER_PHONE_PER_DAY) {
      throw new SmsDailyLimitReachedException();
    }
    if (verificationCodes.countSentByUserSince(userId, dayStart)
        >= VerificationCode.MAX_PER_USER_PER_DAY) {
      throw new SmsDailyLimitReachedException();
    }
  }

  /**
   * 验证码的散列：HMAC-SHA256(盐, 码)（决策 01）。散列在事务之外算好（照口令散列的先例，聚合只接收结果）； 校验用它重算提交的码的散列，比较由聚合的 {@code
   * matches} 恒定时间完成。 算法与 {@code AccountSecurityService.hmac} 逐字一样——两边写出的散列要能被同一个 {@code matches} 对上
   * （设计把两条流程放在两个服务里、没有抽公共组件，照设计落）。
   */
  private static byte[] hmac(byte[] salt, String code) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(salt, "HmacSHA256"));
      return mac.doFinal(code.getBytes(StandardCharsets.UTF_8));
    } catch (Exception e) {
      throw new IllegalStateException("验证码的散列算不出来", e);
    }
  }
}
