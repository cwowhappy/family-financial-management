import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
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

// 表单和删除按钮里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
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
async function renderPage(): Promise<void> {
  const ui = await TransactionDetailPage({
    params: Promise.resolve({ transactionId: TXN_ID }),
    searchParams: Promise.resolve({}),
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

describe("流水详情页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("先要求登录，用路径里的标识取这一笔，渲染详情和编辑表单", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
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

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/transactions/${TXN_ID}`,
    );
    // 详情的字段和表单的初始值都在（金额的预填经 plainAmount 规范写法）
    expect(screen.getByText("午饭")).toBeInTheDocument();
    expect(screen.getByLabelText("金额")).toHaveValue("12.5");
  });
});
