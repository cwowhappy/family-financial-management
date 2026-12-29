package io.github.cwowhappy.familyfinance.currency.application;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 解析好的一条汇率（设计 1.2.3 节的 {@code ResolvedRate}）：值、实际对应的日期和依据。 {@code asOfDate}
 * 可能早于请求日期——那天没有发布的行，用了最新一行（GR-14 的 顶替）。折算的消费方（余额、记账、转账）拿 {@code rate} 算数，拿 {@code asOfDate} 标折算日期。
 */
public record ResolvedRate(BigDecimal rate, LocalDate asOfDate, RateBasis basis) {}
