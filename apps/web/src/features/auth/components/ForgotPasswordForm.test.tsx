import type { ReactElement } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ForgotPasswordForm } from "./ForgotPasswordForm";

// 忘记密码在这个 feature 里不调用任何接口；替身放着，用例断言它们没被调到
const login = vi.hoisted(() => vi.fn());
const register = vi.hoisted(() => vi.fn());
const logout = vi.hoisted(() => vi.fn());

vi.mock("../api", () => ({ login, register, logout }));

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

describe("忘记密码表单（WEB-U08）", () => {
  beforeEach(() => {
    login.mockReset();
    register.mockReset();
    logout.mockReset();
  });

  it("填用户名提交后提示联系产品负责人重置，不发接口请求（WEB-U08）", async () => {
    renderForm(<ForgotPasswordForm />);
    const user = userEvent.setup();
    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.click(screen.getByRole("button", { name: "提交" }));

    // 提示的整句里带标点和括号，断言稳定的片段就够了
    const hint = await screen.findByText(/还没有绑定手机号/);
    expect(hint).toHaveTextContent(/联系产品负责人/);
    expect(login).not.toHaveBeenCalled();
    expect(register).not.toHaveBeenCalled();
    expect(logout).not.toHaveBeenCalled();
  });

  it("用户名空着提交时提示必填，不显示重置的说明", async () => {
    renderForm(<ForgotPasswordForm />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "提交" }));

    expect(await screen.findByText("请输入用户名")).toBeInTheDocument();
    expect(screen.queryByText(/还没有绑定手机号/)).not.toBeInTheDocument();
    expect(login).not.toHaveBeenCalled();
  });
});
