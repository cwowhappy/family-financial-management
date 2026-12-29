package io.github.cwowhappy.familyfinance.currency.application;

/**
 * 解析出的汇率的依据（设计 2.3 节的 {@code basis}）： {@code ON_DATE} 是请求的那天正好有发布的行（同币种的分支也算——它的 {@code asOfDate}
 * 就是请求日期）； {@code LATEST} 是请求的那天没有、用了不晚于它的最新一行（周末顶替是常态路径，GR-14、GR-15）。 接口层在 Task 7 才把它输出；取不到汇率不在
 * 这里造第四个取值——用 {@code Optional} 为空表示。
 */
public enum RateBasis {
  /** 请求的那天有行（含同币种不查表的分支），生效日期就是请求日期。 */
  ON_DATE,

  /** 请求的那天没有行，用了不早于请求日期的最新一行。 */
  LATEST
}
