import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { logout } from "@/features/auth/api";
import type { UserResponse } from "@/lib/api/types.gen";
import { UserMenu } from "./UserMenu";

// 路由的跳转换成替身：退出后去了哪里，看替身收到了什么地址
const replace = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("@/features/auth/api", () => ({ logout: vi.fn() }));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderMenu(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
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
  };
}

describe("用户菜单", () => {
  beforeEach(() => {
    vi.mocked(logout).mockReset();
    replace.mockClear();
  });

  it("点退出登录会调接口并回到登录页（logoutCallsApiAndGoesToLogin）", async () => {
    vi.mocked(logout).mockResolvedValue(undefined);
    renderMenu(<UserMenu user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "爱丽丝" }));
    // 下拉菜单渲染在 portal 里，点开之后才出现在文档里
    await user.click(await screen.findByRole("menuitem", { name: "退出登录" }));

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(logout).toHaveBeenCalledTimes(1);
  });
});
