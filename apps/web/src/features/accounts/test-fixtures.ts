import type {
  AccountListResponse,
  AccountResponse,
  AccountTotals,
} from "@/lib/api/types.gen";

/**
 * 账户测试用的造数工厂（Task 12 抽出）：`anAccount` 原先在首页账户列表、
 * 账本概览、首页和账户管理的测试里各有一份逐字相同的实现，收到这里共用。
 * 它只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

/** 造一个账户，缺省是一张正常的现金账户。 */
export function anAccount(
  overrides: Partial<AccountResponse> = {},
): AccountResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "钱包现金",
    type: "CASH",
    category: "CASH",
    currency: "CNY",
    icon: "cash",
    openingBalance: "0",
    openingDate: "2026-12-01",
    creditLimit: null,
    statementDay: null,
    dueDay: null,
    minPaymentRatio: null,
    status: "ACTIVE",
    sortOrder: 0,
    hasTransactions: false,
    balance: "0",
    // F-005 的折算余额（接口契约：响应侧必填、可空的标 null）
    baseBalance: null,
    baseBalanceAsOf: null,
    outstanding: null,
    usedCredit: null,
    availableCredit: null,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一个列表：顺序照接口给的（sortOrder 升序、创建时间升序），不再排。 */
export function anAccountList(...items: AccountResponse[]): AccountResponse[] {
  return items;
}

/** 造一个账户列表的响应（顺序照接口给的，不再排），合计缺省是 0。 */
export function anAccountListResponse(
  items: AccountResponse[] = [],
  totals: Partial<AccountTotals> = {},
): AccountListResponse {
  return {
    items,
    totals: {
      cashBalance: "0",
      creditOutstanding: "0",
      unconvertedAccountNames: [],
      ...totals,
    },
  };
}
