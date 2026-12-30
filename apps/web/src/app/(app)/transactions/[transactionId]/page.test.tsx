import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { aMemberProfile } from "@/features/family/test-fixtures";
import { aCategory, aTransaction } from "@/features/transactions/test-fixtures";
import { ApiError, apiClient } from "@/lib/api-client";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import TransactionDetailPage from "./page";

// redirect()、notFound() 在 Next.js 里靠抛出特殊的错误终止渲染，替身也要抛出，
// 否则调用方会在“跳转”之后继续往下执行；notFound 的哨兵错误对应 Next 的
// 404 页（WEB-U79）。useRouter 供表单和删除按钮用（去了哪里看替身）
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
const notFound = vi.hoisted(() =>
  vi.fn((): never => {
    throw new Error("NEXT_HTTP_ERROR_FALLBACK;404");
  }),
);
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh }),
  notFound: () => notFound(),
}));

// 接口的调用一律用替身：保存成功后的跳转要看 push 收到的地址（评审 H）
const updateTransaction = vi.hoisted(() => vi.fn());
vi.mock("@/features/transactions/api", () => ({
  updateTransaction,
  deleteTransaction: vi.fn(),
}));

// 编辑表单里的币种清单用 TanStack Query 取数（F-005）：替身在 apiClient 这一层，
// jsdom 里没有真实的接口服务，不替的话取数会真的失败一次
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

// 服务端取数换成替身：断言用路径里的标识取这一笔
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录（WEB-U19 的重定向目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const TXN_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60";
/** F-004 WEB-U39 的成员档案（家庭账本）：李四绑定的档案。 */
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";
const FAMILY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3ca0";

