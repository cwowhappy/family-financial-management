import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { UserResponse } from "@/lib/api/types.gen";
import { startWechatAuthorization } from "../api";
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
 * 测试用的渲染：提示从 antd 的 App 上下文取，包上真正的提供者；
 * 关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。
 */
function renderSection(ui: React.ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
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
    replace.mockClear();
    refresh.mockClear();
    assign.mockClear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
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
