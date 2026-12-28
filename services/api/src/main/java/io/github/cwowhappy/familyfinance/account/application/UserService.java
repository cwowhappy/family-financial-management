package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.LoginResult;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户的应用服务：注册用例的落库、登录成败时对用户状态的更新（FS-ACC-01）。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）。口令的散列和校验在 {@code AuthService} 里、事务之外做完， 这里只接收结果（设计 1.2 节）。 注册就是登录（安全设计
 * 3.3）：建个人账本、开会话、审计“登录成功”都在同一个事务里（BR-09）。
 */
@Service
public class UserService {

  private final UserRepository users;

  private final SessionService sessionService;

  private final AuditLogService auditLogs;

  private final LedgerService ledgerService;

  private final UuidV7Generator idGenerator;

  public UserService(
      UserRepository users,
      SessionService sessionService,
      AuditLogService auditLogs,
      LedgerService ledgerService,
      UuidV7Generator idGenerator) {
    this.users = users;
    this.sessionService = sessionService;
    this.auditLogs = auditLogs;
    this.ledgerService = ledgerService;
    this.idGenerator = idGenerator;
  }

  /**
   * 注册：保存用户，建个人账本（FS-ACC-02 第 1 步；预置分类的复制在同一个事务里，BR-09）， 开会话并审计“登录成功”——注册就是登录（安全设计 3.3）。
   *
   * <p>用户名和口令已经在外面校验过、散列过（编排的顺序在 {@code AuthService}）。用户名撞了唯一约束时异常从这里的提交冒出来， 由调用方翻译成 {@code
   * UsernameTakenException}。
   *
   * @param username 已经校验过的用户名
   * @param passwordHash 口令的散列值
   * @param nickname 昵称，可空，缺省时聚合取默认值
   * @param client 发起请求的客户端
   * @param now 注册的时刻
   * @return 用户和发给浏览器的新会话令牌
   */
  @Transactional
  public LoginResult register(
      Username username, String passwordHash, String nickname, ClientInfo client, Instant now) {
    User user = User.register(idGenerator.next(), username, passwordHash, nickname, now);
    users.save(user);
    ledgerService.createPersonalLedger(user.getId(), now);
    SessionToken token = sessionService.issue(user.getId(), client, now);
    auditLogs.recordLoginSuccess(user.getId(), username.value(), client, now);
    return new LoginResult(toResponse(user), token.value());
  }

  /**
   * 退出登录（安全设计 3.1 第 4 条）：结束会话并写“退出登录”的审计。两步在同一个事务里， 审计和会话的撤销同生共死（审计日志的口径：由用例在同一个事务里调用）。
   *
   * <p>没带或 Cookie 已失效的请求由 Controller 直接返回 200，不会走到这里。
   */
  @Transactional
  public void logout(UUID userId, UUID sessionId, ClientInfo client, Instant now) {
    String username =
        users
            .findById(userId)
            .map(user -> user.getUsername().value())
            // 会话带着指向 users 的外键，这个分支正常走不到；审计的对象不能为空，兜底用标识
            .orElse(userId.toString());
    sessionService.revoke(sessionId, userId, now);
    auditLogs.recordLogout(userId, username, client, now);
  }

