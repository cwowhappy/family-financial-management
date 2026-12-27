package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 交易所引用的资金账户的快照（设计 1.3 节）：跨聚合的检查需要的字段——类型、状态、币种、期初日期、所属账本。
 *
 * <p>领域服务不把账户的聚合拉进交易，快照由应用服务取了传入；转换成它的类型和状态用 Task 1 的 {@code AccountType}、{@code AccountStatus}。
 */
public record AccountSnapshot(
    UUID id,
    UUID ledgerId,
    AccountType type,
    AccountStatus status,
    String currency,
    LocalDate openingDate) {}
