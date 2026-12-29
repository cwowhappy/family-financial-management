import type { CurrencyListResponse } from "@/lib/api/types.gen";

/**
 * 币种清单测试用的造数工厂（照 `features/transactions/test-fixtures.ts` 的
 * 做法）：`aCurrencyList` 原先在 `currency/api.test.ts` 和账户表单的测试里
 * 各有一份局部的实现（Task 9），收到这里共用。它只是造对象的纯函数，不渲染
 * 组件，和测试环境无关。
 *
 * 含 WEB-U64 的日元（0 位小数）；WEB-U53 的欧元故意不在清单里，测试顺带
 * 核对“字典里没有的币种只显示代码”。
 */

/** 造一份币种清单（接口契约：GET /currencies 的响应）。 */
export function aCurrencyList(): CurrencyListResponse {
  return {
    items: [
      {
        code: "CNY",
        name: "人民币",
        numericCode: "156",
        decimals: 2,
        symbol: "¥",
      },
      {
        code: "USD",
        name: "美元",
        numericCode: "840",
        decimals: 2,
        symbol: "$",
      },
      {
        code: "JPY",
        name: "日元",
        numericCode: "392",
        decimals: 0,
        symbol: "¥",
      },
    ],
  };
}
