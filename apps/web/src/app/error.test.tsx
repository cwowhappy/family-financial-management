import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { describe, expect, it, vi } from "vitest";
import ErrorPage from "./error";

/**
 * 错误页是客户端组件，直接渲染。提供者和真实应用的一样给 ConfigProvider，
 * 关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。
 */
function renderErrorPage({
  error,
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <ErrorPage error={error} retry={retry} />
    </ConfigProvider>,
  );
}

describe("根级的错误页", () => {
  it("取数失败后显示说明和重试的入口，不显示错误的原始信息", () => {
    renderErrorPage({
      // 服务端错误在生产环境的 message 里可能有内部细节（Next 替换掉了），
      // 这里故意放一句敏感的话，断言它不出现在页面上
      error: Object.assign(new Error("内部细节：数据库连接串 postgres://…"), {
        digest: "abc123",
      }),
      retry: vi.fn(),
    });

    expect(screen.getByText("页面没有加载出来")).toBeInTheDocument();
    expect(screen.getByText(/可以重试/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "重试" })).toBeInTheDocument();
    // 原始信息不给用户看，只显示 Next 生成的错误标识
    expect(screen.queryByText(/postgres/)).not.toBeInTheDocument();
    expect(screen.getByText("错误标识：abc123")).toBeInTheDocument();
  });

  it("服务端错误没有 digest 时不显示错误标识", () => {
    renderErrorPage({ error: new Error("任何内容"), retry: vi.fn() });

    expect(screen.queryByText(/错误标识/)).not.toBeInTheDocument();
  });

  it("不是 Error 的抛出值也能渲染，点重试会重新取页面", async () => {
    const retry = vi.fn();
    renderErrorPage({ error: "unexpected", retry });
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "重试" }));

    expect(retry).toHaveBeenCalledTimes(1);
  });
});
