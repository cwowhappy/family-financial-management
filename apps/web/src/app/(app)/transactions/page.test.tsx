import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import type {
  LedgerListResponse,
  LedgerResponse,
  UserResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  aTransaction,
  aTransactionListResponse,
} from "@/features/transactions/test-fixtures";
import TransactionsPage from "./page";

// 列表里的入口是 next/link 的 Link，分页要用 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn(), push: vi.fn() }),
}));

// 服务端取数换成替身：断言取流水时带了 page、pageSize 和 accountId
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录（WEB-U19 的重定向目标由 lib/auth 的用例锁着）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";

/** 造一个当前的个人账本。 */
function aLedger(): LedgerResponse {
  return {
    id: LEDGER_ID,
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    createdAt: "2026-12-27T08:00:00Z",
  };
}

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

/** 渲染流水列表页。 */
async function renderPage(
  searchParams: Record<string, string> = {},
): Promise<void> {
  const ui = await TransactionsPage({
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("流水列表页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("先要求登录，第一页取数时显式带 pageSize=50，渲染列表", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/transactions?page=1&pageSize=50`) {
        return aTransactionListResponse([aTransaction()]);
      }
      throw new Error(`流水列表页不该请求：${path}`);
    });

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/transactions?page=1&pageSize=50`,
    ]);
    expect(screen.getByText("共 1 笔")).toBeInTheDocument();
    expect(screen.getByText("-12.50")).toBeInTheDocument();
  });

  it("把 page 和 accountId 拼进取数的地址，仍然带 pageSize=50", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        return {
          currentLedgerId: LEDGER_ID,
          items: [aLedger()],
        } satisfies LedgerListResponse;
      }
      if (
        path ===
        `/ledgers/${LEDGER_ID}/transactions?page=2&pageSize=50&accountId=${ACCOUNT_ID}`
      ) {
        return aTransactionListResponse([aTransaction()], 2);
      }
      throw new Error(`流水列表页不该请求：${path}`);
    });

    await renderPage({ page: "2", accountId: ACCOUNT_ID });

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/transactions?page=2&pageSize=50&accountId=${ACCOUNT_ID}`,
    ]);
  });

  it("page 不是正整数时按第一页取数", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        return {
          currentLedgerId: LEDGER_ID,
          items: [aLedger()],
        } satisfies LedgerListResponse;
      }
      if (path === `/ledgers/${LEDGER_ID}/transactions?page=1&pageSize=50`) {
        return aTransactionListResponse([]);
      }
      throw new Error(`流水列表页不该请求：${path}`);
    });

    await renderPage({ page: "abc" });

    expect(serverRequest.mock.calls[1]).toEqual([
      `/ledgers/${LEDGER_ID}/transactions?page=1&pageSize=50`,
    ]);
  });
});
