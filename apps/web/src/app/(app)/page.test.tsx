import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import type {
  AccountListResponse,
  LedgerListResponse,
  LedgerResponse,
  UserResponse,
} from "@/lib/api/types.gen";
import HomePage from "./page";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言先取账本列表，再用当前账本的标识取账户
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录（重定向的目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 造一个用户。 */
function aUser(): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
  };
}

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
    requireUser.mockReset();
  });

  it("先要求登录，再取账本列表、用当前账本的标识取账户，渲染合计和列表", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`) {
        const accounts: AccountListResponse = {
          items: [anAccount({ balance: "1234.50" })],
          totals: { cashBalance: "1234.50", creditOutstanding: "0" },
        };
        return accounts;
      }
      throw new Error(`首页不该请求：${path}`);
    });

    await renderPage();

    // 先过登录检查再取数：布局和页面是并行渲染的，页面不能指望布局替它拦下
    // 没登录的请求（WEB-U19 的重定向目标由 lib/auth 的用例锁着）
    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(requireUser.mock.invocationCallOrder[0]).toBeLessThan(
      serverRequest.mock.invocationCallOrder[0],
    );
    // 两次请求是顺序的：先 /ledgers 拿当前账本的标识，再取这个账本的账户
    expect(serverRequest).toHaveBeenCalledTimes(2);
    expect(serverRequest.mock.calls[0]).toEqual(["/ledgers"]);
    // 取全（带 includeArchived）是为了分清“从来没有过账户”和“都归档了”，
    // 概览只把状态正常的列出来，已归档的在账户管理里（设计 4.1）
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`,
    ]);

    expect(screen.getByText("现金账户余额合计 1,234.50")).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new",
    );
  });
});
