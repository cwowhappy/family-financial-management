"use client";

import { createContext, useContext, type ReactNode } from "react";
import type { LedgerResponse } from "@/lib/api/types.gen";

/**
 * 当前账本的上下文：布局在服务端取好当前账本，经 AppShell 放进上下文，
 * 页面里的客户端组件（首页的账本概览等）从这里读，不再各自取数。
 */

const CurrentLedgerContext = createContext<LedgerResponse | null>(null);

export function CurrentLedgerProvider({
  ledger,
  children,
}: {
  ledger: LedgerResponse;
  children: ReactNode;
}) {
  return (
    <CurrentLedgerContext.Provider value={ledger}>
      {children}
    </CurrentLedgerContext.Provider>
  );
}

/** 读当前账本。只在 `CurrentLedgerProvider` 里面可用。 */
export function useCurrentLedger(): LedgerResponse {
  const ledger = useContext(CurrentLedgerContext);
  if (ledger === null) {
    throw new Error("useCurrentLedger 必须在 CurrentLedgerProvider 里面使用");
  }
  return ledger;
}
