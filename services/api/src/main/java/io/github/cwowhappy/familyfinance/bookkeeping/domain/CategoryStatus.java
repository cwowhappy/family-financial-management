package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/** 分类的状态（设计 3.2 节的 {@code categories.status}）。 */
public enum CategoryStatus {

  /** 正常：可以选择、记交易。 */
  ACTIVE,

  /** 隐藏：不再出现在选择的列表里，历史交易不受影响。 */
  HIDDEN
}
