import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import ChangePasswordPage from "./page";

// 表单里的 useRouter 和 next/link 要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

describe("改密码页（WEB-U13）", () => {
  it("顶上有说明为什么要先改密码，下面是修改密码的表单", async () => {
    const ui = await ChangePasswordPage({
      // PageProps 的 params 这个页面用不到，按生成的类型补一个空的
      params: Promise.resolve({}),
      searchParams: Promise.resolve({ next: "/" }),
    });
    render(ui);

    expect(
      screen.getByText("这个账号的密码被重置过，要先改密码才能继续使用。"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("当前密码")).toBeInTheDocument();
    expect(screen.getByLabelText("新密码")).toBeInTheDocument();
    expect(screen.getByLabelText("确认密码")).toBeInTheDocument();
  });
});
