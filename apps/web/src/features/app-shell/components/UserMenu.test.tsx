import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { logout } from "@/features/auth/api";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { UserMenu } from "./UserMenu";

// 路由的跳转换成替身：退出后去了哪里，看替身收到了什么地址；
// 组件在 replace 之后还会刷新路由器的状态，一并换成替身
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("@/features/auth/api", () => ({ logout: vi.fn() }));

/**
 * 测试用的渲染：失败时的提示从 antd 的 App 上下文取，包上真正的提供者；
 * 关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。
 */
function renderMenu(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

/** 造一个已登录的用户。 */
function aUser(): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
  };
}

describe("用户菜单", () => {
  beforeEach(() => {
    vi.mocked(logout).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("菜单里有账号安全（指向不变）和退出登录（WEB-U68）", async () => {
    renderMenu(<UserMenu user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "爱丽丝" }));

    const menuItem = await screen.findByRole("menuitem", {
      name: "账号安全",
    });
    // 菜单项里是指向账号安全页的链接，地址不变（顶部导航的“设置”项在 AppShell 那边）
    expect(menuItem).toContainElement(
      screen.getByRole("link", { name: "账号安全" }),
    );
    expect(screen.getByRole("link", { name: "账号安全" })).toHaveAttribute(
      "href",
      "/settings/account",
    );
    expect(
      screen.getByRole("menuitem", { name: "退出登录" }),
    ).toBeInTheDocument();
  });

  it("点退出登录会调接口并回到登录页", async () => {
    vi.mocked(logout).mockResolvedValue(undefined);
    renderMenu(<UserMenu user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "爱丽丝" }));
    // 下拉菜单渲染在 portal 里，点开之后才出现在文档里
    await user.click(await screen.findByRole("menuitem", { name: "退出登录" }));

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(logout).toHaveBeenCalledTimes(1);
  });

  it("退出登录失败时提示接口返回的说明，留在当前页", async () => {
    vi.mocked(logout).mockRejectedValue(
      new ApiError("NETWORK_ERROR", "连接不上服务，请检查网络后重试"),
    );
    renderMenu(<UserMenu user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "爱丽丝" }));
    await user.click(await screen.findByRole("menuitem", { name: "退出登录" }));

    expect(
      await screen.findByText("连接不上服务，请检查网络后重试"),
    ).toBeInTheDocument();
    // 会话还有效，留在当前页可以再点一次
    expect(replace).not.toHaveBeenCalled();
  });
});
