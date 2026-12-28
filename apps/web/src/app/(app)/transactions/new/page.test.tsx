import { ConfigProvider } from "antd";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCategory, aTransaction } from "@/features/transactions/test-fixtures";
import type {
  AccountListResponse,
  CategoryListResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import NewTransactionPage from "./page";

// 表单里的 useRouter 要换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 服务端取数换成替身：断言三个选项接口的地址逐字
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

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_A_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_B_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";
const ACCOUNT_C_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52";
const ACCOUNT_D_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c55";
const CATEGORY_FOOD_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70";
const CATEGORY_TRAFFIC_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71";
const CATEGORY_SALARY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";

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
        totals: { cashBalance: "0", creditOutstanding: "0" },
      };
      return accounts;
    }
    if (path === `/ledgers/${LEDGER_ID}/categories`) {
      const categories: CategoryListResponse = {
        items: [
          aCategory({ id: CATEGORY_FOOD_ID, name: "c餐饮", type: "EXPENSE" }),
          aCategory({
            id: CATEGORY_TRAFFIC_ID,
            name: "c交通",
            type: "EXPENSE",
            sortOrder: 1,
          }),
          aCategory({ id: CATEGORY_SALARY_ID, name: "c工资", type: "INCOME" }),
        ],
      };
      return categories;
    }
    if (path === `/ledgers/${LEDGER_ID}/transaction-defaults`) {
      const defaults: TransactionDefaultsResponse = {
        expense: { accountId: ACCOUNT_B_ID, categoryId: CATEGORY_TRAFFIC_ID },
        income: { accountId: null, categoryId: null },
        transfer: { accountId: ACCOUNT_A_ID },
        memberProfileId: null,
      };
      return defaults;
    }
    throw new Error(`记一笔页不该请求：${path}`);
  });
}

/** 渲染记一笔页：表单要读当前账本的上下文，照流水详情页的测试包一层。 */
async function renderPage(
  searchParams: Record<string, string | string[]> = {},
): Promise<void> {
  const ui = await NewTransactionPage({
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("记一笔页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    currentLedgerId.mockReset();
    recordTransaction.mockReset();
    push.mockClear();
    refresh.mockClear();
    currentLedgerId.mockResolvedValue(LEDGER_ID);
  });

  it("先要求登录，三个选项接口的地址逐字，只有正常的现金账户 A、B 进表单", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(currentLedgerId).toHaveBeenCalledTimes(1);
    expect(serverRequest.mock.calls.map(([path]) => path)).toEqual([
      `/ledgers/${LEDGER_ID}/accounts`,
      `/ledgers/${LEDGER_ID}/categories`,
      `/ledgers/${LEDGER_ID}/transaction-defaults`,
    ]);
    // 默认支出；账户默认 B（默认值），分类默认 c交通
    expect(
      (screen.getByRole("radio", { name: "支出" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(screen.getByText("B")).toBeInTheDocument();
    expect(screen.getByText("c交通")).toBeInTheDocument();
    // 账户的下拉里只有 A、B（接口的响应里有信用卡 C 和已归档的 D）
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "资金账户" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual(["A", "B"]);
  });

  it("type=income 时类型是收入（查询参数里读）", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ type: "income" });

    expect(
      (screen.getByRole("radio", { name: "收入" }) as HTMLInputElement).checked,
    ).toBe(true);
    // 收入的默认分类是 null，不预选
    expect(screen.queryByText("c交通")).not.toBeInTheDocument();
  });

  it("type 是别的值时按支出", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ type: "transfer" });

    expect(
      (screen.getByRole("radio", { name: "支出" }) as HTMLInputElement).checked,
    ).toBe(true);
  });

  it("accountId 在选项里时预选它（查询参数里读）", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ accountId: ACCOUNT_A_ID });

    expect(screen.getByText("A")).toBeInTheDocument();
    expect(screen.queryByText("B")).not.toBeInTheDocument();
  });

  it("accountId 不在选项里时用默认值 B", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ accountId: ACCOUNT_C_ID });

    expect(screen.getByText("B")).toBeInTheDocument();
    expect(screen.queryByText("A")).not.toBeInTheDocument();
  });

  it("type 重复出现时取第一个：?type=income&type=expense 按 income", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ type: ["income", "expense"] });

    expect(
      (screen.getByRole("radio", { name: "收入" }) as HTMLInputElement).checked,
    ).toBe(true);
  });

  it("accountId 是数组时取第一个", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();

    await renderPage({ accountId: [ACCOUNT_A_ID, ACCOUNT_B_ID] });

    expect(screen.getByText("A")).toBeInTheDocument();
    expect(screen.queryByText("B")).not.toBeInTheDocument();
  });

  it("next 从查询参数里读，提交成功后回到那里并刷新", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();
    recordTransaction.mockResolvedValue(aTransaction());

    await renderPage({ next: "/transactions" });
    const user = userEvent.setup();
    await user.type(screen.getByLabelText("金额"), "12.50");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(recordTransaction).toHaveBeenCalledTimes(1);
  });

  it("next 重复出现时取第一个（?next=%2Ftransactions&next=%2F），提交成功后回到 /transactions", async () => {
    requireUser.mockResolvedValue(aUser());
    mockFetches();
    recordTransaction.mockResolvedValue(aTransaction());

    await renderPage({ next: ["/transactions", "/"] });
    const user = userEvent.setup();
    await user.type(screen.getByLabelText("金额"), "12.50");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(recordTransaction).toHaveBeenCalledTimes(1);
  });
});
