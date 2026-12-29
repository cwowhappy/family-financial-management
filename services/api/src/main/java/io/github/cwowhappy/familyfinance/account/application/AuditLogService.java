package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

  /** 正文（{@code detail}）的 JSON 序列化经端口走（应用层不依赖 Jackson，架构规则）。 */
  private final AuditDetailSerializer detailSerializer;

  public AuditLogService(
      AuditLogRepository auditLogs,
      UuidV7Generator idGenerator,
      RetentionProperties retention,
      AuditDetailSerializer detailSerializer) {
    this.auditLogs = auditLogs;
    this.idGenerator = idGenerator;
    this.retention = retention;
    this.detailSerializer = detailSerializer;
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
   * 账本设置被修改（启停币种，需求第 47 条；F-005 决策 14、设计 5.6 节）。对象是账本的标识（{@code target varchar(64)} 只够放标识），
   * 改前改后启用的币种落在 {@code detail} 正文里：两个清单都按代码字典序（传进来的集合先排序再写）， 本位币不在改动范围里、正文不带。个人账本的设置变更同样记（审计归
   * {@code account}，不区分账本类型）。
   */
  @Transactional
  public void recordLedgerSettingsChanged(
      UUID userId,
      UUID ledgerId,
      Set<String> enabledCurrenciesBefore,
      Set<String> enabledCurrenciesAfter,
      ClientInfo client,
      Instant now) {
    // 正文只有改前改后启用的币种（设计 5.6 节）：before/after 两块，清单按代码字典序
    Map<String, Object> detailBody = new LinkedHashMap<>();
    detailBody.put("before", Map.of("enabledCurrencies", sorted(enabledCurrenciesBefore)));
    detailBody.put("after", Map.of("enabledCurrencies", sorted(enabledCurrenciesAfter)));
    record(
        userId,
        AuditAction.LEDGER_SETTINGS_CHANGED,
        AuditResult.SUCCESS,
        ledgerId.toString(),
        client,
        detailSerializer.toJson(detailBody),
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

  // ===== 账号安全的五个动作（F-006 设计 5.5 节）：手机号的对象是掩码，微信和找回的对象是用户名（微信标识不进审计）=====

  /** 绑定手机号（需求第 11 条）。对象是掩码的手机号（明文只对本人出现，安全设计第 6 章），由落库的事务调用（成功）。 */
  @Transactional
  public void recordPhoneBound(UUID userId, String maskedPhone, ClientInfo client, Instant now) {
    record(userId, AuditAction.PHONE_BOUND, AuditResult.SUCCESS, maskedPhone, client, now);
  }

  /** 解绑手机号（需求第 13、16 条）。对象是掩码的手机号，结果由调用方按实际成败给；口令不对的失败在抛出之前单独调。 */
  @Transactional
  public void recordPhoneUnbound(
      UUID userId, String maskedPhone, AuditResult result, ClientInfo client, Instant now) {
    record(userId, AuditAction.PHONE_UNBOUND, result, maskedPhone, client, now);
  }

  /** 绑定微信（需求第 25 条）。对象是用户名，微信标识不进审计（需求第 21 条不显示标识的口径延伸）；由落库的事务调用（成功）。 */
  @Transactional
  public void recordWechatBound(UUID userId, String username, ClientInfo client, Instant now) {
    record(userId, AuditAction.WECHAT_BOUND, AuditResult.SUCCESS, username, client, now);
  }

  /** 解绑微信（需求第 23、25 条）。对象是用户名，结果由调用方按实际成败给；口令不对的失败在抛出之前单独调。 */
  @Transactional
  public void recordWechatUnbound(
      UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
    record(userId, AuditAction.WECHAT_UNBOUND, result, username, client, now);
  }

  /** 用短信验证码找回密码（需求第 32 条）。对象是用户名，结果由调用方按实际成败给；找回失败也记（补充说明第 7 条）。 */
  @Transactional
  public void recordPasswordResetBySms(
      UUID userId, String username, AuditResult result, ClientInfo client, Instant now) {
    record(userId, AuditAction.PASSWORD_RESET_BY_SMS, result, username, client, now);
  }

  /** 落一条记录（没有正文）。动作的对象（用户名或家庭的标识）超过 64 个码点由聚合截断（外部输入也能记进去）。 */
  private void record(
      UUID userId,
      AuditAction action,
      AuditResult result,
      String target,
      ClientInfo client,
      Instant now) {
    record(userId, action, result, target, client, null, now);
  }

  /** 落一条记录，正文的 JSON 文本由调用方序列化好传入（账本设置改动用，其余动作传 null）。 */
  private void record(
      UUID userId,
      AuditAction action,
      AuditResult result,
      String target,
      ClientInfo client,
      String detail,
      Instant now) {
    auditLogs.save(
        AuditLog.record(
            idGenerator.next(),
            userId,
            action,
            target,
            result,
            client != null ? client.ipAddress() : null,
            detail,
            now));
  }

  /** 启用的币种的清单按代码字典序（设计 5.6 节：正文里的两个清单都先排序再写）。 */
  private static List<String> sorted(Set<String> enabledCurrencies) {
    return enabledCurrencies.stream().sorted().toList();
  }
}
