package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDailyLimitReachedException;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsTooFrequentException;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 验证码发码前的三道配额核对和散列：绑定手机号（{@code AccountSecurityService}）和找回密码（{@code
 * PasswordResetService}）两条流程共用同一套规则和同一张表的计数——这正是抽成一个包内类的理由。
 */
final class VerificationCodeRules {

  private final VerificationCodeRepository verificationCodes;

  private final Clock clock;

  VerificationCodeRules(VerificationCodeRepository verificationCodes, Clock clock) {
    this.verificationCodes = verificationCodes;
    this.clock = clock;
  }

  /** 配额的三道核对（FS-ACC-01 异常第 7 条、需求第 7 条；设计 1.5 节第 2 步）：60 秒 → 每号每天 → 每用户每天。 */
  void checkQuotas(UUID userId, String blindIndex, Instant now) {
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
  static byte[] hmac(byte[] salt, String code) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(salt, "HmacSHA256"));
      return mac.doFinal(code.getBytes(StandardCharsets.UTF_8));
    } catch (Exception e) {
      throw new IllegalStateException("验证码的散列算不出来", e);
    }
  }
}
