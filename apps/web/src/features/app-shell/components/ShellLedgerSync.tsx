"use client";

import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef } from "react";
import { fetchLedgers } from "@/features/ledger/api";
import { useCurrentLedger } from "./current-ledger";

/**
 * 站内导航之后的账本核对（设计 4.6，WEB-U46）：布局段跨导航复用，被移除的
 * 成员（或在别处切换了账本的用户）站内导航时，页面段按新的账本取数、页头还
 * 停在旧的账本上。这里在每次导航（跨路由的、只改查询串的）和整页加载之后取
 * 一次账本列表，和上下文里的当前账本比：不一致就刷新一次，让布局重新取数——
 * 页头按新的账本渲染，回退的提示照旧由 `LedgerFallbackNotice` 盯布局交来的
 * `fellBackToPersonal` 弹。取数失败忽略（下一次导航再核），不提示。
 *
 * 刷新之后上下文更新成一致时把“这一轮已经刷过”复位；刷新解决不了的不一致
 * （下一次导航取来的还是不一样）本轮不再调第二次，防循环——页头会一直停在旧的
 * 账本上，直到下一次取来一致的导航或整页加载。取数失败和这些情况都不提示：
 * 页头错一下无害，被移除的成员拿旧账本的标识去写接口会被接口拒绝（403），不会
 * 记错账本。
 */
export function ShellLedgerSync() {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const ledger = useCurrentLedger();
  const refreshed = useRef(false);

  useEffect(() => {
    let cancelled = false;
    fetchLedgers()
      .then((ledgers) => {
        if (cancelled) return;
        if (ledgers.currentLedgerId === ledger.id) {
          refreshed.current = false;
          return;
        }
        if (refreshed.current) return;
        refreshed.current = true;
        router.refresh();
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [pathname, searchParams, ledger.id, router]);

  return null;
}
