import { LedgerOverview } from "@/features/ledger/components/LedgerOverview";
import { currentLedger } from "@/features/ledger/server-api";
import type { AccountListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

/**
 * 首页（设计 4.1、4.8）：当前账本那一项和账户的合计、列表都是服务端取数，
 * 经属性交给概览的客户端组件（当前账本的类型在这里决定显示；后面的任务还
 * 要按它决定有没有“成员”一类的条件）。账户带 `includeArchived` 取全是为了
 * 分清“从来没有过账户”和“账户都在、只是都归档了”，概览的列表只显示状态
 * 正常的，已归档的在账户管理里。
 */
export default async function HomePage() {
  // 页面和布局是并行渲染的：布局里的登录检查还没把人转走，这里的取数就发出去了，
  // 没登录时会带着接口的 401 抛出一条错误（跳转仍然由布局完成，但服务端每次都
  // 打一条带堆栈的日志）。所以页面自己先要求已登录（`getCurrentUser` 按请求缓存，
  // 不会多查一次）；其它服务端取数的页面也是这么做的
  await requireUser();
  const ledger = await currentLedger();
  const accounts = await serverRequest<AccountListResponse>(
    `/ledgers/${ledger.id}/accounts?includeArchived=true`,
  );
  return <LedgerOverview accounts={accounts} ledger={ledger} />;
}
