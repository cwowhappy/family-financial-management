import type { ReactElement } from "react";
import { render, screen } from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { changePassword } from "../api";
import { ChangePasswordSection } from "./ChangePasswordSection";

// 路由的跳转换成替身：设置页的用法成功后不跳转，用不调用替身来断言
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ changePassword: vi.fn() }));

/**
 * 测试用的渲染：成功的提示从 antd 的 App 上下文取，包上真正的提供者；
 * 关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。
 */
function renderSection(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

/** 造一个改密码成功后接口返回的用户。 */
function aUser(): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
  };
}

/** 填上当前密码、新密码、确认密码并点修改密码。 */
async function fillAndSubmit(user: UserEvent) {
  await user.type(screen.getByLabelText("当前密码"), "old-password");
  await user.type(screen.getByLabelText("新密码"), "correct-horse-battery");
  await user.type(screen.getByLabelText("确认密码"), "correct-horse-battery");
  await user.click(screen.getByRole("button", { name: "修改密码" }));
}

describe("设置页的修改密码（WEB-U12）", () => {
  beforeEach(() => {
    vi.mocked(changePassword).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("提交成功后留在本页，提示已修改、其它设备需要重新登录（WEB-U12 的前半）", async () => {
    vi.mocked(changePassword).mockResolvedValue(aUser());
    renderSection(<ChangePasswordSection />);
    await fillAndSubmit(userEvent.setup());

    expect(
      await screen.findByText("密码已修改，其它设备需要重新登录"),
    ).toBeInTheDocument();
    expect(changePassword).toHaveBeenCalledTimes(1);
    // 和改密码页的用法不同：留在当前页，不跳转也不刷新
    expect(replace).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("当前密码不对时在表单上方显示接口返回的说明，可以重新提交（WEB-U12 的后半）", async () => {
    vi.mocked(changePassword).mockRejectedValue(
      new ApiError("ACC_WRONG_CURRENT_PASSWORD", "当前密码不对"),
    );
    renderSection(<ChangePasswordSection />);
    await fillAndSubmit(userEvent.setup());

    const message = await screen.findByText("当前密码不对");
    // 说明显示在表单上方的提示条里，不在输入框下
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "修改密码" })).toBeEnabled();
  });
});
