import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { anAccount } from "@/features/accounts/test-fixtures";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import EditAccountPage from "./page";

// 表单里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言用路径里的标识取账户
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 表单里的币种清单用 TanStack Query 取数（F-005）：替身在 apiClient 这一层，
// jsdom 里没有真实的接口服务，不替的话取数会真的失败一次
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";

/** 渲染编辑账户页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage() {
  const ui = await EditAccountPage({
    params: Promise.resolve({ accountId: ACCOUNT_ID }),
    searchParams: Promise.resolve({}),
  });
  // 表单里的币种清单用 TanStack Query 取数（F-005），包上关掉重试的提供者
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

describe("编辑账户页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("先要求登录，用路径里的标识取账户，表单填上这一笔的值", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest
      .mockImplementationOnce(async (path: string) => {
        if (path === "/ledgers") {
          return {
            currentLedgerId: LEDGER_ID,
            fellBackToPersonal: false,
            items: [aLedger()],
          };
        }
        throw new Error(`编辑账户页不该请求：${path}`);
      })
      .mockImplementationOnce(async (path: string) => {
        if (path === `/ledgers/${LEDGER_ID}/accounts/${ACCOUNT_ID}`) {
          return anAccount({
            id: ACCOUNT_ID,
            name: "工资卡",
            type: "DEBIT_CARD",
            icon: "debit-card",
          });
        }
        throw new Error(`编辑账户页不该请求：${path}`);
      });

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/accounts/${ACCOUNT_ID}`,
    );
    expect(screen.getByLabelText("名称")).toHaveValue("工资卡");
    expect(screen.getByLabelText("排序")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
  });
});
