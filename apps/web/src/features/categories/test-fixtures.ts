import type { CategoryResponse } from "@/lib/api/types.gen";

/**
 * 分类测试用的造数工厂（照 `features/transactions/test-fixtures.ts` 的
 * `aCategory` 那样写）：它只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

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
