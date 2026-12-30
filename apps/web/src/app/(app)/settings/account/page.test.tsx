import { render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App as AntdApp, ConfigProvider } from "antd";
import zhCN from "antd/locale/zh_CN";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { SessionListResponse, UserResponse } from "@/lib/api/types.gen";
import { fetchSessions } from "@/features/account-settings/api";
import AccountSettingsPage from "./page";

// 列表、表单和提示条里的组件要用 useRouter、usePathname、useSearchParams：
// 换成替身（这里不测跳转，地址栏参数的三种提示在 WechatCallbackNotice 的用例里）
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
const usePathname = vi.hoisted(() => vi.fn(() => "/settings/account"));
const useSearchParams = vi.hoisted(() => vi.fn(() => new URLSearchParams()));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, refresh }),
  usePathname,
  useSearchParams,
}));

// 登录态换成替身：页面在 jsdom 里跑不了真的 next/headers（和 layout.test.tsx 一样）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("@/features/account-settings/api", () => ({
  fetchSessions: vi.fn(),
  revokeSession: vi.fn(),
  changePassword: vi.fn(),
  sendPhoneCode: vi.fn(),
  bindPhone: vi.fn(),
  unbindPhone: vi.fn(),
  startWechatAuthorization: vi.fn(),
  unbindWechat: vi.fn(),
}));

/** 造一个用户。 */
function aUser(overrides: Partial<UserResponse> = {}): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
    ...overrides,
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
  return render(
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
}

describe("账号安全页（WEB-U69、WEB-U70）", () => {
  beforeEach(() => {
    requireUser.mockReset();
    vi.mocked(fetchSessions).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("都没绑定时：两项是未绑定、只有绑定操作，改密码入口是指向改密码页的链接，会话列表照旧（WEB-U69）", async () => {
    requireUser.mockResolvedValue(aUser());
    vi.mocked(fetchSessions).mockResolvedValue(aSessionList());
    await renderPage();

    expect(
      screen.getByRole("heading", { name: "账号安全" }),
    ).toBeInTheDocument();
    // 手机号和微信两项都是未绑定
    expect(screen.getAllByText("未绑定")).toHaveLength(2);
    // 手机号只有“绑定”，没有“解绑”
    expect(screen.getByRole("button", { name: "绑定" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "解绑" }),
    ).not.toBeInTheDocument();
    // 微信一项是“绑定微信”按钮
    expect(
      screen.getByRole("button", { name: "绑定微信" }),
    ).toBeInTheDocument();
    // 内嵌的改密码表单换成了指向改密码页的入口（需求第 3 条：不再做一份）
    expect(screen.queryByLabelText("当前密码")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "修改密码" })).toHaveAttribute(
      "href",
      "/change-password",
    );
    // 会话列表照旧显示（WEB-U10 的会话部分）
    expect(await screen.findByText("当前设备")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "退出登录" }),
    ).toBeInTheDocument();
  });

  it("都绑定时：手机号显示去掉 +86 的号码和解绑，微信显示已绑定和解绑、没有标识（WEB-U70）", async () => {
    requireUser.mockResolvedValue(
      aUser({
        phone: "+8613900000001",
        phoneBoundAt: "2026-12-01T08:00:00Z",
        wechatBound: true,
      }),
    );
    vi.mocked(fetchSessions).mockResolvedValue(aSessionList());
    await renderPage();

    // 接口返回 E.164，页面显示时去掉 +86（设计 4.2）
    expect(screen.getByText("13900000001")).toBeInTheDocument();
    expect(screen.queryByText("+8613900000001")).not.toBeInTheDocument();
    // 手机号一项没有“绑定”操作
    expect(
      screen.queryByRole("button", { name: "绑定" }),
    ).not.toBeInTheDocument();
    // 手机号和微信各一个“解绑”
    expect(screen.getAllByRole("button", { name: "解绑" })).toHaveLength(2);
    // 微信一项是“已绑定”，不显示绑定按钮，也不显示任何微信标识（需求第 21 条）
    expect(screen.getAllByText("已绑定")).toHaveLength(2);
    expect(
      screen.queryByRole("button", { name: "绑定微信" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByText(/openid/i)).not.toBeInTheDocument();
  });
});