  /**
   * 登录失败：给用户记一次失败并保存（连续 5 次锁定 15 分钟，FS-ACC-01 异常第 5 条）， 审计“登录失败”。{@code userId} 为空表示输入的用户名不存在，
   * 只写审计，计数记在登录失败的计数表里（由 {@code AuthService} 走端口）。
   */
  @Transactional
  public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now) {
    if (userId != null) {
      users
          .findById(userId)
          .ifPresent(user -> {
            user.recordLoginFailure(now);
            users.save(user);
          });
    }
    auditLogs.recordLoginFailure(userId, username, client, now);
  }

  /**
   * 登录成功：清零失败的计数并解除锁定（FS-ACC-01 异常第 5 条），开会话，审计“登录成功”。
   *
   * @param userId 刚刚通过口令校验的用户
   * @return 用户和发给浏览器的新会话令牌
   */
  @Transactional
  public LoginResult recordLoginSuccess(UUID userId, ClientInfo client, Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过口令校验的用户不存在：" + userId));
    user.recordLoginSuccess(now);
    User saved = users.save(user);
    SessionToken token = sessionService.issue(userId, client, now);
    auditLogs.recordLoginSuccess(userId, saved.getUsername().value(), client, now);
    return new LoginResult(toResponse(saved), token.value());
  }

  /** 按标识读一个用户（设计 2.2 节的 {@code GET /users/me}）：会话的过滤器认证过用户存在， 真不存在说明数据出了问题，按预料之外的错误处理。 */
  @Transactional(readOnly = true)
  public UserResponse get(UUID userId) {
    return users
        .findById(userId)
        .map(UserService::toResponse)
        .orElseThrow(() -> new IllegalStateException("会话指向的用户不存在：" + userId));
  }

  /** 按一批标识读用户（设计 2.1 节的成员列表）：一次取齐昵称和用户名。返回的次序不做保证（调用方自己排）， 标识对应用户不存在的就不在结果里；空集合不发查询，直接返回空列表。 */
  @Transactional(readOnly = true)
  public List<UserResponse> listByIds(Collection<UUID> userIds) {
    if (userIds.isEmpty()) {
      return List.of();
    }
    return users.findByIds(userIds).stream().map(UserService::toResponse).toList();
  }

  /**
   * 修改密码（FS-ACC-01 账号安全第 6 步）：换成新的散列值并取消“必须先改密码”，撤销除当前会话之外的 其它会话（安全设计 3.1 第 4
   * 条），审计“修改密码”成功。四步在同一个事务里。
   *
   * <p>当前口令的校验、新口令的规则校验和散列在 {@code PasswordService} 里、事务之外做完， 这里只接收结果（设计 1.2 节）。当前口令不对时走不到这里。
   *
   * @param userId 改密码的用户
   * @param newPasswordHash 新口令的散列值
   * @param keepSessionId 保持有效的会话（发起这次请求的那个）
   * @param client 发起请求的客户端
   * @param now 修改的时刻
   * @return 改完之后的用户（{@code mustChangePassword} 已是 false）
   */
  @Transactional
  public UserResponse changePassword(
      UUID userId, String newPasswordHash, UUID keepSessionId, ClientInfo client, Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过口令校验的用户不存在：" + userId));
    user.changePassword(newPasswordHash, now);
    User saved = users.save(user);
    sessionService.revokeOthers(userId, keepSessionId, now);
    auditLogs.recordPasswordChange(
        userId, saved.getUsername().value(), AuditResult.SUCCESS, client, now);
    return toResponse(saved);
  }

  /**
   * 运维命令重置密码（FS-ACC-01 找回密码第 11 步）：换成临时密码的散列值并标记必须先改密码， 撤销用户的全部会话（安全设计 3.1 第 4
   * 条），审计“运维命令重置密码”。三步在同一个事务里。
   *
   * <p>临时密码的生成和散列在 {@code PasswordResetService} 里、事务之外做完，这里只接收结果（设计 1.2 节）。 审计的地址为空：命令不是从 HTTP
   * 请求发起的（设计 3.2 节）。
   *
   * @param userId 重置密码的用户
   * @param tempPasswordHash 临时密码的散列值
   * @param now 重置的时刻
   */
  @Transactional
  public void applyOperatorReset(UUID userId, String tempPasswordHash, Instant now) {
    User user =
        users.findById(userId).orElseThrow(() -> new IllegalStateException("重置密码的用户不存在：" + userId));
    user.resetPasswordByOperator(tempPasswordHash, now);
    User saved = users.save(user);
    sessionService.revokeAll(userId, now);
    auditLogs.recordPasswordResetByOperator(userId, saved.getUsername().value(), now);
  }

  /** 从聚合抄出字段（代码规范 3.6）：接口层不碰领域对象。 */
  private static UserResponse toResponse(User user) {
    return new UserResponse(
        user.getId(),
        user.getUsername().value(),
        user.getNickname(),
        user.isPasswordChangeRequired(),
        user.getCreatedAt());
  }
}
