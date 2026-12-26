package io.github.cwowhappy.familyfinance.ledger.domain;

/** 账本的类型（数据模型 3.4 节；设计 3.2 节的 {@code ledgers.type}）。 */
public enum LedgerType {

  /** 个人账本：一个人记账，归属一个用户。 */
  PERSONAL,

  /** 家庭账本：一个家庭共用，归属一个家庭。 */
  FAMILY,

  /** 示例账本：新手引导用的单独账本，只有本人可见，不占用个人账本的名额（FS-SET-03）。 */
  SAMPLE
}
