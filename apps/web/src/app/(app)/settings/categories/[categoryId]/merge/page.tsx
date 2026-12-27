import type { Metadata } from "next";
import { MergeForm } from "@/features/categories/components/MergeForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import type { CategoryListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "合并分类",
};

/**
 * 合并分类页（设计 4.1、4.3）：来源的标识从路径里取（`PageProps` 生成的
 * `params` 是 Promise）。取带已隐藏的整份列表从里面找来源（已隐藏的分类
 * 也能合并，管理页的已隐藏一栏有入口）；取不到（别的账本的、已经不存在的）
 * 不吞错误，抛出带说明的 Error 交给 Next 的错误边界。页面自己再要求一次
 * 登录（页面要能独立于布局成立）。
 */
export default async function MergeCategoryPage({
  params,
}: PageProps<"/settings/categories/[categoryId]/merge">) {
  const { categoryId } = await params;
  await requireUser();
  const ledgerId = await currentLedgerId();
  const categories = await serverRequest<CategoryListResponse>(
    `/ledgers/${ledgerId}/categories?includeHidden=true`,
  );
  const source = categories.items.find((item) => item.id === categoryId);
  if (!source) {
    throw new Error(
      `找不到分类（${categoryId}）：它可能不在当前账本里，或已经被删除`,
    );
  }
  return <MergeForm source={source} categories={categories.items} />;
}
