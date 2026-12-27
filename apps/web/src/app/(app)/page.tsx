import { LedgerOverview } from "@/features/ledger/components/LedgerOverview";
import { currentLedgerId } from "@/features/ledger/server-api";
import type { AccountListResponse } from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

/**
 * 首页（设计 4.1）：账本的名称等由外壳放进上下文，概览的客户端组件自己读；
 * 账户的合计和列表是服务端取数：先取当前账本的标识，再取这个账本的账户
 * （不带 `includeArchived`，首页只列正常的账户，已归档的在账户管理里）。
 */
export default async function HomePage() {
  const ledgerId = await currentLedgerId();
  const accounts = await serverRequest<AccountListResponse>(
    `/ledgers/${ledgerId}/accounts`,
  );
  return <LedgerOverview accounts={accounts} />;
}
