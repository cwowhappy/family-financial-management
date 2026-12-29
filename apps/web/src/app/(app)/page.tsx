import { LedgerOverview } from "@/features/ledger/components/LedgerOverview";
import { currentLedger } from "@/features/ledger/server-api";
import type {
  AccountListResponse,
  CurrencyListResponse,
} from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

/**
 * 首页（设计 4.1、4.8、4.10）：当前账本那一项、账户的合计与列表、币种清单
 * 都是服务端取数，经属性交给概览的客户端组件（当前账本的类型在这里决定显示；
 * 后面的任务还要按它决定有没有“成员”一类的条件）。账户带 `includeArchived`
 * 取全是为了分清“从来没有过账户”和“账户都在、只是都归档了”，概览的列表
 * 只显示状态正常的，已归档的在账户管理里。
 *
 * 多取一份币种清单（F-005 更正 3）：概览要显示币种的中文名，而它虽是客户端
 * 组件、首页是服务端渲染的，客户端的模块级字典在服务端那一遍恒为空——清单
 * 由页面取好传进来，一次请求是设计 4.10“币种清单”的口径。
 */
export default async function HomePage() {
  // 页面和布局是并行渲染的：布局里的登录检查还没把人转走，这里的取数就发出去了，
  // 没登录时会带着接口的 401 抛出一条错误（跳转仍然由布局完成，但服务端每次都
  // 打一条带堆栈的日志）。所以页面自己先要求已登录（`getCurrentUser` 按请求缓存，
  // 不会多查一次）；其它服务端取数的页面也是这么做的
  await requireUser();
  const ledger = await currentLedger();
  const [accounts, currencies] = await Promise.all([
    serverRequest<AccountListResponse>(
      `/ledgers/${ledger.id}/accounts?includeArchived=true`,
    ),
    serverRequest<CurrencyListResponse>("/currencies"),
  ]);
  return (
    <LedgerOverview
      accounts={accounts}
      ledger={ledger}
      currencies={currencies.items}
    />
  );
}
