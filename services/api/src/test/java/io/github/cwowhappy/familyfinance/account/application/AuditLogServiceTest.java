package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 审计日志应用服务的家庭动作（F-004 决策 11，安全与隐私规范第 7 章）：五个方法各记一条对应的动作， 结果成功、对象是家庭的标识、用户标识和地址原样带上。
 *
 * <p>仓储、标识生成器和保留期限的配置用 Mockito 替身，不连数据库；用 {@code ArgumentCaptor} 取 {@code save} 收到的聚合来断言（照 {@code
 * TagServiceTest} 的做法）。
 */
class AuditLogServiceTest {

  /** 用例里的“现在”：固定的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-28T02:00:00Z");

  private static final UUID USER = UUID.randomUUID();

  private static final UUID FAMILY = UUID.randomUUID();

  private static final UUID LOG_ID = UUID.randomUUID();

  private static final ClientInfo CLIENT = new ClientInfo("192.0.2.1", "测试的客户端");

  private final AuditLogRepository auditLogs = mock(AuditLogRepository.class);

  private final UuidV7Generator idGenerator = mock(UuidV7Generator.class);

  private final RetentionProperties retention = mock(RetentionProperties.class);

  private AuditLogService service;

  @BeforeEach
  void setUp() {
    service = new AuditLogService(auditLogs, idGenerator, retention);
    when(idGenerator.next()).thenReturn(LOG_ID);
    when(auditLogs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  @Test
  @DisplayName("生成邀请：记 FAMILY_INVITATION_CREATED，对象是家庭的标识，结果成功")
  void recordFamilyInvitationCreatedLogsInvitationCreatedOnFamily() {
    // 决策 11：生成邀请写审计日志
    service.recordFamilyInvitationCreated(USER, FAMILY, CLIENT, T0);

    AuditLog saved = savedAuditLog();
    assertThat(saved.getAction()).isEqualTo(AuditAction.FAMILY_INVITATION_CREATED);
    assertThat(saved.getTarget()).isEqualTo(FAMILY.toString());
    assertThat(saved.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(saved.getUserId()).isEqualTo(USER);
    assertThat(saved.getIpAddress()).isEqualTo(CLIENT.ipAddress());
    assertThat(saved.getCreatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("成员加入：记 FAMILY_MEMBER_JOINED，对象是家庭的标识，结果成功")
  void recordFamilyMemberJoinedLogsMemberJoinedOnFamily() {
    // 决策 11：成员加入是访问家庭数据的开始，也记一条
    service.recordFamilyMemberJoined(USER, FAMILY, CLIENT, T0);

    AuditLog saved = savedAuditLog();
    assertThat(saved.getAction()).isEqualTo(AuditAction.FAMILY_MEMBER_JOINED);
    assertThat(saved.getTarget()).isEqualTo(FAMILY.toString());
    assertThat(saved.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(saved.getUserId()).isEqualTo(USER);
    assertThat(saved.getIpAddress()).isEqualTo(CLIENT.ipAddress());
  }

  @Test
  @DisplayName("移除成员：记 FAMILY_MEMBER_REMOVED，对象是家庭的标识，结果成功")
  void recordFamilyMemberRemovedLogsMemberRemovedOnFamily() {
    // 决策 11：移除成员写审计日志
    service.recordFamilyMemberRemoved(USER, FAMILY, CLIENT, T0);

    AuditLog saved = savedAuditLog();
    assertThat(saved.getAction()).isEqualTo(AuditAction.FAMILY_MEMBER_REMOVED);
    assertThat(saved.getTarget()).isEqualTo(FAMILY.toString());
    assertThat(saved.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(saved.getUserId()).isEqualTo(USER);
    assertThat(saved.getIpAddress()).isEqualTo(CLIENT.ipAddress());
  }

  @Test
  @DisplayName("转让管理员：记 FAMILY_ADMIN_TRANSFERRED，对象是家庭的标识，结果成功")
  void recordFamilyAdminTransferredLogsAdminTransferredOnFamily() {
    // 决策 11：转让管理员写审计日志
    service.recordFamilyAdminTransferred(USER, FAMILY, CLIENT, T0);

    AuditLog saved = savedAuditLog();
    assertThat(saved.getAction()).isEqualTo(AuditAction.FAMILY_ADMIN_TRANSFERRED);
    assertThat(saved.getTarget()).isEqualTo(FAMILY.toString());
    assertThat(saved.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(saved.getUserId()).isEqualTo(USER);
    assertThat(saved.getIpAddress()).isEqualTo(CLIENT.ipAddress());
  }

  @Test
  @DisplayName("解散家庭：记 FAMILY_DISSOLVED，对象是家庭的标识，结果成功")
  void recordFamilyDissolvedLogsDissolvedOnFamily() {
    // 决策 11：解散家庭写审计日志
    service.recordFamilyDissolved(USER, FAMILY, CLIENT, T0);

    AuditLog saved = savedAuditLog();
    assertThat(saved.getAction()).isEqualTo(AuditAction.FAMILY_DISSOLVED);
    assertThat(saved.getTarget()).isEqualTo(FAMILY.toString());
    assertThat(saved.getResult()).isEqualTo(AuditResult.SUCCESS);
    assertThat(saved.getUserId()).isEqualTo(USER);
    assertThat(saved.getIpAddress()).isEqualTo(CLIENT.ipAddress());
  }

  /** save 收到的那一条审计日志。 */
  private AuditLog savedAuditLog() {
    ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
    verify(auditLogs).save(captor.capture());
    return captor.getValue();
  }
}
