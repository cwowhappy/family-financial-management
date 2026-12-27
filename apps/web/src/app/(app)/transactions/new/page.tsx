import type { Metadata } from "next";
import { RecordTransactionForm } from "@/features/transactions/components/RecordTransactionForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type {
  AccountListResponse,
  CategoryListResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "记一笔",
};

/** 查询参数重复出现时（`string[]`）按没传处理——注意流水列表页的 `pageOf`
 * 对数组取第一个，两处口径不统一是已知的，F-003 做查找筛选时统一。 */
function firstOf(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? undefined : value;
}

/**
 * 记一笔页（设计 4.1、4.3）：服务端并行取三个接口——账户、分类、记账的默认
 * 值（决策 07），账户只留状态正常的现金账户（需求第 25 条），作为属性交给
 * 客户端的表单；函数过不了 `"use client"` 的边界，这里只交可序列化的数据。
 * `?type=` 是 `income` 时进收入（缺省和别的值都按支出）、`?next=` 是成功后
 * 回去的站内路径、`?accountId=` 预选账户（表单里再核实在不在选项里）。
 * 页面自己再要求一次登录（页面要能独立于布局成立）；取数失败交给 Next 的
 * 错误边界。
 */
export default async function NewTransactionPage({
  searchParams,
}: PageProps<"/transactions/new">) {
  await requireUser();
  const { type, next, accountId } = await searchParams;
  const ledgerId = await currentLedgerId();
  const [accounts, categories, defaults] = await Promise.all([
    serverRequest<AccountListResponse>(`/ledgers/${ledgerId}/accounts`),
    serverRequest<CategoryListResponse>(`/ledgers/${ledgerId}/categories`),
    serverRequest<TransactionDefaultsResponse>(
      `/ledgers/${ledgerId}/transaction-defaults`,
    ),
  ]);
  return (
    <RecordTransactionForm
      accounts={accounts.items.filter(
        (account) => account.status === "ACTIVE" && account.category === "CASH",
      )}
      categories={categories.items}
      defaults={defaults}
      type={firstOf(type) === "income" ? "INCOME" : "EXPENSE"}
      next={firstOf(next)}
      accountId={firstOf(accountId)}
    />
  );
}
