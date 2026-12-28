import type { MemberProfileResponse } from "@/lib/api/types.gen";

/**
 * 成员档案按姓名的拼音排（设计 4.7）：记账表单、编辑表单和流水筛选栏的
 * “成员”选项共用这一个排法（`Intl.Collator("zh-CN")` 的 `compare`），
 * 不要在组件里各写一遍。接口给的顺序是创建时间序，这里重排、不改传入的数组。
 */
export function sortProfilesByName(
  profiles: MemberProfileResponse[],
): MemberProfileResponse[] {
  const collator = new Intl.Collator("zh-CN");
  return [...profiles].sort((a, b) => collator.compare(a.name, b.name));
}
