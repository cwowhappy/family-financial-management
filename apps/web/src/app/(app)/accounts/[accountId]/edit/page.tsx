import type { Metadata } from "next";
import { AccountForm } from "@/features/accounts/components/AccountForm";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type { AccountResponse } from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "编辑账户",
};

/**
 * 编辑账户页（设计 4.1、4.3）：账户的标识从路径里取（`PageProps` 生成的
 * `params` 是 Promise），当前账本的标识从服务端取，再取这一笔账户交给表单。
 * 取不到账户（404、403）不吞错误，交给 Next 的错误边界；页面自己再要求
 * 一次登录（页面要能独立于布局成立）。
 */
export default async function EditAccountPage({
  params,
}: PageProps<"/accounts/[accountId]/edit">) {
  const { accountId } = await params;
  await requireUser();
  const ledgerId = await currentLedgerId();
  const account = await serverRequest<AccountResponse>(
    `/ledgers/${ledgerId}/accounts/${accountId}`,
  );
  return <AccountForm mode="edit" account={account} />;
}
