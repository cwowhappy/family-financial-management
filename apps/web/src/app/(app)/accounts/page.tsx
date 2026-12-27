import type { Metadata } from "next";
import { AccountManageList } from "@/features/accounts/components/AccountManageList";
import { currentLedgerId } from "@/features/ledger/server-api";
import { requireUser } from "@/lib/auth";
import type { AccountListResponse } from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "账户管理",
};

/**
 * 账户管理页（设计 4.1、4.3）：正常的账户和已归档的一栏都在这里，
 * 服务端一次取全（带 `includeArchived=true`），列表和归档的动作由
 * 客户端组件 `AccountManageList` 做。页面自己再要求一次登录
 * （页面要能独立于布局成立）；取数失败交给 Next 的错误边界。
 */
export default async function AccountsPage() {
  await requireUser();
  const ledgerId = await currentLedgerId();
  const accounts = await serverRequest<AccountListResponse>(
    `/ledgers/${ledgerId}/accounts?includeArchived=true`,
  );
  return <AccountManageList accounts={accounts} />;
}
