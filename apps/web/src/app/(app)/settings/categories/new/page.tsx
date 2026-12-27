import type { Metadata } from "next";
import { CategoryForm } from "@/features/categories/components/CategoryForm";
import type { CategoryTypeValue } from "@/features/categories/category-tree";
import { currentLedgerId } from "@/features/ledger/server-api";
import type { CategoryListResponse } from "@/lib/api/types.gen";
import { firstParam } from "@/lib/query-params";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "新增分类",
};

/** `?type=` 只认接口的两个类型，别的值按默认的支出处理（设计 4.1）。 */
function typeOf(value: string | undefined): CategoryTypeValue {
  return value === "INCOME" ? "INCOME" : "EXPENSE";
}

/**
 * 新增分类页（设计 4.1、4.2）：`?type=` 指定类型，缺省支出。取这个账本的
 * 分类（不带 `includeHidden`，状态正常的分类才够格当父分类的选项）交给
 * 表单。页面自己再要求一次登录（页面要能独立于布局成立）。
 */
export default async function NewCategoryPage({
  searchParams,
}: PageProps<"/settings/categories/new">) {
  await requireUser();
  const { type } = await searchParams;
  const ledgerId = await currentLedgerId();
  const categories = await serverRequest<CategoryListResponse>(
    `/ledgers/${ledgerId}/categories`,
  );
  return (
    <CategoryForm
      mode="create"
      categories={categories.items}
      initialType={typeOf(firstParam(type))}
    />
  );
}
