import type {
  CategoryResponse,
  TransactionListResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";

/**
 * 流水测试用的造数工厂（照 `features/accounts/test-fixtures.ts` 的做法）：
 * 它只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

/** 造一笔流水，缺省是现金账户上的一笔支出（分类“餐饮”）。 */
export function aTransaction(
  overrides: Partial<TransactionResponse> = {},
): TransactionResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
    ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    type: "EXPENSE",
    amount: "12.50",
    baseAmount: "12.50",
    currency: "CNY",
    exchangeRate: "1",
    transactionDate: "2026-12-20",
    accountId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    accountName: "钱包现金",
    categoryId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70",
    categoryName: "餐饮",
    toAccountId: null,
    toAccountName: null,
    memberProfileId: null,
    memberProfileName: null,
    principalAmount: null,
    isPrincipalFlow: false,
    note: null,
    source: "MANUAL",
    // F-005 的多币种字段（接口契约：响应侧必填、可空的标 null）
    settledAmount: null,
    exchangeRateSource: "AUTO",
    feeTransactionId: null,
    toCurrency: null,
    toAmount: null,
    toExchangeRate: null,
    toBaseAmount: null,
    conversionRate: null,
    relatedTransactionId: null,
    createdAt: "2026-12-20T12:00:00Z",
    updatedAt: "2026-12-20T12:00:00Z",
    ...overrides,
  };
}

/**
 * 造一个列表的响应：顺序照接口给的（前端不再排），缺省第一页、每页 50、
 * 没有筛选时两个合计都是 0（接口把 0 输出成两位小数）。
 */
export function aTransactionListResponse(
  items: TransactionResponse[],
  page = 1,
  pageSize = 50,
  total = items.length,
  incomeTotal = "0.00",
  expenseTotal = "0.00",
): TransactionListResponse {
  return { items, page, pageSize, total, incomeTotal, expenseTotal };
}

/** 造一个分类，缺省是一级、状态正常的自定义支出分类。 */
export function aCategory(
  overrides: Partial<CategoryResponse> = {},
): CategoryResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70",
    type: "EXPENSE",
    parentId: null,
    name: "餐饮",
    icon: null,
    isPreset: false,
    isPassiveIncome: false,
    isPrincipalFlow: false,
    sortOrder: 0,
    status: "ACTIVE",
    ...overrides,
  };
}
