package io.github.cwowhappy.familyfinance.ledger.application.dto;

/**
 * 汇率查询响应里的依据（F-005 设计 2.3 节的 {@code basis}）：{@code ON_DATE} 是请求的那天正好有发布的行（同币种的分支也算）， {@code LATEST}
 * 是请求的那天没有、用了不晚于它的最新一行， {@code NONE} 是取不到（请求早于最早一条，或成对数据完全没有）——前端据此提示手动填写。
 *
 * <p>前两个取值和 {@code currency.application} 的 {@code RateBasis} 同名对应；{@code NONE} 是接口自己的取值—— 查询服务用空的
 * {@code Optional} 表示取不到（RateBasis 的约定：不在 currency.application 里造“没有”的取值）。
 */
public enum ExchangeRateBasis {
  /** 请求的那天有行（含同币种不查表的分支），生效日期就是请求日期。 */
  ON_DATE,

  /** 请求的那天没有行，用了不早于请求日期的最新一行。 */
  LATEST,

  /** 取不到汇率（请求早于最早一条，或这个币种对一条都没有），rate 和 rateDate 为空。 */
  NONE
}
