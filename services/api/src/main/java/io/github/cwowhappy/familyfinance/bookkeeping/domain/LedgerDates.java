package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 账本的时区（GR-26）和按它算的“今天”。
 *
 * <p>已经挪到 {@link BusinessDates}（F-004 决策 15：family 的成员档案判“出生日期不晚于今天”也要用它）， 这里只留转发，调用方不用改。
 */
public final class LedgerDates {

  /** 账本的时区（GR-26）：整个应用里所有账本都用它算业务日期。 */
  public static final ZoneId ZONE = BusinessDates.ZONE;

  private LedgerDates() {}

  /** 账本时区的“今天”：转调 {@link BusinessDates#today}。 */
  public static LocalDate today(Clock clock) {
    return BusinessDates.today(clock);
  }
}
