import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aMemberProfile } from "@/features/family/test-fixtures";
import type {
  CategoryListResponse,
  LedgerListResponse,
} from "@/lib/api/types.gen";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { aCategory } from "@/features/transactions/test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  aTransaction,
  aTransactionListResponse,
} from "@/features/transactions/test-fixtures";
import { apiClient } from "@/lib/api-client";
import TransactionsPage from "./page";

// redirect() 在 Next.js 里靠抛出特殊的错误终止渲染，替身也要抛出（WEB-U28），
// 否则页面会在“重定向”之后继续往下执行；useRouter 供筛选栏和分页用
const redirect = vi.hoisted(() =>
  vi.fn((url: string): never => {
    throw new Error(`NEXT_REDIRECT:${url}`);
  }),
);
vi.mock("next/navigation", () => ({
  redirect,
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn(), push: vi.fn() }),
}));

// 服务端取数换成替身：按路径返回（流水带条件、分类带已隐藏、账户带已归档）
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录（WEB-U19 的重定向目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 列表行的小数位清单走 TanStack Query（F-005）：替身在 apiClient 这一层
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

// “今天”固定到 2026-12-28（按账本的时区算），默认日期范围就是 2026-12-01 到 12-31
vi.mock("@/lib/ledger-date", () => ({
  todayInLedgerZone: () => "2026-12-28",
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
/** F-004 WEB-U40 的成员档案（家庭账本）：张三、李四、老张（已归档）。 */
const PROFILE_ZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c90";
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";
const PROFILE_LAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c93";
const FAMILY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3ca0";

/** 三个请求的替身：流水按传入的查询串断言，分类、账户各回一份选项；家庭账本下多一份带已归档的成员档案。 */
function stubThreeRequests(
  transactionsPath: string,
  list: ReturnType<typeof aTransactionListResponse>,
  options: { familyLedger?: boolean; enabledCurrencies?: string[] } = {},
): void {
  const categories: CategoryListResponse = {
    items: [aCategory({ name: "餐饮" })],
  };
  const accounts = anAccountListResponse([
    anAccount({ id: ACCOUNT_ID, name: "钱包现金" }),
  ]);
  serverRequest.mockImplementation(async (path: string) => {
    if (path === "/ledgers") {
      const ledgers: LedgerListResponse = {
        currentLedgerId: LEDGER_ID,
        fellBackToPersonal: false,
        items: [
          options.familyLedger
            ? aLedger({ name: "张家", type: "FAMILY", familyId: FAMILY_ID })
            : aLedger(
                options.enabledCurrencies
                  ? { enabledCurrencies: options.enabledCurrencies }
                  : {},
              ),
        ],
      };
      return ledgers;
    }
    if (path === transactionsPath) {
      return list;
    }
    if (path === `/ledgers/${LEDGER_ID}/categories?includeHidden=true`) {
      return categories;
    }
    if (path === `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`) {
      return accounts;
    }
    // 家庭账本下流水页多取成员档案，带 includeArchived=true（设计 4.7）
    if (
      options.familyLedger &&
      path === "/families/current/member-profiles?includeArchived=true"
    ) {
      return {
        items: [
          aMemberProfile({ id: PROFILE_ZHANG_ID, name: "张三" }),
          aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
          aMemberProfile({
            id: PROFILE_LAOZHANG_ID,
            name: "老张",
            status: "ARCHIVED",
          }),
        ],
      };
    }
    throw new Error(`流水列表页不该请求：${path}`);
  });
}

/** 渲染流水列表页（可重复的参数传数组），返回渲染结果供 rerender 用；列表行用 Query 取币种清单，包上关掉重试的 QueryClientProvider。 */
async function renderPage(
  searchParams: Record<string, string | string[]> = {},
) {
  const ui = await TransactionsPage({
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>
    </ConfigProvider>,
  );
}

describe("流水列表页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    redirect.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("先要求登录；三个请求并行发：流水带默认的本月日期，分类带 includeHidden、账户带 includeArchived（WEB-U21 的页面部分；含 F-004 WEB-U35：个人账本不取成员档案、筛选栏没有“成员”）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([aTransaction()]),
    );

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledTimes(4);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
    );
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/categories?includeHidden=true`,
    );
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`,
    );
    // 个人账本（账本列表里只有个人账本）不取成员档案，筛选栏没有“成员”（WEB-U35）
    expect(serverRequest).not.toHaveBeenCalledWith(
      "/families/current/member-profiles?includeArchived=true",
    );
    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
    // 列表照常渲染
    expect(screen.getByText("共 1 笔")).toBeInTheDocument();
    expect(screen.getByText("-12.50")).toBeInTheDocument();
    // 筛选栏的初始日期是补的本月（WEB-U21：日期范围显示本月）
    expect(screen.getByLabelText("开始日期")).toHaveValue("2026-12-01");
    expect(screen.getByLabelText("结束日期")).toHaveValue("2026-12-31");
  });

  it("家庭账本：多取成员档案（带 includeArchived=true）交给筛选栏（F-004 WEB-U40 的页面部分）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([aTransaction()]),
      { familyLedger: true },
    );

    await renderPage();

    expect(serverRequest).toHaveBeenCalledWith(
      "/families/current/member-profiles?includeArchived=true",
    );
    // 筛选栏里有“成员”多选
    expect(screen.getByLabelText("成员")).toBeInTheDocument();
  });

  it("家庭账本：地址栏的 member 条件交给接口的是 memberProfileId、每个值一项（F-004 WEB-U40 的接口查询串）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&memberProfileId=${PROFILE_ZHANG_ID}&memberProfileId=${PROFILE_LI_ID}&page=1&pageSize=50`,
      aTransactionListResponse([aTransaction()], 1, 50, 1),
      { familyLedger: true },
    );

    await renderPage({
      from: "2026-12-01",
      to: "2026-12-31",
      member: [PROFILE_ZHANG_ID, PROFILE_LI_ID],
    });

    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&memberProfileId=${PROFILE_ZHANG_ID}&memberProfileId=${PROFILE_LI_ID}&page=1&pageSize=50`,
    );
  });

  it("q、accountId 重复出现时取第一个/全收，拼进流水的查询串（WEB-U24 的页面部分）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?keyword=a&dateFrom=2026-12-01&dateTo=2026-12-31&accountId=x&accountId=y&page=1&pageSize=50`,
      aTransactionListResponse([]),
    );

    await renderPage({ q: ["a", "b"], accountId: ["x", "y"] });

    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions?keyword=a&dateFrom=2026-12-01&dateTo=2026-12-31&accountId=x&accountId=y&page=1&pageSize=50`,
    );
  });

  it("把 page 和 accountId 拼进取数的地址，仍然带 pageSize=50 和默认日期", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&accountId=${ACCOUNT_ID}&page=2&pageSize=50`,
      // 第 2 页有数据：total 是 60（两页），页码不越界
      aTransactionListResponse([aTransaction()], 2, 50, 60),
    );

    await renderPage({ page: "2", accountId: ACCOUNT_ID });

    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&accountId=${ACCOUNT_ID}&page=2&pageSize=50`,
    );
  });

  it("page 不是正整数时按第一页取数", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([]),
    );

    await renderPage({ page: "abc" });

    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
    );
  });

  it("接口给了收入、支出合计时，列表上方显示两行合计（WEB-U25）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([aTransaction()], 1, 50, 1, "512.50", "312.50"),
    );

    await renderPage();

    expect(screen.getByText("收入合计 512.50")).toBeInTheDocument();
    expect(screen.getByText("支出合计 312.50")).toBeInTheDocument();
  });

  it("账本启用多个币种时，合计的标题带本位币（F-005 WEB-U65 的页面部分）；只启用人民币时不带（WEB-U67）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([aTransaction()], 1, 50, 1, "512.50", "312.50"),
      { enabledCurrencies: ["CNY", "USD"] },
    );

    await renderPage();

    expect(screen.getByText("收入合计（CNY） 512.50")).toBeInTheDocument();
    expect(screen.getByText("支出合计（CNY） 312.50")).toBeInTheDocument();
  });

  it("没有条件、一笔都没有时显示“本月还没有流水”的空态（WEB-U27）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([]),
    );

    await renderPage();

    expect(screen.getByText("本月还没有流水")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "查看全部" })).toHaveAttribute(
      "href",
      "/transactions?range=all",
    );
  });

  it("带条件、没有结果时显示“没有找到符合条件的结果”，筛选栏里条件还在（WEB-U27）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?keyword=%E5%8D%88%E9%A5%AD&dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`,
      aTransactionListResponse([]),
    );

    await renderPage({ q: "午饭" });

    expect(screen.getByText("没有找到符合条件的结果")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "清除筛选" })).toHaveAttribute(
      "href",
      "/transactions",
    );
    // 筛选栏里条件还在
    expect(screen.getByLabelText("关键词")).toHaveValue("午饭");
  });

  it("页码越界（还有数据）时重定向到最后一页，条件原样带上（WEB-U28）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?keyword=%E5%8D%88%E9%A5%AD&dateFrom=2026-12-01&dateTo=2026-12-31&page=9&pageSize=50`,
      aTransactionListResponse([], 9, 50, 60),
    );

    await expect(
      TransactionsPage({
        params: Promise.resolve({}),
        searchParams: Promise.resolve({ q: "午饭", page: "9" }),
      }),
    ).rejects.toThrow(
      "NEXT_REDIRECT:/transactions?q=%E5%8D%88%E9%A5%AD&page=2",
    );
    expect(redirect).toHaveBeenCalledTimes(1);
    expect(redirect).toHaveBeenCalledWith(
      "/transactions?q=%E5%8D%88%E9%A5%AD&page=2",
    );
  });

  it("一条都没有时页码再大也不重定向，留在原地显示空态（WEB-U28）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubThreeRequests(
      `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=9&pageSize=50`,
      aTransactionListResponse([]),
    );

    await renderPage({ page: "9" });

    expect(redirect).not.toHaveBeenCalled();
    expect(screen.getByText("本月还没有流水")).toBeInTheDocument();
  });

  it("地址变了筛选栏跟着重挂：显式日期进来是 11 月，去掉条件后回到本月（评审 D，钉住 key 的重挂）", async () => {
    requireUser.mockResolvedValue(aUser());
    // 这个用例自己放替身：同一次渲染里要先后服务两个地址
    const categories: CategoryListResponse = {
      items: [aCategory({ name: "餐饮" })],
    };
    const accounts = anAccountListResponse([
      anAccount({ id: ACCOUNT_ID, name: "钱包现金" }),
    ]);
    const ledgers: LedgerListResponse = {
      currentLedgerId: LEDGER_ID,
      fellBackToPersonal: false,
      items: [aLedger()],
    };
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        return ledgers;
      }
      if (
        path ===
          `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-11-01&dateTo=2026-11-30&page=1&pageSize=50` ||
        path ===
          `/ledgers/${LEDGER_ID}/transactions?dateFrom=2026-12-01&dateTo=2026-12-31&page=1&pageSize=50`
      ) {
        return aTransactionListResponse([]);
      }
      if (path === `/ledgers/${LEDGER_ID}/categories?includeHidden=true`) {
        return categories;
      }
      if (path === `/ledgers/${LEDGER_ID}/accounts?includeArchived=true`) {
        return accounts;
      }
      throw new Error(`流水列表页不该请求：${path}`);
    });

    const view = await renderPage({ from: "2026-11-01", to: "2026-11-30" });
    expect(screen.getByLabelText("开始日期")).toHaveValue("2026-11-01");
    expect(screen.getByLabelText("结束日期")).toHaveValue("2026-11-30");

    // 同一个根上换成不带条件的页面元素：筛选栏的 key（toHref(search)）变了才
    // 会重挂、日期回到本月；没有 key 的话表单会留着 11 月的值
    const bare = await TransactionsPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve({}),
    });
    view.rerender(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider
          client={
            new QueryClient({
              defaultOptions: { queries: { retry: false } },
            })
          }
        >
          {bare}
        </QueryClientProvider>
      </ConfigProvider>,
    );
    expect(screen.getByLabelText("开始日期")).toHaveValue("2026-12-01");
    expect(screen.getByLabelText("结束日期")).toHaveValue("2026-12-31");
  });
});
