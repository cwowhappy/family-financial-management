package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/** 资金账户的状态（FS-ACT-04）：正常、已归档。 */
public enum AccountStatus {
  /** 正常。 */
  ACTIVE,
  /** 已归档。归档的账户不再出现在默认的列表里，但它的余额仍计入合计、流水照常能查（ACT-I42）。 */
  ARCHIVED
}
