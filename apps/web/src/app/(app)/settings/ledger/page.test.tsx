import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import {
  aFamilyLedger,
  aLedger,
  aUser,
} from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { aFamily } from "@/features/family/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type {
  CurrencyListResponse,
  LedgerListResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import LedgerSettingsPage from "./page";

// 列表里的入口要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn(), push: vi.fn() }),
}));

// 服务端取数换成替身：features/ledger、features/family 的 server-api 用真的，
// 它们只经 serverRequest 取数
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

/** 渲染账本设置页：表单要读当前账本的上下文，照分类与标签页的测试包一层。 */
async function renderPage(ledger: ReturnType<typeof aLedger>) {
  const ui = await LedgerSettingsPage();
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={ledger}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

/** 按路径替身取数：账本列表的当前账本由调用处给定，币种清单用夹具。 */
function mockServerRequests(currentLedgerList: LedgerListResponse) {
  serverRequest.mockImplementation(async (path: string) => {
    if (path === "/ledgers") {
      return currentLedgerList;
    }
    if (path === "/currencies") {
      const currencies: CurrencyListResponse = aCurrencyList();
      return currencies;
    }
    if (path === "/families/current") {
      return aFamily({ myRole: "MEMBER" });
    }
    throw new Error(`账本设置页不该请求：${path}`);
  });
}

describe("账本设置页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("个人账本：先取账本再取币种清单，不打家庭的接口，表单可编辑（WEB-U48）", async () => {
    requireUser.mockResolvedValue(aUser());
    const ledger = aLedger();
    mockServerRequests({
      currentLedgerId: ledger.id,
      fellBackToPersonal: false,
      items: [ledger],
    });

    await renderPage(ledger);

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith("/ledgers");
    expect(serverRequest).toHaveBeenCalledWith("/currencies");
    // 个人账本不必多打一次家庭接口（控制者注 1）
    expect(serverRequest).not.toHaveBeenCalledWith("/families/current");
    expect(serverRequest).toHaveBeenCalledTimes(2);
    // 账本的信息交给表单显示
    expect(screen.getByText("个人账本")).toBeInTheDocument();
    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
  });

  it("家庭账本：打了家庭的接口并把角色交给表单，成员视角只读、没有保存按钮（WEB-U52）", async () => {
    requireUser.mockResolvedValue(aUser());
    const ledger = aFamilyLedger();
    mockServerRequests({
      currentLedgerId: ledger.id,
      fellBackToPersonal: false,
      items: [ledger],
    });

    await renderPage(ledger);

    expect(serverRequest).toHaveBeenCalledWith("/families/current");
    expect(serverRequest).toHaveBeenCalledTimes(3);
    expect(screen.getByText("随家庭名称")).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "启用的币种" })).toBeDisabled();
    expect(
      screen.queryByRole("button", { name: "保存" }),
    ).not.toBeInTheDocument();
  });

  it("家庭账本但取不到家庭（404）：按只读渲染（页面传 READ_ONLY）", async () => {
    requireUser.mockResolvedValue(aUser());
    const ledger = aFamilyLedger();
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        return {
          currentLedgerId: ledger.id,
          fellBackToPersonal: false,
          items: [ledger],
        } satisfies LedgerListResponse;
      }
      if (path === "/currencies") {
        return aCurrencyList() satisfies CurrencyListResponse;
      }
      if (path === "/families/current") {
        throw new ApiError("NOT_FOUND", "还没有加入任何家庭");
      }
      throw new Error(`账本设置页不该请求：${path}`);
    });

    await renderPage(ledger);

    expect(screen.getByText("家庭账本")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "保存" }),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "启用的币种" })).toBeDisabled();
  });
});
