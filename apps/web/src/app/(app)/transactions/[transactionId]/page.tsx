import type { Metadata } from "next";
import { TransactionDetail } from "@/features/transactions/components/TransactionDetail";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import { firstParam } from "@/lib/query-params";
import type {
  AccountListResponse,
  CategoryListResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "流水详情",
};

/**
 * 流水详情页（设计 4.1、4.3）：一笔流水的详情、编辑和删除。标识从路径里取
 * （`PageProps` 生成的 `params` 是 Promise）；选项和分类一起并行取，交给
 * 客户端的 `TransactionDetail`。取不到这一笔（404、403）不吞错误，交给
 * Next 的错误边界；页面自己再要求一次登录（页面要能独立于布局成立）。
 * 列表把带回的地址放在 `?next=` 里（需求第 43 条），读第一个交给详情页，
 * 保存、删除成功后回到那里。
 */
export default async function TransactionDetailPage({
  params,
  searchParams,
}: PageProps<"/transactions/[transactionId]">) {
  const { transactionId } = await params;
  const { next } = await searchParams;
  await requireUser();
  const ledgerId = await currentLedgerId();
  const [transaction, accounts, categories] = await Promise.all([
    serverRequest<TransactionResponse>(
      `/ledgers/${ledgerId}/transactions/${transactionId}`,
    ),
    // 只取正常的账户（默认不带 includeArchived），已归档的由表单按这一笔的
    // 当前值补成“已归档”的选项（需求第 40 条）
    serverRequest<AccountListResponse>(`/ledgers/${ledgerId}/accounts`),
    serverRequest<CategoryListResponse>(`/ledgers/${ledgerId}/categories`),
  ]);
  return (
    <TransactionDetail
      transaction={transaction}
      accounts={accounts.items}
      categories={categories.items}
      next={firstParam(next)}
    />
  );
}
