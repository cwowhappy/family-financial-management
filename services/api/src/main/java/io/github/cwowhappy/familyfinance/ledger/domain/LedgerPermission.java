package io.github.cwowhappy.familyfinance.ledger.domain;

/** 权限矩阵（GR-05）里的操作，一个取值对应矩阵里的一行或一组相同的行（设计 1.3 节）。 */
public enum LedgerPermission {

  /** 读取账本里的数据。 */
  READ,

  /** 记账：收入、支出、转账、信用消费。 */
  RECORD_TRANSACTION,

  /** 修改、删除交易。 */
  MODIFY_TRANSACTION,

  /** 管理资金账户：增改、初始余额、归档、校准。 */
  MANAGE_ACCOUNT,

  /** 管理分类、标签。 */
  MANAGE_CATEGORY,

  /** 管理资产、借款、贷款、保单。 */
  MANAGE_ASSET,

  /** 管理周期账单、预算、收益计划。 */
  MANAGE_PLAN,

  /** 数据导入、导出。 */
  IMPORT_EXPORT,

  /** 查看报表。 */
  VIEW_REPORT,

  /** 增改成员档案。个人账本没有成员档案（Q-17 第 2 条）。 */
  MANAGE_MEMBER_PROFILE,

  /** 修改账本设置：启用的币种（FS-SET-01；F-005 的设计 1.3 节收窄——名称随家庭、本位币 M1 固定人民币、图标不做）。 */
  MANAGE_LEDGER_SETTINGS
}
