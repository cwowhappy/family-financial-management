import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import AccountsPage from "./page";

// 列表里的入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn(), push: vi.fn() }),
}));

// 服务端取数换成替身：断言取账户时带了 includeArchived=true
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 账户行的小数位清单走 TanStack Query（F-005）：替身在 apiClient 这一层
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 渲染账户管理页：列表要读当前账本的上下文，账户行用 Query 取币种清单，照首页的测试包两层。 */
async function renderPage() {
  const ui = await AccountsPage();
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

describe("账户管理页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("先要求登录，取账户时带 includeArchived=true，渲染列表和添加账户的入口", async () => {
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
        return anAccountListResponse([
          anAccount({ name: "现金 A" }),
          anAccount({
            id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
            name: "已归档 B",
            status: "ARCHIVED",
          }),
        ]);
      }
      throw new Error(`账户管理页不该请求：${path}`);
    });

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledTimes(2);
    // 首页只列正常的账户，账户管理把已归档的也取来（设计 4.1）
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`,
    ]);
    expect(screen.getByRole("link", { name: "添加账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
    expect(screen.getByText("现金 A")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "编辑" })).toHaveAttribute(
      "href",
      `/accounts/${anAccount().id}/edit`,
    );
  });
});
