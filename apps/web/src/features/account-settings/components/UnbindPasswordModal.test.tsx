import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import { UnbindPasswordModal } from "./UnbindPasswordModal";

// 路由的跳转换成替身：解绑成功后组件刷新登录态，看替身有没有被调
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

/**
 * 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮
 * 自动加的空格。
 */
function renderModal(ui: React.ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

describe("解绑的对话框（WEB-U72）", () => {
  beforeEach(() => {
    replace.mockClear();
    refresh.mockClear();
  });

  it("提交的是输入的当前密码；密码不对时说明落在密码输入框下（WEB-U72）", async () => {
    const unbind = vi
      .fn()
      .mockRejectedValue(
        new ApiError("ACC_WRONG_CURRENT_PASSWORD", "当前密码不对"),
      );
    const onClose = vi.fn();
    renderModal(
      <UnbindPasswordModal
        open
        title="解绑手机号"
        unbind={unbind}
        onClose={onClose}
      />,
    );
    const user = userEvent.setup();

    await user.type(screen.getByLabelText("当前密码"), "wrong-password");
    await user.click(screen.getByRole("button", { name: "解绑" }));

    const message = await screen.findByText("当前密码不对");
    // 密码错误对得上 currentPassword 这个字段，说明落在密码输入框下（设计 4.2）
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("当前密码"),
    );
    expect(message.closest(".ant-alert")).not.toBeInTheDocument();
    // 明细落了框下就不该再有多出来的“请求没有成功”提示条
    expect(screen.queryByText("请求没有成功")).not.toBeInTheDocument();
    expect(unbind).toHaveBeenCalledTimes(1);
    expect(unbind).toHaveBeenCalledWith("wrong-password");
    // 还没有解绑成功：对话框不关、登录态不刷新
    expect(onClose).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("取消后关闭；再打开时输入和错误都是新的（WEB-U72）", async () => {
    const unbind = vi
      .fn()
      .mockRejectedValue(
        new ApiError("ACC_WRONG_CURRENT_PASSWORD", "当前密码不对"),
      );
    const onClose = vi.fn();
    const { rerender } = renderModal(
      <UnbindPasswordModal
        open
        title="解绑手机号"
        unbind={unbind}
        onClose={onClose}
      />,
    );
    const user = userEvent.setup();

    await user.type(screen.getByLabelText("当前密码"), "wrong-password");
    await user.click(screen.getByRole("button", { name: "解绑" }));
    await screen.findByText("当前密码不对");

    // 取消：对话框关掉（父组件收到的回调）
    await user.click(screen.getByRole("button", { name: "取消" }));
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(unbind).toHaveBeenCalledTimes(1);

    // 父组件把 open 关掉再打开：上一次的密码和错误不留下
    rerender(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <AntdApp>
          <UnbindPasswordModal
            open={false}
            title="解绑手机号"
            unbind={unbind}
            onClose={onClose}
          />
        </AntdApp>
      </ConfigProvider>,
    );
    rerender(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <AntdApp>
          <UnbindPasswordModal
            open
            title="解绑手机号"
            unbind={unbind}
            onClose={onClose}
          />
        </AntdApp>
      </ConfigProvider>,
    );
    expect(screen.getByLabelText("当前密码")).toHaveValue("");
    expect(screen.queryByText("当前密码不对")).not.toBeInTheDocument();
  });

  it("密码正确时对话框关闭并刷新登录态（WEB-U72）", async () => {
    const unbind = vi.fn().mockResolvedValue({});
    const onClose = vi.fn();
    renderModal(
      <UnbindPasswordModal
        open
        title="解绑微信"
        unbind={unbind}
        onClose={onClose}
      />,
    );
    const user = userEvent.setup();

    await user.type(screen.getByLabelText("当前密码"), "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "解绑" }));

    await vi.waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    expect(unbind).toHaveBeenCalledWith("correct-horse-battery");
    // 解绑成功后刷新，页面重新取 /users/me（设计 4.4）
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});
