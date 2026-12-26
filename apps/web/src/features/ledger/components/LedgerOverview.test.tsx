import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import type { LedgerResponse } from "@/lib/api/types.gen";
import { LedgerOverview } from "./LedgerOverview";

/** 造一个当前的个人账本。 */
function aLedger(overrides: Partial<LedgerResponse> = {}): LedgerResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    createdAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

describe("账本概览（WEB-U09）", () => {
  it("显示账本的名称、类型、本位币和先添加资金账户的提示，没有添加的入口（WEB-U09）", () => {
    render(
      <CurrentLedgerProvider ledger={aLedger()}>
        <LedgerOverview />
      </CurrentLedgerProvider>,
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("个人账本")).toBeInTheDocument();
    // WEB-U09 的预期里有 CNY，任务说明写的是人民币，显示成“人民币（CNY）”
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
    expect(
      screen.getByText("还没有资金账户，请先添加资金账户"),
    ).toBeInTheDocument();
    // 这个 feature 没有添加资金账户的接口，所以没有添加的入口
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("映射表里没有的类型和币种原样显示代码", () => {
    render(
      <CurrentLedgerProvider
        ledger={aLedger({ type: "FAMILY", baseCurrency: "USD" })}
      >
        <LedgerOverview />
      </CurrentLedgerProvider>,
    );

    expect(screen.getByText("FAMILY")).toBeInTheDocument();
    expect(screen.getByText("USD")).toBeInTheDocument();
  });
});
