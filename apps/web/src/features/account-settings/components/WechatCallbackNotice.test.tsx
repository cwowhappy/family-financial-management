import { render, screen } from "@testing-library/react";
import { ConfigProvider } from "antd";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WechatCallbackNotice } from "./WechatCallbackNotice";

// 地址栏参数的替身是可变的：replace 被调之后参数就没有了（照真实 router
// 的行为），才断言得出“参数清掉之后提示还在文档里”
const params = vi.hoisted(() => ({ current: new URLSearchParams() }));
const replace = vi.hoisted(() =>
  vi.fn(() => {
    params.current = new URLSearchParams();
  }),
);
const useSearchParams = vi.hoisted(() => vi.fn(() => params.current));
const usePathname = vi.hoisted(() => vi.fn(() => "/settings/account"));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname,
  useSearchParams,
}));

/** 给地址栏参数的替身设值。 */
function givenParams(query: string) {
  params.current = new URLSearchParams(query);
}

function renderNotice() {
  return render(
    <ConfigProvider>
      <WechatCallbackNotice />
    </ConfigProvider>,
  );
}

describe("微信回调的提示条（WEB-U74）", () => {
  beforeEach(() => {
    givenParams("");
    replace.mockClear();
    usePathname.mockClear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it.each([
    ["bound", "微信已绑定"],
    ["taken", "这个微信已被其它账号使用"],
    ["failed", "没有完成绑定，请重试"],
  ])(
    "wechat=%s 时显示“%s”，清参数之后提示仍在（WEB-U74）",
    async (value, message) => {
      givenParams(`wechat=${value}`);
      const { rerender } = renderNotice();

      expect(screen.getByText(message)).toBeInTheDocument();
      // 清掉参数的地址不带查询串，刷新不会重复弹
      expect(replace).toHaveBeenCalledWith("/settings/account");
      expect(replace).not.toHaveBeenCalledWith(
        expect.stringContaining("wechat"),
      );

      // replace 之后路由器刷新：参数已经没了，提示从状态里渲染，不跟着消失
      rerender(
        <ConfigProvider>
          <WechatCallbackNotice />
        </ConfigProvider>,
      );
      expect(screen.getByText(message)).toBeInTheDocument();
    },
  );

  it("地址里没有参数时不显示提示，也不改地址（WEB-U74）", () => {
    givenParams("");
    const { container } = renderNotice();

    expect(container).toBeEmptyDOMElement();
    expect(replace).not.toHaveBeenCalled();
  });

  it("刷新后以清过参数的地址进来不重复弹（WEB-U74）", () => {
    givenParams("wechat=taken");
    const first = renderNotice();
    expect(screen.getByText("这个微信已被其它账号使用")).toBeInTheDocument();
    expect(replace).toHaveBeenCalledTimes(1);
    first.unmount();

    // 刷新：地址已经被上一次清成无参数，重新挂载不再弹
    givenParams("");
    const second = renderNotice();
    expect(second.container).toBeEmptyDOMElement();
    expect(replace).toHaveBeenCalledTimes(1);
  });
});
