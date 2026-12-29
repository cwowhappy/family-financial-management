package io.github.cwowhappy.familyfinance.ledger.application.dto;

import java.util.List;

/**
 * 一个币种在账本里的在用情况（F-005 的设计 1.7 节）：账本设置停用币种被拒时， {@code SET_CURRENCY_IN_USE} 的明细要带是哪些账户在用（含已归档的账户，需求第
 * 10 条）。
 *
 * @param currencyCode 币种的代码
 * @param accountNames 在用这个币种的账户名，按账户列表的次序
 */
public record CurrencyUsage(String currencyCode, List<String> accountNames) {}
