import { render, screen } from "@testing-library/react";
import { ConfigProvider } from "antd";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WechatCallbackNotice } from "./WechatCallbackNotice";

// 路由的读法换成替身：地址里的参数由用例各自给，清参数看 replace 收到了什么
const replace = vi.hoisted(() => vi.fn());
const useSearchParams = vi.hoisted(() => vi.fn());
const usePathname = vi.hoisted(() => vi.fn(() => "/settings/account"));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname,
  useSearchParams,
}));

function renderNotice() {
  return render(
    <ConfigProvider>
      <WechatCallbackNotice />
    </ConfigProvider>,
  );
}

describe("微信回调的提示条（WEB-U74）", () => {
  beforeEach(() => {
    replace.mockClear();
    usePathname.mockClear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("wechat=bound 时显示微信已绑定，显示后把参数从地址里清掉（WEB-U74）", () => {
    useSearchParams.mockReturnValue(new URLSearchParams("wechat=bound"));
    renderNotice();

    expect(screen.getByText("微信已绑定")).toBeInTheDocument();
    // 清掉参数的地址不带查询串，刷新不会重复弹
    expect(replace).toHaveBeenCalledWith("/settings/account");
    expect(replace).not.toHaveBeenCalledWith(expect.stringContaining("wechat"));
  });

  it("wechat=taken 时显示这个微信已被其它账号使用（WEB-U74）", () => {
    useSearchParams.mockReturnValue(new URLSearchParams("wechat=taken"));
    renderNotice();

    expect(screen.getByText("这个微信已被其它账号使用")).toBeInTheDocument();
    expect(replace).toHaveBeenCalledWith("/settings/account");
  });

  it("wechat=failed 时显示没有完成绑定，请重试（WEB-U74）", () => {
    useSearchParams.mockReturnValue(new URLSearchParams("wechat=failed"));
    renderNotice();

    expect(screen.getByText("没有完成绑定，请重试")).toBeInTheDocument();
    expect(replace).toHaveBeenCalledWith("/settings/account");
  });

  it("地址里没有参数时不显示提示，也不改地址（WEB-U74）", () => {
    useSearchParams.mockReturnValue(new URLSearchParams());
    const { container } = renderNotice();

    expect(container).toBeEmptyDOMElement();
    expect(replace).not.toHaveBeenCalled();
  });
});
