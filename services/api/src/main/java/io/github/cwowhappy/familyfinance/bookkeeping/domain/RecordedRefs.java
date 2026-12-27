package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.UUID;

/**
 * 最近一笔记账引用的账户和分类（决策 07，设计 1.3 节）：由 {@code TransactionRepository.findLastRecorded}
 * 从最近的一笔交易里取出，给记账表单的默认值用。账户是收入支出用的资金账户（转账是转出账户）， 分类只在收入支出上有，转账时为 {@code null}。
 */
public record RecordedRefs(UUID accountId, UUID categoryId) {}
