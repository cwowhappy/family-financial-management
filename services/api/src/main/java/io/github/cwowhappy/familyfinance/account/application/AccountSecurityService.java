package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.BindPhoneRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.SendPhoneCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UnbindByPasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneAlreadyBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneNotBoundException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PhoneTakenException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDailyLimitReachedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsSendFailedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsTooFrequentException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeInvalidException;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeRevokedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.WrongCurrentPasswordException;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账号安全的编排（F-006 设计 1.5、1.6 节）：绑定验证码的发送、绑定手机号、解绑手机号， 过期的验证码和授权状态的清理。
 *
 * <p>编排本身不加事务（代码规范 3.8 第 4 条）：验证码的散列、短信的发送是出网的调用， 验证码的校验和失败计数要在落库事务边界之外独立提交——“错 5 次作废”才成立（设计 1.6
 * 节）； 事务的边界在 {@code UserService} 的落库方法上（设计 1.5 节）。清理的两个方法照 {@code AuditLogService.purgeExpired}
 * 的分工：job 只编排，事务在 purge 方法上。
 *
 * <p>用户的标识由 Controller 从认证结果里拆出来传进来；应用服务不碰 {@code SecurityContextHolder} 和 {@code
 * HttpServletRequest}（代码规范 3.8）。
 */
@Service
public class AccountSecurityService {

  private static final Logger log = LoggerFactory.getLogger(AccountSecurityService.class);

  /** 生成验证码用的随机数：{@code nextBytes} 线程安全，整个应用共用一个（照 {@code SessionService.issue} 的用法）。 */
  private final SecureRandom random = new SecureRandom();

  private final VerificationCodeRepository verificationCodes;

  private final RetentionProperties retention;

  private final UserRepository users;

  private final UserService userService;

  private final AuditLogService auditLogs;

  private final SmsGateway smsGateway;

  private final PasswordHashGateway passwordHash;

  private final FieldCipher fieldCipher;

  private final UuidV7Generator idGenerator;

  private final Clock clock;

