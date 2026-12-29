import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import NewAccountPage from "./page";

// 表单里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

/** 渲染添加账户页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage() {
  const ui = await NewAccountPage();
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

describe("添加账户页", () => {
  beforeEach(() => {
    requireUser.mockReset();
  });

  it("只要求登录就渲染表单，不在服务端取账户的数据", async () => {
    requireUser.mockResolvedValue(aUser());
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(screen.getByLabelText("名称")).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "类型" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
  });
});
