package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.LoginResult;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthState;
import io.github.cwowhappy.familyfinance.account.domain.WechatAuthStateRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.VerificationCodeInvalidException;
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

  private final VerificationCodeRepository verificationCodes;

  private final WechatAuthStateRepository wechatAuthStates;

  public UserService(
      UserRepository users,
      SessionService sessionService,
      AuditLogService auditLogs,
      LedgerService ledgerService,
      UuidV7Generator idGenerator,
      VerificationCodeRepository verificationCodes,
      WechatAuthStateRepository wechatAuthStates) {
    this.users = users;
    this.sessionService = sessionService;
    this.auditLogs = auditLogs;
    this.ledgerService = ledgerService;
    this.idGenerator = idGenerator;
    this.verificationCodes = verificationCodes;
    this.wechatAuthStates = wechatAuthStates;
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

  /**
   * 按一批标识读用户（设计 2.1 节的成员列表）：一次取齐昵称和用户名，给 family 的两个服务当 “按用户标识找用户名和昵称”的查找映射 （{@code
   * FamilyService}、{@code MemberProfileService}）——这是“看别人”的上下文， 映射用 {@link #toLookupResponse}：不填
   * phone 和绑定时刻，别人的手机号不解密、也不出 account（需求第 36 条；设计 2.3 节，ENC-U09 钉住）。 返回的次序不做保证（调用方自己排），
   * 标识对应用户不存在的就不在结果里；空集合不发查询，直接返回空列表。
   */
  @Transactional(readOnly = true)
  public List<UserResponse> listByIds(Collection<UUID> userIds) {
    if (userIds.isEmpty()) {
      return List.of();
    }
    return users.findByIds(userIds).stream().map(UserService::toLookupResponse).toList();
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

  // ===== 账号安全的落库事务（F-006 设计 1.5、1.6 节）：验证码的校验和散列在事务之外，这里只装“原子消费 + 改聚合 + 审计” =====

  /**
   * 插一条验证码（F-006 设计 1.5 节）：发码的编排生成了盐和散列之后交进来落库。事务的边界在这里—— 编排本身无事务，短信的发送在这次提交之后（出网不在事务里）。
   *
   * @param code 已经组装好的验证码聚合
   * @return 落库后的聚合
   */
  @Transactional
  public VerificationCode issueVerificationCode(VerificationCode code) {
    return verificationCodes.save(code);
  }

  /**
   * 删一条验证码（F-006 设计 1.5 节第 4 步）：短信发送失败的补偿——把刚插入的行删掉再报发送失败， 用户立刻可重试、不被 60 秒的间隔卡住（VC-U05）。删行独立提交。
   *
   * @param id 刚插入的验证码的标识
   */
  @Transactional
  public void deleteVerificationCode(UUID id) {
    verificationCodes.deleteById(id);
  }

  /**
   * 绑定手机号的落库事务（F-006 设计 1.6 节）：原子消费验证码（0 行说明刚被别人用掉或已过期，整体回滚）、 改聚合、审计“绑定手机号”，三步在同一个事务里。
   *
   * <p>验证码的校验（{@code matches}）、失败计数和散列都在 {@code AccountSecurityService} 里、事务之外独立提交，
   * 这里只接收结果。并发绑同一个号码撞盲索引列唯一约束时，违例从这里的提交冒出来，由调用方 {@code AccountSecurityService.bindPhone} 翻译成 {@code
   * PhoneTakenException}——不在应用层按约束名甄别（照 {@code AuthService.register}
   * 的先例：同一事务里其它写入若因程序缺陷撞了别的约束，也会被翻成“手机号已被其它账号使用”， 但那些插入没有用户可控的输入，触发只可能是缺陷本身）。
   *
   * @param userId 绑定的用户
   * @param phone 已经按 E.164 规范化的手机号
   * @param blindIndex 手机号的盲索引（应用服务在事务之外算好）
   * @param verificationCodeId 要原子消费的验证码行的标识
   * @param client 发起请求的客户端
   * @param now 绑定的时刻
   * @return 绑定之后的用户（“本人”的映射，带完整的号码）
   */
  @Transactional
  public UserResponse applyPhoneBinding(
      UUID userId,
      PhoneNumber phone,
      String blindIndex,
      UUID verificationCodeId,
      ClientInfo client,
      Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过验证码校验的用户不存在：" + userId));
    if (verificationCodes.consumeIfUsable(verificationCodeId, now) == 0) {
      // 返回 0 行说明验证码刚被别人消费或已过期：抛出让整个事务回滚，聚合不改动
      throw new VerificationCodeInvalidException();
    }
    user.bindPhone(phone, blindIndex, now);
    User saved = users.save(user);
    auditLogs.recordPhoneBound(userId, phone.masked(), client, now);
    return toResponse(saved);
  }

  /**
   * 解绑手机号的落库事务（F-006 设计 1.6 节）：改聚合、审计“解绑手机号”成功，两步在同一个事务里。 当前口令的校验和失败审计在 {@code
   * AccountSecurityService} 里、事务之外完成，走到这里时口令已经验过、绑定也确认存在。
   *
   * @param userId 解绑的用户
   * @param client 发起请求的客户端
   * @param now 解绑的时刻
   * @return 解绑之后的用户（“本人”的映射，phone 为 null）
   */
  @Transactional
  public UserResponse removePhoneBinding(UUID userId, ClientInfo client, Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过口令校验的用户不存在：" + userId));
    // 审计的对象是掩码：在聚合改动之前取（解绑之后值对象已经清空）
    String maskedPhone = user.getPhone() != null ? user.getPhone().masked() : null;
    user.unbindPhone(now);
    User saved = users.save(user);
    auditLogs.recordPhoneUnbound(userId, maskedPhone, AuditResult.SUCCESS, client, now);
    return toResponse(saved);
  }

  /**
   * 插一条微信授权状态（F-006 设计 1.2.4 节）：发起授权的编排生成了 state 并算好散列之后交进来落库。 事务的边界在这里——编排本身无事务。
   *
   * @param state 已经组装好的授权状态聚合（聚合里只有散列，state 的原值不落库）
   * @return 落库后的聚合
   */
  @Transactional
  public WechatAuthState issueWechatAuthState(WechatAuthState state) {
    return wechatAuthStates.save(state);
  }

  /**
   * 绑定微信的落库事务（F-006 设计 1.6 节）：改聚合、审计“绑定微信”成功，两步在同一个事务里。 state 的一次性消费、openid 的换取和查重都在 {@code
   * AccountSecurityService} 里、事务之外完成，走到这里时这些都已经过了。
   *
   * <p>并发绑同一个微信撞 {@code ux_users_wechat_openid} 唯一约束时，违例从这里的提交冒出来，由调用方 {@code
   * AccountSecurityService.completeWechatBinding} 翻译成 {@code WechatTakenException}——不在应用层按约束名甄别（照
   * {@code AuthService.register} 的先例：同一事务里其它写入若因程序缺陷撞了别的约束，也会被翻成
   * “微信已被其它账号使用”，但那些插入没有用户可控的输入，触发只可能是缺陷本身）。
   *
   * @param userId 绑定的用户（来自 state 行，回调不靠会话）
   * @param openid 微信的标识（回调在事务之外换到的）
   * @param client 发起请求的客户端
   * @param now 绑定的时刻
   * @return 绑定之后的用户（“本人”的映射，只带 wechatBound 标记）
   */
  @Transactional
  public UserResponse applyWechatBinding(
      UUID userId, String openid, ClientInfo client, Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过授权校验的用户不存在：" + userId));
    user.bindWechat(openid, now);
    User saved = users.save(user);
    auditLogs.recordWechatBound(userId, saved.getUsername().value(), client, now);
    return toResponse(saved);
  }

  /**
   * 解绑微信的落库事务（F-006 设计 1.6 节）：改聚合、审计“解绑微信”成功，两步在同一个事务里。 当前口令的校验和失败审计在 {@code
   * AccountSecurityService} 里、事务之外完成，走到这里时口令已经验过、绑定也确认存在。解绑不动会话（补充说明第 9 条）。
   *
   * @param userId 解绑的用户
   * @param client 发起请求的客户端
   * @param now 解绑的时刻
   * @return 解绑之后的用户（“本人”的映射，wechatBound 为 false）
   */
  @Transactional
  public UserResponse removeWechatBinding(UUID userId, ClientInfo client, Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过口令校验的用户不存在：" + userId));
    user.unbindWechat(now);
    User saved = users.save(user);
    auditLogs.recordWechatUnbound(
        userId, saved.getUsername().value(), AuditResult.SUCCESS, client, now);
    return toResponse(saved);
  }

  /**
   * 短信验证码找回密码的落库事务（F-006 设计 1.5 节第 5 步）：原子消费验证码（0 行说明刚被别人用掉或已过期，
   * 整体回滚）、改密码（顺带清“必须先改密码”）、撤销用户的全部会话、审计 “找回密码”成功，四步在同一个事务里。
   *
   * <p>验证码的校验、失败计数和新口令的 Argon2 散列都在 {@code PasswordResetService} 里、事务之外完成， 这里只接收结果（设计 1.2
   * 节）。不自动登录、不发 Cookie（需求第 31 条）。
   *
   * @param userId 找回密码的用户
   * @param newPasswordHash 新口令的散列值（事务之外算好的）
   * @param verificationCodeId 要原子消费的验证码行的标识
   * @param username 找回的用户名（审计的对象）
   * @param client 发起请求的客户端
   * @param now 找回的时刻
   */
  @Transactional
  public void applySmsPasswordReset(
      UUID userId,
      String newPasswordHash,
      UUID verificationCodeId,
      String username,
      ClientInfo client,
      Instant now) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new IllegalStateException("刚刚通过验证码校验的用户不存在：" + userId));
    if (verificationCodes.consumeIfUsable(verificationCodeId, now) == 0) {
      // 返回 0 行说明验证码刚被别人消费或已过期：抛出让整个事务回滚，聚合不改动
      throw new VerificationCodeInvalidException();
    }
    user.changePassword(newPasswordHash, now);
    User saved = users.save(user);
    sessionService.revokeAll(userId, now);
    auditLogs.recordPasswordResetBySms(userId, username, AuditResult.SUCCESS, client, now);
  }

  /** 从聚合抄出字段（代码规范 3.6）：接口层不碰领域对象。“本人”的映射：完整的号码只在这里（和登录注册、改密码、绑定解绑）出现。 */
  private static UserResponse toResponse(User user) {
    return new UserResponse(
        user.getId(),
        user.getUsername().value(),
        user.getNickname(),
        user.isPasswordChangeRequired(),
        user.getCreatedAt(),
        user.getPhone() == null ? null : user.getPhone().value(),
        user.getPhoneBoundAt(),
        user.getWechatOpenid() != null);
  }

  /**
   * “看别人”的映射（F-006 设计 2.3 节）：{@code listByIds} 的查找映射不填 phone——手机号的明文只对本人出现 （需求第 36 条），别人的号码不解密、不出
   * account；绑定时刻同属别人的账号信息，查找映射只需要用户名和昵称， 也置空。微信只给标记（需求第 21 条）。
   */
  private static UserResponse toLookupResponse(User user) {
    return new UserResponse(
        user.getId(),
        user.getUsername().value(),
        user.getNickname(),
        user.isPasswordChangeRequired(),
        user.getCreatedAt(),
        null,
        null,
        user.getWechatOpenid() != null);
  }
}