  public AccountSecurityService(
      VerificationCodeRepository verificationCodes,
      RetentionProperties retention,
      UserRepository users,
      UserService userService,
      AuditLogService auditLogs,
      SmsGateway smsGateway,
      PasswordHashGateway passwordHash,
      FieldCipher fieldCipher,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.verificationCodes = verificationCodes;
    this.retention = retention;
    this.users = users;
    this.userService = userService;
    this.auditLogs = auditLogs;
    this.smsGateway = smsGateway;
    this.passwordHash = passwordHash;
    this.fieldCipher = fieldCipher;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 发绑定验证码（FS-ACC-01 处理逻辑第 6 步；设计 1.5、2.2 节）。
   *
   * <p>次序（设计 1.5 节，绑定的发码照它）：已绑定先拦（不写验证码行）→ 按盲索引查重（号码已被别的账号绑定先拦）→ 核对配额（60 秒 → 每号每天 → 每用户每天）→ 生成 6
   * 位码、算散列 → 落库（事务边界在 {@code UserService.issueVerificationCode}）→ 提交后发送。 发送失败删掉刚插的行再抛 {@link
   * SmsSendFailedException}，让用户立刻可重试、不被 60 秒的间隔卡住（VC-U05、VC-I07）。
   *
   * <p>60 秒的窗口按左闭右开算（VC-I02：恰好 60 秒整的那条不再计入）；计数查询按“含”的边界，
   * 把起点挪后一微秒——应用的时钟截断到微秒，一微秒是精确表示的最小步长。“每天”按上海时间的自然日算（{@code BusinessDates}）。
   *
   * @param userId 发起绑定的用户
   * @param request 要绑定的手机号（接口层已做过格式校验和 trim）
   * @param client 发起请求的客户端
   */
  public void sendPhoneCode(UUID userId, SendPhoneCodeRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    // 会话的过滤器认证过用户存在；真不存在说明数据出了问题，按预料之外的错误处理
    User user =
        users.findById(userId).orElseThrow(() -> new IllegalStateException("会话指向的用户不存在：" + userId));
    if (user.getPhone() != null) {
      // 已绑定先拦（BND-I05）：在查重、配额和写验证码行之前，验证码行不会被写出来
      throw new PhoneAlreadyBoundException();
    }
    PhoneNumber phone = PhoneNumber.of(request.phone());
    String blindIndex = fieldCipher.blindIndex(phone.value());
    if (users.findByPhoneBlindIndex(blindIndex).isPresent()) {
      // 号码已被其它账号绑定（BND-I06）：发送入口就拦，不发短信、不写验证码行
      throw new PhoneTakenException();
    }
    checkQuotas(userId, blindIndex, now);
    String code = String.format("%06d", random.nextInt(1_000_000));
    byte[] salt = new byte[16];
    random.nextBytes(salt);
    VerificationCode issued =
        VerificationCode.issue(
            idGenerator.next(),
            userId,
            VerificationCodePurpose.BIND_PHONE,
            blindIndex,
            salt,
            hmac(salt, code),
            now);
    userService.issueVerificationCode(issued);
    try {
      // 出网在事务之外（代码规范 3.8 第 4 条）：落库已经提交，发送失败删行补偿（设计 1.5 节第 4 步）
      smsGateway.send(phone, code);
    } catch (SmsDeliveryException e) {
      userService.deleteVerificationCode(issued.getId());
      throw new SmsSendFailedException();
    }
    // 日志里只有掩码（PhoneNumber.toString，需求第 37 条）；验证码的值不进日志
    log.info("已向 {} 发出绑定验证码", phone);
  }

  /**
   * 绑定手机号（FS-ACC-01 处理逻辑第 7 步；设计 1.5、1.6、2.2 节）。
   *
   * <p>次序：已绑定先拦（绑定入口也要在消费之前拦，设计 1.7 节的“聚合拦”指规则归属，次序上应用服务先于消费）→ 按盲索引查重（在消费验证码之前，BND-I06）→
   * 取这个号码、这个用途最近一条可用的验证码行（没有就是作废或过期， BND-I11 的第 6 次）→ 校验（散列用恒定时间的比较；不对则 {@code recordFailedAttempt}
   * 独立提交——它自己包事务模板， 不随落库事务回滚——“错 5 次作废”成立的前提）→ 落库事务 {@code UserService.applyPhoneBinding}。
   *
   * <p>落库撞 {@code ux_users_phone_blind_index} 唯一约束的违例从 {@code UserService.applyPhoneBinding}
   * 的提交冒出来，在这里翻译成 {@link PhoneTakenException}（BND-U08 钉住）。
   *
   * @param userId 绑定的用户
   * @param request 要绑定的手机号和收到的验证码
   * @param client 发起请求的客户端
   * @return 绑定之后的用户（“本人”的映射，带完整的号码）
   */
  public UserResponse bindPhone(UUID userId, BindPhoneRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    User user =
        users.findById(userId).orElseThrow(() -> new IllegalStateException("会话指向的用户不存在：" + userId));
    if (user.getPhone() != null) {
      // 聚合也在落库事务里拦这一条（bindPhone 的守卫）；入口先拦是为了不消费验证码（BND-I05）
      throw new PhoneAlreadyBoundException();
    }
    PhoneNumber phone = PhoneNumber.of(request.phone());
    String blindIndex = fieldCipher.blindIndex(phone.value());
    if (users.findByPhoneBlindIndex(blindIndex).isPresent()) {
      throw new PhoneTakenException();
    }
    VerificationCode issued =
        verificationCodes
            .findLatestUsable(blindIndex, VerificationCodePurpose.BIND_PHONE, now)
            .orElseThrow(VerificationCodeRevokedException::new);
    if (!issued.matches(hmac(issued.getCodeSalt(), request.code()))) {
      // 失败计数独立提交（设计 1.6 节）：输错的计数不随落库事务回滚；第 5 次也是 INVALID——作废发生在这次计数里
      verificationCodes.recordFailedAttempt(issued.getId(), now);
      throw new VerificationCodeInvalidException();
    }
    try {
      return userService.applyPhoneBinding(userId, phone, blindIndex, issued.getId(), client, now);
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发绑同一个手机号，恰好一个成功，另一个走到这里（BND-U08）。
      // 已知的取舍（照注册并发的注释口径，先例是 AuthService.register 捕获后抛 UsernameTakenException）：
      // 不在应用层按约束名甄别——那要引用 Hibernate 或驱动的类型，违反分层规则；同一事务里其它写入
      // 若因程序缺陷撞了别的约束，也会被翻成“手机号已被其它账号使用”，但那些插入没有用户可控的输入，
      // 触发只可能是缺陷本身。
      throw new PhoneTakenException();
    }
  }

  /**
   * 解绑手机号（FS-ACC-01 处理逻辑第 9 步；需求第 13 条；设计 1.2.2、1.6 节）。
   *
   * <p>次序：先验当前口令、再查绑定（和 {@code PasswordService.change} 的“先口令”一致；BND-I09 用正确密码、
   * 没绑定，两种次序都过）。口令不对：审计记一条失败（掩码做对象）再抛，照 {@code PasswordService.change} 的写法——校验和审计失败都在落库事务之外独立发生（设计
   * 1.6 节）。没绑定就解绑：抛 {@link PhoneNotBoundException}，审计没有新行（BND-I09）。解绑不动会话（补充说明第 9 条）。
   *
   * @param userId 解绑的用户
   * @param request 当前的口令
   * @param client 发起请求的客户端
   * @return 解绑之后的用户（“本人”的映射，phone 为 null）
   */
  public UserResponse unbindPhone(UUID userId, UnbindByPasswordRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    User user =
        users.findById(userId).orElseThrow(() -> new IllegalStateException("会话指向的用户不存在：" + userId));
    if (!user.matches(request.currentPassword(), passwordHash)) {
      // 审计的对象是掩码；没绑定的账号没有掩码可用，兜底记用户名（照 logout 的“审计的对象不能为空”口径）
      String maskedPhone =
          user.getPhone() != null ? user.getPhone().masked() : user.getUsername().value();
      auditLogs.recordPhoneUnbound(userId, maskedPhone, AuditResult.FAILURE, client, now);
      throw new WrongCurrentPasswordException();
    }
    if (user.getPhone() == null) {
      // 没绑定就解绑（BND-I09）：审计没有新行
      throw new PhoneNotBoundException();
    }
    return userService.removePhoneBinding(userId, client, now);
  }

  /**
   * 清过期的验证码（决策 14，设计 5.8 节）：过期时间早于“{@code now} 减 {@code app.retention.verification-code-days}
   * 天”的删掉。返回删除的行数。用掉但未过期的行不在这里删：等它的 {@code expires_at} 到点随下一批一起删。
   */
  @Transactional
  public int purgeExpiredVerificationCodes(Instant now) {
    return verificationCodes.deleteExpiredBefore(
        now.minus(Duration.ofDays(retention.verificationCodeDays())));
  }

  /** 配额的三道核对（FS-ACC-01 异常第 7 条、需求第 7 条；设计 1.5 节第 2 步）：60 秒 → 每号每天 → 每用户每天。 */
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
   * matches} 恒定时间完成。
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
