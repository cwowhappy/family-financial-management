import { LedgerOverview } from "@/features/ledger/components/LedgerOverview";
import { currentLedgerId } from "@/features/ledger/server-api";
import type { AccountListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

/**
 * 首页（设计 4.1）：账本的名称等由外壳放进上下文，概览的客户端组件自己读；
 * 账户的合计和列表是服务端取数：先取当前账本的标识，再取这个账本的账户
 * （带 `includeArchived` 取全是为了分清“从来没有过账户”和“账户都在、
 * 只是都归档了”，概览的列表只显示状态正常的，已归档的在账户管理里）。
 */
export default async function HomePage() {
  // 页面和布局是并行渲染的：布局里的登录检查还没把人转走，这里的取数就发出去了，
  // 没登录时会带着接口的 401 抛出一条错误（跳转仍然由布局完成，但服务端每次都
  // 打一条带堆栈的日志）。所以页面自己先要求已登录（`getCurrentUser` 按请求缓存，
  // 不会多查一次）；其它服务端取数的页面也是这么做的
  await requireUser();
  const ledgerId = await currentLedgerId();
  const accounts = await serverRequest<AccountListResponse>(
    `/ledgers/${ledgerId}/accounts?includeArchived=true`,
  );
  return <LedgerOverview accounts={accounts} />;
}
