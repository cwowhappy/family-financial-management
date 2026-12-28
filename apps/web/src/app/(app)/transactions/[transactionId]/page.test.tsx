import { ConfigProvider } from "antd";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCategory, aTransaction } from "@/features/transactions/test-fixtures";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import TransactionDetailPage from "./page";

// redirect() 在 Next.js 里靠抛出特殊的错误终止渲染，替身也要抛出，否则调用方
// 会在“重定向”之后继续往下执行；useRouter 供表单和删除按钮用（去了哪里看替身）
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh }),
}));

// 接口的调用一律用替身：保存成功后的跳转要看 push 收到的地址（评审 H）
const updateTransaction = vi.hoisted(() => vi.fn());
vi.mock("@/features/transactions/api", () => ({
  updateTransaction,
  deleteTransaction: vi.fn(),
}));

// 服务端取数换成替身：断言用路径里的标识取这一笔
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录（WEB-U19 的重定向目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const TXN_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60";

/** 渲染流水详情页：详情和表单要读当前账本的上下文，照账户页的测试包一层。 */
async function renderPage(
  searchParams: Record<string, string | string[]> = {},
): Promise<void> {
  const ui = await TransactionDetailPage({
    params: Promise.resolve({ transactionId: TXN_ID }),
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

/** 三个请求的替身：详情、账户、分类。 */
function stubDetailRequests(): void {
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
      return aTransaction({ note: "午饭" });
    }
    // 选项和分类一起并行取，交给编辑表单
    if (path === `/ledgers/${LEDGER_ID}/accounts`) {
      return anAccountListResponse([anAccount()]);
    }
    if (path === `/ledgers/${LEDGER_ID}/categories`) {
      return { items: [aCategory()] };
    }
    throw new Error(`流水详情页不该请求：${path}`);
  });
}

describe("流水详情页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
    push.mockClear();
    refresh.mockClear();
    vi.mocked(updateTransaction).mockReset();
  });

  it("先要求登录，用路径里的标识取这一笔，渲染详情和编辑表单", async () => {
    requireUser.mockResolvedValue(aUser());
    stubDetailRequests();

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions/${TXN_ID}`,
    );
    // 详情的字段和表单的初始值都在（金额的预填经 plainAmount 规范写法）
    expect(screen.getByText("午饭")).toBeInTheDocument();
    expect(screen.getByLabelText("金额")).toHaveValue("12.5");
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
});
