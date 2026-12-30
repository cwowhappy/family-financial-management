import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { startWechatAuthorization, unbindWechat } from "../api";
import { WechatSection } from "./WechatSection";

// 路由的跳转换成替身（组件本身不跳转，这里只是渲染要用的钩子）
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  startWechatAuthorization: vi.fn(),
  unbindWechat: vi.fn(),
}));

// jsdom 不实现导航：把 window.location 换成带替身 assign 的对象再渲染，
// 断言组件把授权地址交给了 assign（设计 4.2 定的是可替换的 assign）
const assign = vi.fn();

/**
 * 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮
 * 自动加的空格。
 */
function renderSection(ui: React.ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 造一个用户，缺省是没绑微信的 alice。 */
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

describe("微信一项（WEB-U73）", () => {
  beforeEach(() => {
    Object.defineProperty(window, "location", {
      value: { assign },
      configurable: true,
    });
    vi.mocked(startWechatAuthorization).mockReset();
    vi.mocked(unbindWechat).mockReset();
    replace.mockClear();
    refresh.mockClear();
    assign.mockClear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("发起授权失败时提示接口的说明，不跳转", async () => {
    vi.mocked(startWechatAuthorization).mockRejectedValue(
      new ApiError("ACC_WECHAT_ALREADY_BOUND", "已绑定微信，不能重复绑定"),
    );
    renderSection(<WechatSection user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "绑定微信" }));

    expect(
      await screen.findByText("已绑定微信，不能重复绑定"),
    ).toBeInTheDocument();
    // 提示是行内的 Alert（账号安全页的错误面），不是转瞬即逝的轻提示
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "已绑定微信，不能重复绑定",
    );
    expect(startWechatAuthorization).toHaveBeenCalledTimes(1);
    // 发起失败就停在原地，不跳转
    expect(assign).not.toHaveBeenCalled();
  });

  it("解绑走的是解绑微信的接口（父组件到对话框的接线）", async () => {
    vi.mocked(unbindWechat).mockResolvedValue(aUser());
    renderSection(<WechatSection user={aUser({ wechatBound: true })} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "解绑" }));
    await user.type(screen.getByLabelText("当前密码"), "correct-horse-battery");
    await user.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "解绑" }),
    );

    await waitFor(() => expect(unbindWechat).toHaveBeenCalledTimes(1));
    expect(unbindWechat).toHaveBeenCalledWith({
      currentPassword: "correct-horse-battery",
    });
    // 解绑成功后对话框关掉，登录态由共用的对话框刷新
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("点绑定微信调一次发起授权的接口，并跳到返回的授权地址（WEB-U73）", async () => {
    const authorizationUrl =
      "https://open.weixin.qq.com/connect/qrconnect?appid=wx1&state=abc";
    vi.mocked(startWechatAuthorization).mockResolvedValue({
      authorizationUrl,
    });
    renderSection(<WechatSection user={aUser()} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "绑定微信" }));

    await waitFor(() => expect(assign).toHaveBeenCalledTimes(1));
    expect(startWechatAuthorization).toHaveBeenCalledTimes(1);
    expect(startWechatAuthorization).toHaveBeenCalledWith();
    // 跳转的目标就是接口返回的授权地址
    expect(assign).toHaveBeenCalledWith(authorizationUrl);
  });

  it("已绑定的显示已绑定和解绑，不显示绑定按钮和微信标识（WEB-U73）", () => {
    renderSection(<WechatSection user={aUser({ wechatBound: true })} />);

    expect(screen.getByText("已绑定")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "解绑" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "绑定微信" }),
    ).not.toBeInTheDocument();
    // 不返回标识也就不显示标识（需求第 21 条）
    expect(screen.queryByText(/openid/i)).not.toBeInTheDocument();
  });
});
