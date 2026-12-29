package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 交易汇率的来源（需求 23；设计 1.4.1 节）：说明 {@code exchange_rate} 列的值从哪里来——
 * 系统按交易日期自动取的为自动，用户在表单上改过的为手动（手动只作用于当笔，BR-14）。
 *
 * <p>和交易的来源 {@link TransactionSource}（MANUAL、RECURRING_BILL……FX_GAIN_LOSS）是两组不同的东西：
 * 那一组说明这笔交易从哪个入口进来，这一组只说明汇率的值谁给的。
 */
public enum ExchangeRateSource {

  /** 自动：系统按交易日期取的汇率（同币种是 1，不查表）。 */
  AUTO,

  /** 手动：用户改过的汇率，只作用于这一笔、不进汇率表（BR-14）。 */
  MANUAL
}
