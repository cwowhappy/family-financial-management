import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import type {
  AccountListResponse,
  CurrencyListResponse,
  LedgerListResponse,
} from "@/lib/api/types.gen";
import HomePage from "./page";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言先取账本列表，再用当前账本的标识取账户
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 账户行的小数位清单走 TanStack Query（F-005）：替身在 apiClient 这一层
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

// 登录态换成替身：页面自己要求已登录（重定向的目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 渲染首页：概览要读当前账本的上下文，账户行用 Query 取币种清单，照 LedgerOverview 的测试包两层。 */
async function renderPage() {
  const ui = await HomePage();
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>
        <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
      </QueryClientProvider>
    </ConfigProvider>,
  );
}

describe("首页（WEB-U02）", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("先要求登录，再取账本列表、用当前账本的标识取账户，渲染合计和列表", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          fellBackToPersonal: false,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`) {
        const accounts: AccountListResponse = {
          items: [anAccount({ balance: "1234.50" })],
          totals: {
            cashBalance: "1234.50",
            creditOutstanding: "0",
            unconvertedAccountNames: [],
          },
        };
        return accounts;
      }
      // 首页多取一份币种清单（F-005 更正 3：币种名称由服务端传给概览）
      if (path === "/currencies") {
        const currencies: CurrencyListResponse = aCurrencyList();
        return currencies;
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
    // 请求是顺序的：先 /ledgers 拿当前账本的标识，再取这个账本的账户和
    // 币种清单（F-005 更正 3，本位币的名称由服务端传给概览）
    expect(serverRequest).toHaveBeenCalledTimes(3);
    expect(serverRequest.mock.calls[0]).toEqual(["/ledgers"]);
    // 取全（带 includeArchived）是为了分清“从来没有过账户”和“都归档了”，
    // 概览只把状态正常的列出来，已归档的在账户管理里（设计 4.1）
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`,
    ]);
    expect(serverRequest.mock.calls[2]).toEqual(["/currencies"]);

    expect(screen.getByText("现金账户余额合计 1,234.50")).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    // 本位币的名称来自传给概览的币种清单（人民币（CNY））
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new",
    );
  });
});
