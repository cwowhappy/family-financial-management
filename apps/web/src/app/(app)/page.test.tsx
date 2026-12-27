import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import type {
  AccountListResponse,
  AccountResponse,
  LedgerListResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";
import HomePage from "./page";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言先取账本列表，再用当前账本的标识取账户
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 造一个当前的个人账本。 */
function aLedger(overrides: Partial<LedgerResponse> = {}): LedgerResponse {
  return {
    id: LEDGER_ID,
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
    ledgerId: LEDGER_ID,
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

/** 渲染首页：概览要读当前账本的上下文，照 LedgerOverview 的测试包一层。 */
async function renderPage() {
  const ui = await HomePage();
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("首页（WEB-U02）", () => {
  beforeEach(() => {
    serverRequest.mockReset();
  });

  it("先取账本列表，再用当前账本的标识取账户，渲染合计和列表", async () => {
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/accounts`) {
        const accounts: AccountListResponse = {
          items: [anAccount({ balance: "1234.50" })],
          totals: { cashBalance: "1234.50", creditOutstanding: "0" },
        };
        return accounts;
      }
      throw new Error(`首页不该请求：${path}`);
    });

    await renderPage();

    // 两次请求是顺序的：先 /ledgers 拿当前账本的标识，再取这个账本的账户
    expect(serverRequest).toHaveBeenCalledTimes(2);
    expect(serverRequest.mock.calls[0]).toEqual(["/ledgers"]);
    // 不带 includeArchived：首页只列正常的账户，已归档的在账户管理里（设计 4.1）
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/accounts`,
    ]);

    expect(screen.getByText("现金账户余额合计 1,234.50")).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new",
    );
  });
});
