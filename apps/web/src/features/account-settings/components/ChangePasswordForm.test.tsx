import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { changePassword } from "../api";
import { ChangePasswordForm } from "./ChangePasswordForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ changePassword: vi.fn() }));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderForm(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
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
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
  };
}

/** 填上当前密码、新密码、确认密码并点修改密码。 */
async function fillAndSubmit(user: UserEvent) {
  await user.type(screen.getByLabelText("当前密码"), "old-password");
  await user.type(screen.getByLabelText("新密码"), "correct-horse-battery");
  await user.type(screen.getByLabelText("确认密码"), "correct-horse-battery");
  await user.click(screen.getByRole("button", { name: "修改密码" }));
}

describe("修改密码表单（WEB-U12、WEB-U13）", () => {
  beforeEach(() => {
    vi.mocked(changePassword).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("当前密码、新密码、确认密码都必填，没有发请求", async () => {
    renderForm(<ChangePasswordForm next="/" />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "修改密码" }));

    expect(await screen.findByText("请输入当前密码")).toBeInTheDocument();
    expect(screen.getByText("请输入新密码")).toBeInTheDocument();
    expect(screen.getByText("请再次输入密码")).toBeInTheDocument();
    expect(changePassword).not.toHaveBeenCalled();
  });

  it("成功后回到 next 指的页面并刷新登录态（WEB-U13）", async () => {
    vi.mocked(changePassword).mockResolvedValue(aUser());
    renderForm(<ChangePasswordForm next="/settings/account" />);
    await fillAndSubmit(userEvent.setup());

    expect(changePassword).toHaveBeenCalledWith({
      currentPassword: "old-password",
      newPassword: "correct-horse-battery",
    });
    await waitFor(() =>
      expect(replace).toHaveBeenCalledWith("/settings/account"),
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("接口返回 ACC_WRONG_CURRENT_PASSWORD 时在表单上方显示说明（WEB-U12 的前半）", async () => {
    vi.mocked(changePassword).mockRejectedValue(
      new ApiError("ACC_WRONG_CURRENT_PASSWORD", "当前密码不对"),
    );
    renderForm(<ChangePasswordForm next="/" />);
    await fillAndSubmit(userEvent.setup());

    const message = await screen.findByText("当前密码不对");
    // 说明显示在表单上方的提示条里，不在输入框下
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    // 按钮恢复可用，可以重新提交（WEB-U02 同一条规则）
    expect(screen.getByRole("button", { name: "修改密码" })).toBeEnabled();
  });

  it("新密码不足 8 个码点时提示，不发请求", async () => {
    renderForm(<ChangePasswordForm next="/" />);
    const user = userEvent.setup();
    // 四个表情符号是 4 个码点，但按 UTF-16 的长度数是 8：
    // 长度按码点数才算对，按字符串长度就会漏掉这个用例
    await user.type(screen.getByLabelText("当前密码"), "old-password");
    await user.type(screen.getByLabelText("新密码"), "😀😀😀😀");
    await user.type(screen.getByLabelText("确认密码"), "😀😀😀😀");
    await user.click(screen.getByRole("button", { name: "修改密码" }));

    const error = await screen.findByText("密码要 8 到 64 个字符");
    expect(error.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("新密码"),
    );
    expect(changePassword).not.toHaveBeenCalled();
  });

  it("两次输入的密码不一致就提示，不发请求", async () => {
    renderForm(<ChangePasswordForm next="/" />);
    const user = userEvent.setup();
    await user.type(screen.getByLabelText("当前密码"), "old-password");
    await user.type(screen.getByLabelText("新密码"), "correct-horse-battery");
    await user.type(screen.getByLabelText("确认密码"), "different-horse");
    await user.click(screen.getByRole("button", { name: "修改密码" }));

    const mismatchError = await screen.findByText("两次输入的密码不一致");
    // 提示落在确认密码的输入框所在的表单项里，不是表单上方的说明
    expect(mismatchError.closest(".ant-form-item")).toContainElement(
      screen.getByText("确认密码"),
    );
    expect(mismatchError.closest(".ant-alert")).not.toBeInTheDocument();
    expect(changePassword).not.toHaveBeenCalled();
  });

  // Task 19 的设置页用这个扩展点：成功后留在本页，由调用方提示结果
  it("传入成功回调时不跳转，清空表单，改由调用方处理成功的结果", async () => {
    const onSuccess = vi.fn();
    vi.mocked(changePassword).mockResolvedValue(aUser());
    renderForm(<ChangePasswordForm next="/" onSuccess={onSuccess} />);
    await fillAndSubmit(userEvent.setup());

    await waitFor(() => expect(onSuccess).toHaveBeenCalledTimes(1));
    expect(replace).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
    // 成功后清空表单：旧密码和新密码不留在页面上（Task 19 评审轻微 1）
    expect(screen.getByLabelText("当前密码")).toHaveValue("");
    expect(screen.getByLabelText("新密码")).toHaveValue("");
    expect(screen.getByLabelText("确认密码")).toHaveValue("");
  });
});
