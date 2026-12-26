package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.LoginRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.LoginResult;
import io.github.cwowhappy.familyfinance.account.application.dto.RegisterRequest;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 注册、登录、退出的编排（FS-ACC-01，设计 2.1 节）。
 *
 * <p>编排服务不加事务（全局约束的分层一节）：口令的散列和校验一次要几十毫秒， 必须在事务外面（代码规范 3.8 第 4 条）；事务的边界在 {@link UserService}、{@link
 * SessionService}、{@link AuditLogService} 的公开方法上。
 *
 * <p>登录的错误口径（FS-ACC-01 异常第 4 条）：用户名不存在和口令错误是同一个提示；用户名不存在时也对一个固定的假散列值校验一次， 耗时和存在时一样 （设计 1.2 节）。
 */
@Service
public class AuthService {

  /** 用户名不存在时用来校验口令的假散列值的原文：只为了耗时常数，永远匹配不上。 */
  private static final String DUMMY_PASSWORD = "dummy-password-for-timing-equality";

  /** 配置里的注册邀请码（设计 5.1 节），环境之间不同。 */
  private final String inviteCode;

  private final PasswordPolicyDomainService passwordPolicy;

  private final PasswordHashGateway passwordHash;

  private final UserRepository users;

  private final UserService userService;

  private final SessionService sessionService;

  private final AuditLogService auditLogs;

  private final LoginFailureGateway loginFailures;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  /** 用户名不存在时校验用的假散列值：构造时算好，每个登录请求共用同一个值（设计 1.2 节）。 */
  private final String dummyPasswordHash;

  AuthService(
      @Value("${app.registration.invite-code}") String inviteCode,
      PasswordPolicyDomainService passwordPolicy,
      PasswordHashGateway passwordHash,
      UserRepository users,
      UserService userService,
      SessionService sessionService,
      AuditLogService auditLogs,
      LoginFailureGateway loginFailures,
      Clock clock) {
    this.inviteCode = inviteCode;
    this.passwordPolicy = passwordPolicy;
    this.passwordHash = passwordHash;
    this.users = users;
    this.userService = userService;
    this.sessionService = sessionService;
    this.auditLogs = auditLogs;
    this.loginFailures = loginFailures;
    this.clock = clock;
    // 构造时散列一次假口令：登录时对不存在的用户名也做一次校验，耗时和真实账号一样
    this.dummyPasswordHash = passwordHash.hash(DUMMY_PASSWORD);
  }

  /**
   * 注册（FS-ACC-01 注册，设计 2.1 节）：邀请码用恒定时间的比较，口令过规则，用户名查重之后散列、落库。
   *
   * <p>并发注册靠 {@code users} 表的唯一约束兜底（ACC-I58）：违例在 {@link UserService#register} 的提交时冒出来， 翻译成 {@code
   * UsernameTakenException}，不报 500。注册成功就是登录：返回的令牌由 Controller 写进 Cookie。
   */
  public LoginResult register(RegisterRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    if (!MessageDigest.isEqual(
        inviteCode.getBytes(StandardCharsets.UTF_8),
        request.inviteCode().getBytes(StandardCharsets.UTF_8))) {
      throw new InviteCodeInvalidException();
    }
    passwordPolicy.validate(request.password(), request.username());
    Username username = Username.of(request.username());
    if (users.findByUsername(username).isPresent()) {
      throw new UsernameTakenException();
    }
    String passwordHash = this.passwordHash.hash(request.password());
    try {
      return userService.register(username, passwordHash, request.nickname(), client, now);
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发注册同一个用户名，恰好一个成功，另一个走到这里（ACC-I58）
      throw new UsernameTakenException();
    }
  }

  /**
   * 登录（FS-ACC-01 登录，设计 2.1 节）：先查锁定，再在事务外校验口令；成败分别走 {@link UserService#recordLoginFailure} 和 {@link
   * UserService#recordLoginSuccess}。
   *
   * <p>格式不合法的用户名当作不存在：只写一条审计，不计数（免得乱填的字符串撑大计数表，ACC-I63）。
   */
  public LoginResult login(LoginRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    Username username;
    try {
      username = Username.of(request.username());
    } catch (IllegalArgumentException e) {
      auditLogs.recordLoginFailure(null, request.username(), client, now);
      throw new InvalidCredentialsException();
    }
    Optional<User> found = users.findByUsername(username);
    if (found.isPresent()) {
      return loginFound(found.get(), username, request.password(), client, now);
    }
    return loginUnknown(username.value(), request.password(), client, now);
  }

  /** 用户名存在的登录：锁定期里直接拒绝（不校验口令、不计数），否则校验口令后记成败。 */
  private LoginResult loginFound(
      User user, Username username, String rawPassword, ClientInfo client, Instant now) {
    if (user.isLockedAt(now)) {
      auditLogs.recordLoginFailure(user.getId(), username.value(), client, now);
      throw new AccountLockedException(user.remainingLockAt(now));
    }
    if (user.matches(rawPassword, passwordHash)) {
      return userService.recordLoginSuccess(user.getId(), client, now);
    }
    userService.recordLoginFailure(user.getId(), username.value(), client, now);
    throw new InvalidCredentialsException();
  }

  /** 用户名不存在的登录：计数表里锁定了就同样拒绝，否则对假散列值校验一次再记一次失败。 */
  private LoginResult loginUnknown(
      String username, String rawPassword, ClientInfo client, Instant now) {
    Duration remainingLock = loginFailures.remainingLock(username, now);
    if (!remainingLock.isZero()) {
      auditLogs.recordLoginFailure(null, username, client, now);
      throw new AccountLockedException(remainingLock);
    }
    passwordHash.matches(rawPassword, dummyPasswordHash);
    // 失败的计数记在计数表里（决策 02）；审计的记录里用户为空（设计 3.2 节）
    loginFailures.recordFailure(username, now);
    auditLogs.recordLoginFailure(null, username, client, now);
    throw new InvalidCredentialsException();
  }

  /**
   * 退出登录（安全设计 3.1 第 4 条，设计 2.1 节）：结束会话并记审计。没带或 Cookie 已失效的请求 由 Controller 直接返回 200，不会走到这里。
   *
   * <p>用户和会话的标识由 Controller 从认证结果里拆出来传进来（设计 2.4 节）；应用服务不碰 {@code SecurityContextHolder} 和 {@code
   * HttpServletRequest}（代码规范 3.8）。
   */
  public void logout(UUID userId, UUID sessionId, ClientInfo client) {
    Instant now = Instant.now(clock);
    String username =
        users
            .findById(userId)
            .map(user -> user.getUsername().value())
            // 会话带着指向 users 的外键，这个分支正常走不到；审计的对象不能为空，兜底用标识
            .orElse(userId.toString());
    sessionService.revoke(sessionId, userId, now);
    auditLogs.recordLogout(userId, username, client, now);
  }
}