/** 渲染流水详情页：详情和表单要读当前账本的上下文，币种清单用 Query 取数，照账户页的测试包上关掉重试的 QueryClientProvider。 */
async function renderPage(
  searchParams: Record<string, string | string[]> = {},
  ledger = aLedger(),
): Promise<void> {
  const ui = await TransactionDetailPage({
    params: Promise.resolve({ transactionId: TXN_ID }),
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

/** 三个请求的替身：详情、账户、分类；家庭账本下多一份带已归档的成员档案。 */
function stubDetailRequests(
  options: { familyLedger?: boolean; withMember?: boolean } = {},
): void {
  serverRequest.mockImplementation(async (path: string) => {
    if (path === "/ledgers") {
      const ledgers: LedgerListResponse = {
        currentLedgerId: LEDGER_ID,
        fellBackToPersonal: false,
        items: [
          options.familyLedger
            ? aLedger({ name: "张家", type: "FAMILY", familyId: FAMILY_ID })
            : aLedger(),
        ],
      };
      return ledgers;
    }
    if (path === `/ledgers/${LEDGER_ID}/transactions/${TXN_ID}`) {
      return options.withMember
        ? aTransaction({
            note: "午饭",
            memberProfileId: PROFILE_LI_ID,
            memberProfileName: "李四",
          })
        : aTransaction({ note: "午饭" });
    }
    // 选项和分类一起并行取，交给编辑表单
    if (path === `/ledgers/${LEDGER_ID}/accounts`) {
      return anAccountListResponse([anAccount()]);
    }
    if (path === `/ledgers/${LEDGER_ID}/categories`) {
      return { items: [aCategory()] };
    }
    // 家庭账本下详情页多取成员档案，带 includeArchived=true（设计 4.7）
    if (
      options.familyLedger &&
      path === "/families/current/member-profiles?includeArchived=true"
    ) {
      return {
        items: [
          aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
          aMemberProfile({
            id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c93",
            name: "老张",
            status: "ARCHIVED",
          }),
        ],
      };
    }
    throw new Error(`流水详情页不该请求：${path}`);
  });
}

describe("流水详情页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
    push.mockClear();
    refresh.mockClear();
    notFound.mockClear();
    vi.mocked(updateTransaction).mockReset();
  });

  it("先要求登录，用路径里的标识取这一笔，渲染详情和编辑表单；个人账本不取成员档案（WEB-U35）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailRequests();

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions/${TXN_ID}`,
    );
    // 个人账本（账本列表里只有个人账本）不取成员档案，详情和表单都没有“成员”
    expect(serverRequest).not.toHaveBeenCalledWith(
      "/families/current/member-profiles?includeArchived=true",
    );
    expect(screen.queryByText("成员")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
    // 详情的字段和表单的初始值都在（金额的预填经 plainAmount 规范写法）
    expect(screen.getByText("午饭")).toBeInTheDocument();
    expect(screen.getByLabelText("金额")).toHaveValue("12.5");
  });

  it("家庭账本：多取成员档案（带 includeArchived=true）交给详情和编辑表单（F-004 WEB-U36 的页面部分）", async () => {
    requireUser.mockResolvedValue(aUser());
    const familyLedger = aLedger({
      name: "张家",
      type: "FAMILY",
      familyId: FAMILY_ID,
    });
    stubDetailRequests({ familyLedger: true, withMember: true });

    await renderPage({}, familyLedger);

    expect(serverRequest).toHaveBeenCalledWith(
      "/families/current/member-profiles?includeArchived=true",
    );
    // 详情多一行“成员：李四”（圈在详情卡里断言；编辑表单的“成员”标签同名），
    // 编辑表单里有“成员”
    const detailCard = screen
      .getByText("流水详情")
      .closest(".ant-card") as HTMLElement;
    expect(within(detailCard).getByText("成员")).toBeInTheDocument();
    expect(within(detailCard).getByText("李四")).toBeInTheDocument();
    expect(screen.getByLabelText("成员")).toBeInTheDocument();
  });

  it("地址栏的 next（重复时取第一个）经页面传进详情，保存后回到它指的列表（评审 H）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    requireUser.mockResolvedValue(aUser());
    stubDetailRequests();

    await renderPage({ next: ["/transactions?q=午饭", "/transactions"] });

    // 只改金额能保存（其它字段是这一笔的原值），成功后回到 next 指的地址——
    // 重复出现时取第一个（lib/query-params 的公共读法）
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "15");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() =>
      expect(push).toHaveBeenCalledWith("/transactions?q=午饭"),
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  /**
   * WEB-U79 的替身：取这一笔的请求按给定的错误失败，其余请求照常成功。
   * `failTransaction: false` 让取这一笔成功（“并行的账户请求失败”那条用），
   * `failAccounts` 把账户那一路换成失败，钉住“并行的请求不进 404 分支”。
   */
  function stubDetailFetchFails(
    error: ApiError,
    options: { failTransaction?: boolean; failAccounts?: boolean } = {},
  ): void {
    const { failTransaction = true, failAccounts = false } = options;
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          fellBackToPersonal: false,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/transactions/${TXN_ID}`) {
        if (failTransaction) {
          throw error;
        }
        return aTransaction({ note: "午饭" });
      }
      if (failAccounts && path === `/ledgers/${LEDGER_ID}/accounts`) {
        throw error;
      }
      if (path === `/ledgers/${LEDGER_ID}/accounts`) {
        return anAccountListResponse([anAccount()]);
      }
      if (path === `/ledgers/${LEDGER_ID}/categories`) {
        return { items: [aCategory()] };
      }
      throw new Error(`流水详情页不该请求：${path}`);
    });
  }

  /**
   * WEB-U79 的页面调用（渲染前就抛错，走不了 renderPage）：返回页面的
   * Promise 和 notFound 替身的断言由调用处做。
   */
  function callPage(): Promise<unknown> {
    return TransactionDetailPage({
      params: Promise.resolve({ transactionId: TXN_ID }),
      searchParams: Promise.resolve({}),
    });
  }

  it("取这一笔“不存在”（接口 404、code NOT_FOUND）时调 notFound() 显示 404 页（WEB-U79）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailFetchFails(new ApiError("NOT_FOUND", `交易不存在：${TXN_ID}`));

    await expect(callPage()).rejects.toThrow("NEXT_HTTP_ERROR_FALLBACK;404");
    expect(notFound).toHaveBeenCalledTimes(1);
  });

  // “不在当前账本”和“不存在”是接口同一份响应（都抛 GlobalErrorCode 的
  // NOT_FOUND：HTTP 404、message“交易不存在：<id>”——对着接口侧的
  // TransactionService 核过），替身只能按响应的形状给；用例分开是钉住
  // “这一种情形也落 404”
  it("取这一笔“不在当前账本”（同一份 404 响应）时也是 404（WEB-U79）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailFetchFails(new ApiError("NOT_FOUND", `交易不存在：${TXN_ID}`));

    await expect(callPage()).rejects.toThrow("NEXT_HTTP_ERROR_FALLBACK;404");
    expect(notFound).toHaveBeenCalledTimes(1);
  });

  it("网络错误（NETWORK_ERROR）不调 notFound()，照旧抛给错误边界（WEB-U79）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailFetchFails(new ApiError("NETWORK_ERROR", "网络连接失败"));

    await expect(callPage()).rejects.toThrow("网络连接失败");
    expect(notFound).not.toHaveBeenCalled();
  });

  it("并行的账户请求失败（NOT_FOUND）不进 404 分支，照旧抛给错误边界（WEB-U79）", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailFetchFails(new ApiError("NOT_FOUND", "账户不存在"), {
      failTransaction: false,
      failAccounts: true,
    });

    await expect(callPage()).rejects.toThrow("账户不存在");
    expect(notFound).not.toHaveBeenCalled();
  });
});
