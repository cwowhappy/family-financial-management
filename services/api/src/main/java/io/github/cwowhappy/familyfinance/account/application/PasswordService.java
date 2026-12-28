package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.ChangePasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.WrongCurrentPasswordException;
import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 用户自己修改密码的编排（FS-ACC-01 账号安全第 6 步，设计 2.2 节）。
 *
 * <p>编排服务不加事务（全局约束的分层一节）：当前口令的校验、新口令的规则校验和散列一次要几十毫秒， 必须在事务外面（代码规范 3.8 第 4 条）；事务的边界在 {@link
 * UserService#changePassword}——改密码、撤销其它会话、审计“修改密码”成功在同一个事务里。 当前口令不对时审计记一条失败，和事务里的成功互不牵连。
 *
 * <p>用户的标识和会话的标识由 Controller 从认证结果里拆出来传进来（设计 2.4 节）；应用服务不碰 {@code SecurityContextHolder} 和 {@code
 * HttpServletRequest}（代码规范 3.8）。
 */
@Service
public class PasswordService {

  private final PasswordPolicyDomainService passwordPolicy;

  private final PasswordHashGateway passwordHash;

  private final UserRepository users;

  private final UserService userService;

  private final AuditLogService auditLogs;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  PasswordService(
      PasswordPolicyDomainService passwordPolicy,
      PasswordHashGateway passwordHash,
      UserRepository users,
      UserService userService,
      AuditLogService auditLogs,
      Clock clock) {
    this.passwordPolicy = passwordPolicy;
    this.passwordHash = passwordHash;
    this.users = users;
    this.userService = userService;
    this.auditLogs = auditLogs;
    this.clock = clock;
  }

  /**
   * 修改密码：验当前口令、按规则验新口令、散列，最后交给 {@link UserService#changePassword} 落库。
   *
   * <p>当前口令不对：审计“修改密码”失败后抛 {@link WrongCurrentPasswordException}（ACC-I36），
   * 新口令不散列、会话不撤销。处在“必须先改密码”的状态时也走这里：当前口令就是 运维给的临时密码（ACC-I35）。
   *
   * @param userId 当前的用户
   * @param currentSessionId 发这次请求的会话：改完密码后它是唯一保持有效的
   * @param request 当前的口令和新口令
   * @param client 发起请求的客户端
   * @return 改完之后的用户（{@code mustChangePassword} 已是 false）
   */
  public UserResponse change(
      UUID userId, UUID currentSessionId, ChangePasswordRequest request, ClientInfo client) {
    Instant now = Instant.now(clock);
    // 会话的过滤器认证过用户存在；真不存在说明数据出了问题，按预料之外的错误处理
    User user =
        users.findById(userId).orElseThrow(() -> new IllegalStateException("会话指向的用户不存在：" + userId));
    if (!user.matches(request.currentPassword(), passwordHash)) {
      auditLogs.recordPasswordChange(
          userId, user.getUsername().value(), AuditResult.FAILURE, client, now);
      throw new WrongCurrentPasswordException();
    }
    passwordPolicy.validate(request.newPassword(), user.getUsername().value());
    String newPasswordHash = passwordHash.hash(request.newPassword());
    return userService.changePassword(userId, newPasswordHash, currentSessionId, client, now);
  }
}
