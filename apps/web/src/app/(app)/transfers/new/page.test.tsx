import { ConfigProvider } from "antd";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { aTransaction } from "@/features/transactions/test-fixtures";
import { apiClient } from "@/lib/api-client";
import type {
  AccountListResponse,
  LedgerResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import NewTransferPage from "./page";

// 表单里的 useRouter 要换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 服务端取数换成替身：断言取数地址逐字
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 当前账本换成替身（照任务说明，把 currentLedgerId 也换成替身）
const currentLedgerId = vi.hoisted(() => vi.fn());
vi.mock("@/features/ledger/server-api", () => ({ currentLedgerId }));

// 表单提交的接口换成替身（next 的用例要真的提交一次）
const recordTransaction = vi.hoisted(() => vi.fn());
vi.mock("@/features/transactions/api", () => ({ recordTransaction }));

// 表单里的币种清单用 TanStack Query 取数（F-005）：替身在 apiClient 这一层，
// jsdom 里没有真实的接口服务，不替的话取数会真的失败一次
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_A_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_B_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";
const ACCOUNT_C_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52";
const ACCOUNT_D_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c55";

/** 接口返回的选项：账户里有信用卡 C 和已归档的 D，页面只该把 A、B 交给表单。 */
function mockFetches(): void {
  serverRequest.mockImplementation(async (path: string) => {
    if (path === `/ledgers/${LEDGER_ID}/accounts`) {
      const accounts: AccountListResponse = {
        items: [
          anAccount({ id: ACCOUNT_A_ID, name: "A" }),
          anAccount({ id: ACCOUNT_B_ID, name: "B" }),
          anAccount({
            id: ACCOUNT_C_ID,
            name: "C",
            type: "CREDIT_CARD",
            category: "CREDIT",
            creditLimit: "10000",
            statementDay: 1,
            dueDay: 28,
            balance: null,
            outstanding: "0",
            usedCredit: "0",
            availableCredit: "10000",
          }),
          anAccount({ id: ACCOUNT_D_ID, name: "D", status: "ARCHIVED" }),
        ],
        totals: {
          cashBalance: "0",
          creditOutstanding: "0",
          unconvertedAccountNames: [],
        },
      };
      return accounts;
    }
    if (path === `/ledgers/${LEDGER_ID}/transaction-defaults`) {
      const defaults: TransactionDefaultsResponse = {
        expense: { accountId: ACCOUNT_A_ID, categoryId: null },
        income: { accountId: null, categoryId: null },
        transfer: { accountId: ACCOUNT_A_ID },
        memberProfileId: null,
      };
      return defaults;
    }
    throw new Error(`转账页不该请求：${path}`);
  });
}

/** 渲染转账页：表单要读当前账本的上下文，币种清单用 Query 取数，照流水详情页的测试包上关掉重试的 QueryClientProvider。 */
async function renderPage(
  searchParams: Record<string, string | string[]> = {},
  ledger: LedgerResponse = aLedger(),
): Promise<void> {
  const ui = await NewTransferPage({
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>
        <CurrentLedgerProvider ledger={ledger}>{ui}</CurrentLedgerProvider>
      </QueryClientProvider>
    </ConfigProvider>,
  );
}

describe("转账页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    currentLedgerId.mockReset();
    recordTransaction.mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
    push.mockClear();
    refresh.mockClear();
    currentLedgerId.mockResolvedValue(LEDGER_ID);
  });

  it("先要求登录，取账户和默认值（转账用不到分类），只有正常的现金账户 A、B 进表单", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(currentLedgerId).toHaveBeenCalledTimes(1);
    expect(serverRequest.mock.calls.map(([path]) => path)).toEqual([
      `/ledgers/${LEDGER_ID}/accounts`,
      `/ledgers/${LEDGER_ID}/transaction-defaults`,
    ]);
    // 转出账户默认选上次转账的转出账户 A（默认值），转入不预选
    expect(screen.getByText("A")).toBeInTheDocument();
    expect(screen.queryByText("B")).not.toBeInTheDocument();
    // 账户的下拉里只有 A、B（接口的响应里有信用卡 C 和已归档的 D）
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "转出账户" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual(["A", "B"]);
  });

  it("家庭账本下转账页也不取成员档案、没有“成员”这一项（F-004 WEB-U35、WEB-U38 的页面部分：转账不取成员档案）", async () => {
    requireUser.mockResolvedValue(aUser());
    const familyLedger = aLedger({
      name: "张家",
      type: "FAMILY",
      familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3ca0",
    });
    mockFetches();

    await renderPage({}, familyLedger);

    // 转账不取成员档案（功能不变），请求仍然只有账户和默认值两个
    expect(serverRequest.mock.calls.map(([path]) => path)).toEqual([
      `/ledgers/${LEDGER_ID}/accounts`,
      `/ledgers/${LEDGER_ID}/transaction-defaults`,
    ]);
    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
  });

  it("next 从查询参数里读，提交成功后回到那里并刷新", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();
    recordTransaction.mockResolvedValue(aTransaction());

    await renderPage({ next: "/transactions" });
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "转入账户" }));
    await user.click(await screen.findByRole("option", { name: "B" }));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(recordTransaction).toHaveBeenCalledTimes(1);
  });

  it("next 是数组时取第一个，提交成功后回到 /transactions", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();
    recordTransaction.mockResolvedValue(aTransaction());

    await renderPage({ next: ["/transactions"] });
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "转入账户" }));
    await user.click(await screen.findByRole("option", { name: "B" }));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(recordTransaction).toHaveBeenCalledTimes(1);
  });

  it("next 重复出现时取第一个：?next=a&next=b 按 a，提交成功后回到 /transactions", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();
    recordTransaction.mockResolvedValue(aTransaction());

    await renderPage({ next: ["/transactions", "/"] });
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "转入账户" }));
    await user.click(await screen.findByRole("option", { name: "B" }));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(recordTransaction).toHaveBeenCalledTimes(1);
  });
});
