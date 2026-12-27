package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.UUID;

/**
 * 交易所引用的分类的快照（设计 1.3 节）：跨聚合的检查需要的字段——类型、本金往来的标记、状态、所属账本。
 *
 * <p>领域服务不把分类的聚合拉进交易，快照由应用服务取了传入；类型和状态用已有的 {@code CategoryType}、{@code CategoryStatus}。
 */
public record CategorySnapshot(
    UUID id, UUID ledgerId, CategoryType type, boolean isPrincipalFlow, CategoryStatus status) {}
