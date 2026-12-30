import type { ReactNode } from "react";
import { render, screen } from "@testing-library/react";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { LedgerListResponse, UserResponse } from "@/lib/api/types.gen";
import AppLayout from "./layout";

// redirect() 在 Next.js 里靠抛出特殊的错误终止渲染，替身也要抛出，
// 否则调用方会在“重定向”之后继续往下执行，测不出东西（和 auth.test.ts 一样）
const redirect = vi.hoisted(() =>
  vi.fn((url: string): never => {
    throw new Error(`NEXT_REDIRECT:${url}`);
  }),
);
// 登录态和服务端取数换成替身，不隔着调用链去 mock fetch（测试规范第 3 章第 7 条）
const requireUser = vi.hoisted(() => vi.fn());
const serverRequest = vi.hoisted(() => vi.fn());

// redirect 供布局的兜底分支用；useRouter 供外壳里的用户菜单和 next/link 用（这里不测跳转）；
// usePathname/useSearchParams 供外壳里导航后核对账本的组件用（外壳渲染它就要提供）
vi.mock("next/navigation", () => ({
  redirect,
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/lib/auth", () => ({ requireUser }));
vi.mock("@/lib/server-request", () => ({ serverRequest }));
// 外壳里站内导航后核对账本的组件会取一次账本列表：换成替身（取来的和布局交来的一致，
// 不触发刷新），不隔着 apiClient 去 mock fetch
vi.mock("@/features/ledger/api", () => ({
  fetchLedgers: vi.fn(() =>
    Promise.resolve({
      currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
      fellBackToPersonal: false,
      items: [],
    }),
  ),
  selectCurrentLedger: vi.fn(),
}));
// 公开外壳的页脚渲染成有内容的替身，才断言得出“这个状态不显示接口服务的状态”
vi.mock("@/features/system-status/components/SystemStatus", () => ({
  SystemStatus: () => <p>接口服务的状态</p>,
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

/** 造一个账本列表：只有当前的个人账本。 */
function aLedgerList(): LedgerListResponse {
  return {
    currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    fellBackToPersonal: false,
    items: [
      {
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
        name: "我的账本",
        type: "PERSONAL",
        status: "ACTIVE",
        icon: "wallet",
        baseCurrency: "CNY",
        enabledCurrencies: ["CNY"],
        familyId: null,
        createdAt: "2026-12-27T08:00:00Z",
      },
    ],
  };
}

/** 个人账本和家庭账本两项的账本列表，当前是个人账本。 */
function aTwoLedgerList(): LedgerListResponse {
  return {
    currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    fellBackToPersonal: false,
    items: [
      ...aLedgerList().items,
      {
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
        name: "张家",
        type: "FAMILY",
        status: "ACTIVE",
        icon: "team",
        baseCurrency: "CNY",
        enabledCurrencies: ["CNY"],
        familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
        createdAt: "2026-12-27T08:00:00Z",
      },
    ],
  };
}

/** 布局是服务端的异步组件：先取回它渲染的结果再渲染。 */
async function renderLayout(children: ReactNode = <p>页面内容</p>) {
  const ui = await AppLayout({ children });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("登录后的布局（WEB-U17、WEB-U18）", () => {
  beforeEach(() => {
    requireUser.mockReset();
    serverRequest.mockReset();
    redirect.mockClear();
  });

  it("必须先改密码的用户在改密码页上看到表单，没有导航，也没有去取账本（WEB-U17）", async () => {
    requireUser.mockResolvedValue(aUser({ mustChangePassword: true }));
    await renderLayout(<p>改密码的表单</p>);

    const form = screen.getByText("改密码的表单");
    expect(form).toBeInTheDocument();
    // 页面包在公开页面的居中卡片里（PublicLayout 的 main 和卡片），不带应用外壳
    expect(screen.getByRole("main")).toBeInTheDocument();
    expect(form.closest("section")).not.toBeNull();
    expect(
      screen.queryByRole("link", { name: "首页" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: "设置" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(serverRequest).not.toHaveBeenCalled();
    // 页脚的接口服务状态不渲染：健康检查接口对这个状态的用户是 403，
    // 显示“连接不上”是错的（安全设计的白名单 + 设计 4.2）
    expect(screen.queryByText("接口服务的状态")).not.toBeInTheDocument();
  });

  it("没有账本时显示说明和退出的入口（WEB-U18）", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockResolvedValue({
      currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
      items: [],
    });
    await renderLayout();

    expect(screen.getByText(/还没有账本/)).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "退出登录" }),
    ).toBeInTheDocument();
    // 这个状态也不带应用外壳的导航
    expect(
      screen.queryByRole("link", { name: "首页" }),
    ).not.toBeInTheDocument();
  });

  it("取账本被要求先改密码时重定向", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockRejectedValue(
      new ApiError("ACC_PASSWORD_CHANGE_REQUIRED", "请先修改密码"),
    );

    await expect(AppLayout({ children: <p>页面内容</p> })).rejects.toThrow(
      "NEXT_REDIRECT:/change-password",
    );
    expect(serverRequest).toHaveBeenCalledWith("/ledgers");
    expect(redirect).toHaveBeenCalledWith("/change-password");
  });

  it("其余情况把页面包进应用外壳", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockResolvedValue(aLedgerList());
    await renderLayout();

    expect(screen.getByText("页面内容")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "首页" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "设置" })).toBeInTheDocument();
    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "爱丽丝" })).toBeInTheDocument();
  });

  it("账本列表两项时布局把列表交给外壳，页头是切换器（设计 4.5）", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockResolvedValue(aTwoLedgerList());
    await renderLayout();

    expect(screen.getByRole("combobox")).toBeInTheDocument();
    // 选中项是当前的个人账本
    expect(screen.getByText("我的账本")).toBeInTheDocument();
  });
});
