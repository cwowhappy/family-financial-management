package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import java.time.Duration;

/**
 * 账号在锁定期里被尝试登录（FS-ACC-01 异常第 5 条）。
 *
 * <p>提示里给出还要等多少分钟，向上取整。
 */
public class AccountLockedException extends DomainException {

  /** 带剩余的锁定期构造。 */
  public AccountLockedException(Duration remaining) {
    super(
        AccountErrorCode.ACC_ACCOUNT_LOCKED, "尝试的次数太多，请 " + remainingMinutes(remaining) + " 分钟后再试");
  }

  /** 剩余的锁定期向上取整到分钟。 */
  private static long remainingMinutes(Duration remaining) {
    return (remaining.toMillis() + 59_999) / 60_000;
  }
}
