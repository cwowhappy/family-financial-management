import { render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App as AntdApp, ConfigProvider } from "antd";
import zhCN from "antd/locale/zh_CN";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { SessionListResponse, UserResponse } from "@/lib/api/types.gen";
import { fetchSessions } from "@/features/account-settings/api";
import AccountSettingsPage from "./page";

// 列表和表单里的 useRouter 要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 登录态换成替身：页面在 jsdom 里跑不了真的 next/headers（和 layout.test.tsx 一样）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("@/features/account-settings/api", () => ({
  fetchSessions: vi.fn(),
  revokeSession: vi.fn(),
  changePassword: vi.fn(),
}));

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

/** 造一个会话列表：只有当前设备的一项。 */
function aSessionList(): SessionListResponse {
  return {
    items: [
      {
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
        createdAt: "2026-12-01T08:00:00Z",
        expiresAt: "2026-12-31T08:00:00Z",
        lastUsedAt: "2026-12-27T09:15:00Z",
        ipAddress: "203.0.113.7",
        userAgent: "Mozilla/5.0 (Macintosh) Chrome/126.0",
        isCurrent: true,
      },
    ],
  };
}

/**
 * 页面是服务端的异步组件：先取回它渲染的结果再渲染。页面里的会话列表用
 * TanStack Query 取数、提示从 antd 的 App 上下文取，包上真正的提供者；
 * QueryClient 关掉重试。
 */
async function renderPage() {
  const ui = await AccountSettingsPage();
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const renderResult = render(
    <QueryClientProvider client={queryClient}>
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
        locale={zhCN}
      >
        <AntdApp>{ui}</AntdApp>
      </ConfigProvider>
    </QueryClientProvider>,
  );
  return renderResult;
}

describe("设置：账号安全页（WEB-U10 的页面部分）", () => {
  beforeEach(() => {
    requireUser.mockReset();
    vi.mocked(fetchSessions).mockReset();
  });

  it("标题是账号安全，页面上有会话列表和修改密码的表单", async () => {
    requireUser.mockResolvedValue(aUser());
    vi.mocked(fetchSessions).mockResolvedValue(aSessionList());
    await renderPage();

    expect(
      screen.getByRole("heading", { name: "账号安全" }),
    ).toBeInTheDocument();
    // WEB-U10 的预期里有修改密码的表单；会话列表各项的字段在 SessionList 的用例里
    expect(await screen.findByText("当前设备")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "退出登录" }),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("当前密码")).toBeInTheDocument();
    expect(screen.getByLabelText("新密码")).toBeInTheDocument();
    expect(screen.getByLabelText("确认密码")).toBeInTheDocument();
  });
});
