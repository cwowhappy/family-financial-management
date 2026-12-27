import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { anAccount } from "@/features/accounts/test-fixtures";
import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";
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

/** 渲染编辑账户页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage() {
  const ui = await EditAccountPage({
    params: Promise.resolve({ accountId: ACCOUNT_ID }),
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

describe("编辑账户页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("先要求登录，用路径里的标识取账户，表单填上这一笔的值", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest
      .mockImplementationOnce(async (path: string) => {
        if (path === "/ledgers") {
          return {
            currentLedgerId: LEDGER_ID,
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
