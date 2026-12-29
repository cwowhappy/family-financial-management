package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账号安全的编排（设计 1.5 节）：手机号的绑定、解绑和找回密码的应用服务。
 *
 * <p>本任务只落清理的那一个方法（设计 5.8 节）：job 只编排，事务的边界在应用服务的 purge 方法上 （照 {@code AuditLogService.purgeExpired}
 * 的分工）。绑定、解绑和发码的编排在 Task 3 往这里加。
 */
@Service
public class AccountSecurityService {

  private final VerificationCodeRepository verificationCodes;

  private final RetentionProperties retention;

  public AccountSecurityService(
      VerificationCodeRepository verificationCodes, RetentionProperties retention) {
    this.verificationCodes = verificationCodes;
    this.retention = retention;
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
}
