import type { Metadata } from "next";
import { CategoryForm } from "@/features/categories/components/CategoryForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import type { CategoryListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "编辑分类",
};

/**
 * 编辑分类页（设计 4.1、4.3）：分类的标识从路径里取（`PageProps` 生成的
 * `params` 是 Promise）。接口没有单个分类的 GET，取带已隐藏的整份列表
 * （已隐藏的也能编辑）从里面找这一个；取不到（别的账本的、已经不存在的）
 * 不吞错误，抛出带说明的 Error 交给 Next 的错误边界。页面自己再要求一次
 * 登录（页面要能独立于布局成立）。
 */
export default async function EditCategoryPage({
  params,
}: PageProps<"/settings/categories/[categoryId]/edit">) {
  const { categoryId } = await params;
  await requireUser();
  const ledgerId = await currentLedgerId();
  const categories = await serverRequest<CategoryListResponse>(
    `/ledgers/${ledgerId}/categories?includeHidden=true`,
  );
  const category = categories.items.find((item) => item.id === categoryId);
  if (!category) {
    throw new Error(
      `找不到分类（${categoryId}）：它可能不在当前账本里，或已经被删除`,
    );
  }
  return (
    <CategoryForm
      mode="edit"
      category={category}
      categories={categories.items}
    />
  );
}
