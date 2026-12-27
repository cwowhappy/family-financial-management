import "server-only";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { serverRequest } from "@/lib/server-request";

/**
 * **只在服务端组件里用**：本模块引了 `server-request`，它读请求的 Cookie
 * （`next/headers`）。开头的 `import "server-only"`（照 `lib/auth.ts` 的写法）
 * 让客户端模块引入它在构建期就报错，不靠注释守。服务端页面（首页、账户管理、
 * 流水等）都从这里取当前账本的标识。
 */

/**
 * 当前账本的标识（设计 4.3）：取账本列表里标成当前的那一项。
 *
 * 应用外壳的布局已经保证当前账本存在（取不到时它渲染 NoLedger），
 * 这里再取不到是程序错误：直接抛错，不要静默回退到列表的第一项。
 */
export async function currentLedgerId(): Promise<string> {
  const ledgers = await serverRequest<LedgerListResponse>("/ledgers");
  const current = ledgers.items.find(
    (ledger) => ledger.id === ledgers.currentLedgerId,
  );
  if (!current) {
    throw new Error(
      `当前账本不存在：账本列表里没有 currentLedgerId（${ledgers.currentLedgerId}）对应的账本`,
    );
  }
  return ledgers.currentLedgerId;
}
