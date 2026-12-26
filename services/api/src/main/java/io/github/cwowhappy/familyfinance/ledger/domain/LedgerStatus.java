package io.github.cwowhappy.familyfinance.ledger.domain;

/** 账本的状态（数据模型 3.4 节；设计 3.2 节的 {@code ledgers.status}）。已删除是逻辑删除，行还留着。 */
public enum LedgerStatus {

  /** 正常。 */
  ACTIVE,

  /** 已删除：不占用“每个用户最多一个正常的个人账本”的名额（BR-02）。 */
  DELETED
}
