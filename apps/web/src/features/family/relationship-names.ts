import type { MemberProfileRequest } from "@/lib/api/types.gen";

/**
 * “与本人关系”的中文（设计 4.3 的成员档案、4.4 的加入页都用）：六个取值的
 * 中文名和下拉的选项。纯函数、不加 `"use client"`——和 `invitation-code.ts`
 * 一样的理由：被服务端的页面（加入页）引用时，客户端组件文件里的导出服务端
 * 拿不到。
 */

/** 与本人关系的取值（接口 2.3）。 */
export type Relationship = NonNullable<MemberProfileRequest["relationship"]>;

/** 六个取值的中文。 */
export const RELATIONSHIP_LABELS: Record<Relationship, string> = {
  SELF: "本人",
  SPOUSE: "配偶",
  CHILD: "子女",
  PARENT: "父母",
  SIBLING: "兄弟姐妹",
  OTHER: "其他",
};

/** 关系的中文；不认识的键原样显示，不让页面崩。 */
export function relationshipLabel(relationship: string): string {
  return RELATIONSHIP_LABELS[relationship as Relationship] ?? relationship;
}

/** “与本人关系”下拉的选项（新增、编辑档案和加入页的新建档案共用）。 */
export const RELATIONSHIP_OPTIONS: { value: Relationship; label: string }[] = (
  Object.keys(RELATIONSHIP_LABELS) as Relationship[]
).map((value) => ({ value, label: RELATIONSHIP_LABELS[value] }));
