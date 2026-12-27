import type { TagListResponse, TagResponse } from "@/lib/api/types.gen";

/**
 * 标签测试用的造数工厂（照 `features/categories/test-fixtures.ts` 的
 * `aCategory` 写）：它只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

/** 造一个标签，缺省是「可报销」。 */
export function aTag(overrides: Partial<TagResponse> = {}): TagResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c80",
    name: "可报销",
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一个标签列表的响应（顺序照接口给的：按名称排，前端不再排）。 */
export function aTagList(...items: TagResponse[]): TagListResponse {
  return { items };
}
