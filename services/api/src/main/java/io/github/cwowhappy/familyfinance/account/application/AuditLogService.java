package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 审计日志的应用服务（安全设计第 10 章）：登录、退出、改密码、重置密码这些安全相关的动作， 以及家庭的五个动作（安全与隐私规范第 7 章，F-004 决策 11），
 * 由用例在同一个事务里调用它统一落一条记录；每天凌晨的清理也从这里走。
 *
 * <p>记录是只追加的（设计 1.2 节），没有修改的接口，只在清理时按发生时间删除。用户可以为空： 登录失败时输入的用户名不存在；地址也可以为空：运维命令写的那些。
 */
@Service
public class AuditLogService {

  private final AuditLogRepository auditLogs;

  private final UuidV7Generator idGenerator;

  private final RetentionProperties retention;

  public AuditLogService(
      AuditLogRepository auditLogs, UuidV7Generator idGenerator, RetentionProperties retention) {
    this.auditLogs = auditLogs;
    this.idGenerator = idGenerator;
    this.retention = retention;
  }

  /** 登录成功（FS-ACC-01 登录第 6 步）。注册成功就是登录，也走这一条。 */
  @Transactional
  public void recordLoginSuccess(UUID userId, String username, ClientInfo client, Instant now) {
    record(userId, AuditAction.LOGIN_SUCCESS, AuditResult.SUCCESS, username, client, now);
  }

  /** 登录失败（FS-ACC-01 异常第 4 条）。{@code userId} 为空表示输入的用户名不存在。 */
  @Transactional
  public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now) {
    record(userId, AuditAction.LOGIN_FAILURE, AuditResult.FAILURE, username, client, now);
  }

  /** 退出登录（安全设计 3.1 第 4 条）。 */
  @Transactional
  public void recordLogout(UUID userId, String username, ClientInfo client, Instant now) {
    record(userId, AuditAction.LOGOUT, AuditResult.SUCCESS, username, client, now);
  }

  /** 用户自己修改密码（FS-ACC-01 账号安全第 6 步），结果由调用方按实际成败给。 */
  @Transactional
  public void recordPasswordChange(
      UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
    record(userId, AuditAction.PASSWORD_CHANGE, result, username, client, now);
  }

  /** 运维命令重置密码（FS-ACC-01 找回密码第 11 步）。地址为空：命令不是从 HTTP 请求发起的。 */
  @Transactional
  public void recordPasswordResetByOperator(UUID userId, String username, Instant now) {
    record(
        userId, AuditAction.PASSWORD_RESET_BY_OPERATOR, AuditResult.SUCCESS, username, null, now);
  }

  /** 生成家庭邀请（安全与隐私规范第 7 章，F-004 决策 11）。对象是家庭的标识。 */
  @Transactional
  public void recordFamilyInvitationCreated(
      UUID userId, UUID familyId, ClientInfo client, Instant now) {
    record(
        userId,
        AuditAction.FAMILY_INVITATION_CREATED,
        AuditResult.SUCCESS,
        familyId.toString(),
        client,
        now);
  }

  /** 家庭成员加入（安全与隐私规范第 7 章，F-004 决策 11）。对象是家庭的标识。 */
  @Transactional
  public void recordFamilyMemberJoined(UUID userId, UUID familyId, ClientInfo client, Instant now) {
    record(
        userId,
        AuditAction.FAMILY_MEMBER_JOINED,
        AuditResult.SUCCESS,
        familyId.toString(),
        client,
        now);
  }

  /** 移除家庭成员（安全与隐私规范第 7 章，F-004 决策 11）。对象是家庭的标识。 */
  @Transactional
  public void recordFamilyMemberRemoved(
      UUID userId, UUID familyId, ClientInfo client, Instant now) {
    record(
        userId,
        AuditAction.FAMILY_MEMBER_REMOVED,
        AuditResult.SUCCESS,
        familyId.toString(),
        client,
        now);
  }

  /** 转让家庭管理员（安全与隐私规范第 7 章，F-004 决策 11）。对象是家庭的标识。 */
  @Transactional
  public void recordFamilyAdminTransferred(
      UUID userId, UUID familyId, ClientInfo client, Instant now) {
    record(
        userId,
        AuditAction.FAMILY_ADMIN_TRANSFERRED,
        AuditResult.SUCCESS,
        familyId.toString(),
        client,
        now);
  }

  /** 解散家庭（安全与隐私规范第 7 章，F-004 决策 11）。对象是家庭的标识。 */
  @Transactional
  public void recordFamilyDissolved(UUID userId, UUID familyId, ClientInfo client, Instant now) {
    record(
        userId,
        AuditAction.FAMILY_DISSOLVED,
        AuditResult.SUCCESS,
        familyId.toString(),
        client,
        now);
  }

  /**
   * 清理过期的审计日志（安全与隐私规范第 7 章第 3 条，设计 5.2 节）：删除发生时间早于 “{@code now} 减 {@code
   * app.retention.audit-log-days} 天”的记录。返回删除的行数。
   */
  @Transactional
  public int purgeExpired(Instant now) {
    return auditLogs.deleteCreatedBefore(now.minus(Duration.ofDays(retention.auditLogDays())));
  }

  /** 落一条记录。动作的对象（用户名或家庭的标识）超过 64 个码点由聚合截断（外部输入也能记进去）。 */
  private void record(
      UUID userId,
      AuditAction action,
      AuditResult result,
      String target,
      ClientInfo client,
      Instant now) {
    auditLogs.save(
        AuditLog.record(
            idGenerator.next(),
            userId,
            action,
            target,
            result,
            client != null ? client.ipAddress() : null,
            now));
  }
}
