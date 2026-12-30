import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { UserResponse } from "@/lib/api/types.gen";
import ChangePasswordPage from "./page";

// 表单里的 useRouter 和 next/link 要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 登录态换成替身：页面按 mustChangePassword 决定要不要显示顶上的说明
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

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

/** 渲染改密码页。 */
async function renderPage(next: string) {
  const ui = await ChangePasswordPage({
    // PageProps 的 params 这个页面用不到，按生成的类型补一个空的
    params: Promise.resolve({}),
    searchParams: Promise.resolve({ next }),
  });
  render(ui);
}

describe("改密码页（WEB-U13）", () => {
  beforeEach(() => {
    requireUser.mockReset();
  });

  it("必须先改密码的用户顶上看到为什么要先改密码的说明，下面是表单", async () => {
    requireUser.mockResolvedValue(aUser({ mustChangePassword: true }));
    await renderPage("/");

    expect(
      screen.getByText("这个账号的密码被重置过，要先改密码才能继续使用。"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("当前密码")).toBeInTheDocument();
    expect(screen.getByLabelText("新密码")).toBeInTheDocument();
    expect(screen.getByLabelText("确认密码")).toBeInTheDocument();
  });

  it("普通用户直接访问时只有表单，没有“密码被重置过”的说明", async () => {
    requireUser.mockResolvedValue(aUser());
    await renderPage("");

    expect(
      screen.queryByText("这个账号的密码被重置过，要先改密码才能继续使用。"),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText("当前密码")).toBeInTheDocument();
    expect(screen.getByLabelText("新密码")).toBeInTheDocument();
    expect(screen.getByLabelText("确认密码")).toBeInTheDocument();
  });
});
