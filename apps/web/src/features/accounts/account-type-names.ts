import type { AccountTypeValue } from "./account-icons";

/**
 * 账户类型的中文名（FS-ACT-01）：首页的账户列表和添加、编辑账户的表单
 * （Task 12）共用。类型是穷尽的联合，映射表照类型写全，漏一个编译不过；
 * 不会出现没有的取值，不写回退。
 */
export const ACCOUNT_TYPE_NAMES: Record<AccountTypeValue, string> = {
  CASH: "现金",
  DEBIT_CARD: "储蓄卡",
  THIRD_PARTY: "第三方支付",
  STORED_VALUE: "储值卡",
  CREDIT_CARD: "信用卡",
};
