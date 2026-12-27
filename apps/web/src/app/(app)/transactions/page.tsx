import type { Metadata } from "next";
import { TransactionList } from "@/features/transactions/components/TransactionList";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type { TransactionListResponse } from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "流水",
};

/** `?page=` 不是正整数时按第一页处理（设计 4.2）。 */
function pageOf(value: string | string[] | undefined): number {
  const first = Array.isArray(value) ? value[0] : value;
  return first && /^\d+$/.test(first) && Number(first) > 0 ? Number(first) : 1;
}

/**
 * 流水列表页（设计 4.1、4.2）：服务端取数——先取当前账本的标识，再取这个
 * 账本的流水（每页 50 条是页面定的，接口的默认是 20、上限 100）；可以带
 * `?accountId=` 看一个账户的流水（转账两头任一是这个账户的都在列表里）。
 * 页面自己再要求一次登录（页面要能独立于布局成立）；取数失败交给 Next 的
 * 错误边界。
 */
export default async function TransactionsPage({
  searchParams,
}: PageProps<"/transactions">) {
  await requireUser();
  const { page, accountId } = await searchParams;
  const pageNumber = pageOf(page);
  const accountIdFilter = Array.isArray(accountId) ? accountId[0] : accountId;
  const ledgerId = await currentLedgerId();
  const query = new URLSearchParams({
    page: String(pageNumber),
    pageSize: "50",
  });
  if (accountIdFilter) {
    query.set("accountId", accountIdFilter);
  }
  const list = await serverRequest<TransactionListResponse>(
    `/ledgers/${ledgerId}/transactions?${query.toString()}`,
  );
  return <TransactionList list={list} accountId={accountIdFilter} />;
}
