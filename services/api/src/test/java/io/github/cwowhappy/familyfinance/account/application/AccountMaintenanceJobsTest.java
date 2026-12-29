package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.infrastructure.JacksonAuditDetailSerializer;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.ObjectMapper;

/**
 * 定时清理任务的编排（设计 5.3 节）：任务把应用的当前时间交给三个应用服务，审计日志按 12 个月、 会话按 7 天、验证码按 1 天清理，三个任务都在凌晨的上海时间执行。
 *
 * <p>减去保留天数的算在应用服务的 purge 方法里（阈值 = 传入的“现在” 减配置的天数），所以服务用真的实现、只把 仓储换成替身——传给删除方法的阈值才断言得动： 审计是 {@code
 * now} 减 365 天、会话是 {@code now} 减 7 天、验证码是 {@code now} 减 1 天（写法和 PasswordResetServiceTest 一样）。落库的行为由
 * MaintenanceIntegrationTest 覆盖（ACC-D02、ACC-D03、VC-D03）。
 */
class AccountMaintenanceJobsTest {

  /** 用例里的“现在”。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  private RecordingAuditLogRepository auditLogs;

  private RecordingSessionRepository sessions;

  private RecordingVerificationCodeRepository verificationCodes;

  private AccountMaintenanceJobs jobs;

  @BeforeEach
  void setUp() {
    auditLogs = new RecordingAuditLogRepository();
    sessions = new RecordingSessionRepository();
    verificationCodes = new RecordingVerificationCodeRepository();
    RetentionProperties retention = new RetentionProperties(365, 7, 1);
    UuidV7Generator idGenerator = new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC));
    jobs =
        new AccountMaintenanceJobs(
            new AuditLogService(
                auditLogs,
                idGenerator,
                retention,
                new JacksonAuditDetailSerializer(new ObjectMapper())),
            new SessionService(sessions, idGenerator, retention),
            new AccountSecurityService(
                verificationCodes,
                retention,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Clock.fixed(T0, ZoneOffset.UTC)),
            Clock.fixed(T0, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("审计日志删 12 个月前的：传给仓储的阈值是 now 减 365 天，会话和验证码没有被清理")
  void auditPurgeUsesTwelveMonths() {
    jobs.purgeAuditLogs();

    assertThat(auditLogs.deletedBefore).isEqualTo(T0.minus(Duration.ofDays(365)));
    assertThat(sessions.deletedBefore).isNull();
    assertThat(verificationCodes.deletedBefore).isNull();
  }

  @Test
  @DisplayName("会话删结束超过 7 天的：传给仓储的阈值是 now 减 7 天，审计日志和验证码没有被清理")
  void sessionPurgeUsesSevenDays() {
    jobs.purgeEndedSessions();

    assertThat(sessions.deletedBefore).isEqualTo(T0.minus(Duration.ofDays(7)));
    assertThat(auditLogs.deletedBefore).isNull();
    assertThat(verificationCodes.deletedBefore).isNull();
  }

  @Test
  @DisplayName("验证码删过期超过 1 天的：传给仓储的阈值是 now 减 1 天，审计日志和会话没有被清理")
  void verificationCodePurgeUsesOneDay() {
    jobs.purgeExpiredVerificationCodes();

    assertThat(verificationCodes.deletedBefore).isEqualTo(T0.minus(Duration.ofDays(1)));
    assertThat(auditLogs.deletedBefore).isNull();
    assertThat(sessions.deletedBefore).isNull();
  }

  @Test
  @DisplayName("三个任务在凌晨执行，时区是上海（设计 5.3 节）")
  void jobsRunAtNightInShanghai() throws NoSuchMethodException {
    for (String methodName :
        List.of("purgeAuditLogs", "purgeEndedSessions", "purgeExpiredVerificationCodes")) {
      Scheduled scheduled =
          AccountMaintenanceJobs.class.getDeclaredMethod(methodName).getAnnotation(Scheduled.class);
      // cron 是“秒 分 时 …”：小时字段在凌晨（0 到 5 点）
      int hour = Integer.parseInt(scheduled.cron().split(" ")[2]);
      assertThat(hour).as("%s 执行的小时", methodName).isBetween(0, 5);
      assertThat(scheduled.zone()).as("%s 的时区", methodName).isEqualTo("Asia/Shanghai");
    }
  }

  /** 审计仓储的替身：只记下清理传入的阈值。 */
  private static final class RecordingAuditLogRepository implements AuditLogRepository {

    /** 删除传入的阈值，没清理过时为 null。 */
    private Instant deletedBefore;

    @Override
    public AuditLog save(AuditLog log) {
      throw new UnsupportedOperationException("清理任务只删不写");
    }

    @Override
    public int deleteCreatedBefore(Instant threshold) {
      this.deletedBefore = threshold;
      return 1;
    }
  }

  /** 会话仓储的替身：只记下清理传入的阈值。 */
  private static final class RecordingSessionRepository implements SessionRepository {

    /** 删除传入的阈值，没清理过时为 null。 */
    private Instant deletedBefore;

    @Override
    public Session save(Session session) {
      throw new UnsupportedOperationException("清理任务只删不写");
    }

    @Override
    public Optional<Session> findByTokenHash(byte[] tokenHash) {
      throw new UnsupportedOperationException("清理任务用不到按令牌查询");
    }

    @Override
    public List<Session> findUsableByUserId(UUID userId, Instant now) {
      throw new UnsupportedOperationException("清理任务用不到查会话列表");
    }

    @Override
    public Optional<Session> findByIdAndUserId(UUID id, UUID userId) {
      throw new UnsupportedOperationException("清理任务用不到按标识查询");
    }

    @Override
    public int revokeAllByUserId(UUID userId, Instant at) {
      throw new UnsupportedOperationException("清理任务用不到撤销");
    }

    @Override
    public int revokeOthers(UUID userId, UUID keepSessionId, Instant at) {
      throw new UnsupportedOperationException("清理任务用不到撤销");
    }

    @Override
    public int touch(UUID sessionId, Instant now) {
      throw new UnsupportedOperationException("清理任务用不到顺延");
    }

    @Override
    public int deleteEndedBefore(Instant threshold) {
      this.deletedBefore = threshold;
      return 1;
    }
  }

  /** 验证码仓储的替身：只记下清理传入的阈值。 */
  private static final class RecordingVerificationCodeRepository
      implements VerificationCodeRepository {

    /** 删除传入的阈值，没清理过时为 null。 */
    private Instant deletedBefore;

    @Override
    public VerificationCode save(VerificationCode code) {
      throw new UnsupportedOperationException("清理任务只删不写");
    }

    @Override
    public Optional<VerificationCode> findLatestUsable(
        String phoneBlindIndex, VerificationCodePurpose purpose, Instant now) {
      throw new UnsupportedOperationException("清理任务用不到按号码查询");
    }

    @Override
    public int consumeIfUsable(UUID id, Instant now) {
      throw new UnsupportedOperationException("清理任务用不到消费");
    }

    @Override
    public int recordFailedAttempt(UUID id, Instant now) {
      throw new UnsupportedOperationException("清理任务用不到计数");
    }

    @Override
    public int countSentByPhoneSince(String phoneBlindIndex, Instant since) {
      throw new UnsupportedOperationException("清理任务用不到配额计数");
    }

    @Override
    public int countSentByUserSince(UUID userId, Instant since) {
      throw new UnsupportedOperationException("清理任务用不到配额计数");
    }

    @Override
    public void deleteById(UUID id) {
      throw new UnsupportedOperationException("清理任务用不到补偿删行");
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
      this.deletedBefore = threshold;
      return 1;
    }
  }
}
