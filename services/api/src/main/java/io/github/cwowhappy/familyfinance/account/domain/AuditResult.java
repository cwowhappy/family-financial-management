package io.github.cwowhappy.familyfinance.account.domain;

/** 审计日志的结果（安全设计第 10 章）。 */
public enum AuditResult {
  /** 动作成功。 */
  SUCCESS,

  /** 动作失败。 */
  FAILURE
}
