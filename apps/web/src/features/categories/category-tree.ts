import type { CategoryResponse } from "@/lib/api/types.gen";

/**
 * 分类的类型（接口契约没有给类型单独命名，内联在 `CategoryResponse.type`
 * 里）：从生成的类型里取，随契约走（照 `account-icons.tsx` 的做法）。
 */
export type CategoryTypeValue = CategoryResponse["type"];

/** 分类树上的一个节点：分类本身加它的下级。 */
export interface CategoryNode {
  category: CategoryResponse;
  children: CategoryNode[];
}

/** 同级按 `sortOrder` 排，相同时按 `id` 排（设计 4.2 节）。 */
const bySortOrderThenId = (a: CategoryResponse, b: CategoryResponse): number =>
  a.sortOrder - b.sortOrder || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);

/**
 * 把分类的列表排成树（设计 4.2 节）：传了类型只留那一类；一级的在前
 * （按 `sortOrder` 再按 `id`），下级嵌在 `children` 里、同级同样的排序；
 * 父分类不在列表里的（理论上不会）当一级处理，不丢。
 */
export function buildCategoryTree(
  categories: CategoryResponse[],
  type?: CategoryTypeValue,
): CategoryNode[] {
  const inScope = type
    ? categories.filter((category) => category.type === type)
    : categories;
  const byId = new Map<string, CategoryResponse>(
    inScope.map((category) => [category.id, category]),
  );
  const childrenOf = new Map<string | null, CategoryResponse[]>();
  for (const category of inScope) {
    const parentKey =
      category.parentId !== null && byId.has(category.parentId)
        ? category.parentId
        : null;
    const siblings = childrenOf.get(parentKey) ?? [];
    siblings.push(category);
    childrenOf.set(parentKey, siblings);
  }
  const build = (parentId: string | null): CategoryNode[] =>
    (childrenOf.get(parentId) ?? [])
      .sort(bySortOrderThenId)
      .map((category) => ({ category, children: build(category.id) }));
  return build(null);
}

/** 摊平成深度优先的列表：一级的 `depth` 是 0，往下逐级加一。 */
export function flattenTree(
  nodes: CategoryNode[],
): { category: CategoryResponse; depth: number }[] {
  const flat: { category: CategoryResponse; depth: number }[] = [];
  const walk = (list: CategoryNode[], depth: number): void => {
    for (const node of list) {
      flat.push({ category: node.category, depth });
      walk(node.children, depth + 1);
    }
  };
  walk(nodes, 0);
  return flat;
}

/**
 * 选中的分类和它们的全部下级的标识（含已隐藏的下级——展开和合并的排除
 * 都不能漏掉它们）；选中的标识不在列表里时也原样放在结果里。
 */
export function descendantIds(
  categories: CategoryResponse[],
  ids: readonly string[],
): Set<string> {
  const childrenOf = new Map<string, string[]>();
  for (const category of categories) {
    if (category.parentId === null) {
      continue;
    }
    const siblings = childrenOf.get(category.parentId) ?? [];
    siblings.push(category.id);
    childrenOf.set(category.parentId, siblings);
  }
  const result = new Set<string>();
  const pending = [...ids];
  while (pending.length > 0) {
    const id = pending.pop();
    if (id === undefined || result.has(id)) {
      continue;
    }
    result.add(id);
    pending.push(...(childrenOf.get(id) ?? []));
  }
  return result;
}

/** 选项的标签：每级一个全角空格（`\u3000`）加在名称前面。 */
export function indentLabel(depth: number, name: string): string {
  return "\u3000".repeat(Math.max(depth, 0)) + name;
}
