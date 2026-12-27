import type { ReactElement } from "react";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import type {
  AccountListResponse,
  AccountResponse,
  AccountTotals,
  LedgerResponse,
} from "@/lib/api/types.gen";
import { LedgerOverview } from "./LedgerOverview";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderOverview(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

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

/** 造一个账户，缺省是一张正常的现金账户。 */
function anAccount(overrides: Partial<AccountResponse> = {}): AccountResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "钱包现金",
    type: "CASH",
    category: "CASH",
    currency: "CNY",
    icon: "cash",
    openingBalance: "0",
    openingDate: "2026-12-01",
    creditLimit: null,
    statementDay: null,
    dueDay: null,
    minPaymentRatio: null,
    status: "ACTIVE",
    sortOrder: 0,
    hasTransactions: false,
    balance: "0",
    outstanding: null,
    usedCredit: null,
    availableCredit: null,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一个账户列表的响应（顺序照接口给的，不再排），合计缺省是 0。 */
function anAccountList(
  items: AccountResponse[] = [],
  totals: Partial<AccountTotals> = {},
): AccountListResponse {
  return {
    items,
    totals: { cashBalance: "0", creditOutstanding: "0", ...totals },
  };
}

describe("账本概览（WEB-U01、WEB-U02）", () => {
  it("显示账本的名称、类型和本位币", () => {
    renderOverview(
      <CurrentLedgerProvider ledger={aLedger()}>
        <LedgerOverview accounts={anAccountList()} />
      </CurrentLedgerProvider>,
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("个人账本")).toBeInTheDocument();
    // WEB-U09 的预期里有 CNY，任务说明写的是人民币，显示成“人民币（CNY）”
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
  });

  it("还没有资金账户时显示提示和添加的入口，不显示合计；四个记账入口照旧（WEB-U01）", () => {
    renderOverview(
      <CurrentLedgerProvider ledger={aLedger()}>
        <LedgerOverview accounts={anAccountList()} />
      </CurrentLedgerProvider>,
    );

    expect(
      screen.getByText("还没有资金账户，请先添加资金账户"),
    ).toBeInTheDocument();
    // F-001 WEB-U09 的“没有添加的入口”由 F-002 的 WEB-U01 取代：
    // 空账户时给一个“添加资金账户”的按钮，链接到添加账户的页面
    expect(screen.getByRole("link", { name: "添加资金账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
    // 这时不显示合计（设计 4.2）
    expect(screen.queryByText(/现金账户余额合计/)).not.toBeInTheDocument();
    expect(screen.queryByText(/信用账户欠款合计/)).not.toBeInTheDocument();
    // 四个记账入口照旧显示（设计 4.2）
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new",
    );
    expect(screen.getByRole("link", { name: "转账" })).toHaveAttribute(
      "href",
      "/transfers/new",
    );
    expect(screen.getByRole("link", { name: "管理账户" })).toHaveAttribute(
      "href",
      "/accounts",
    );
    expect(screen.getByRole("link", { name: "全部流水" })).toHaveAttribute(
      "href",
      "/transactions",
    );
  });

  it("有账户时显示两项合计，四个记账入口都在（WEB-U02）", () => {
    renderOverview(
      <CurrentLedgerProvider ledger={aLedger()}>
        <LedgerOverview
          accounts={anAccountList([anAccount({ balance: "1234.50" })], {
            cashBalance: "1234.50",
            creditOutstanding: "0",
          })}
        />
      </CurrentLedgerProvider>,
    );

    expect(screen.getByText("现金账户余额合计 1,234.50")).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    expect(
      screen.queryByText("还没有资金账户，请先添加资金账户"),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "转账" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "管理账户" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "全部流水" })).toBeInTheDocument();
  });

  it("映射表里没有的类型和币种原样显示代码", () => {
    renderOverview(
      <CurrentLedgerProvider
        ledger={aLedger({ type: "FAMILY", baseCurrency: "USD" })}
      >
        <LedgerOverview accounts={anAccountList()} />
      </CurrentLedgerProvider>,
    );

    expect(screen.getByText("FAMILY")).toBeInTheDocument();
    expect(screen.getByText("USD")).toBeInTheDocument();
  });
});
