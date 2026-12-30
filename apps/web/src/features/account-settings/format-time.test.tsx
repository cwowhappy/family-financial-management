import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { hydrateRoot } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { FormattedDateTime, formatDateTime } from "./format-time";

/** 用本地时间的分量造 ISO 串：断言的期望文本不受机器时区的影响。 */
const LOCAL_ISO = new Date(2026, 0, 5, 8, 30).toISOString();

describe("会话时间的显示格式（formatDateTime 的口径）", () => {
  it("按浏览器的本地化显示成 年月日 + 时:分", () => {
    expect(formatDateTime(LOCAL_ISO)).toBe("2026年1月5日 08:30");
  });

  // Task 19 评审轻微 5：坏数据不能把整个列表拖崩
  it("解析不出的字符串显示占位符", () => {
    expect(formatDateTime("不是时间")).toBe("—");
  });
});

describe("时间在水合之后格式化（F-004 遗留第 7 条）", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("服务端渲染的 HTML 出原始的 ISO 串，水合不报不一致，水合之后换成格式化文本", async () => {
    const element = (
      <FormattedDateTime iso={LOCAL_ISO} format={formatDateTime} />
    );

    // 服务端渲染：出原始的串（两边的首帧一致，不再有水合不一致）。旧实现
    // （服务端也格式化）在这两条断言上就会红：HTML 里是格式化的文本、没有
    // 原始串
    const html = renderToString(element);
    expect(html).toContain(LOCAL_ISO);
    expect(html).not.toContain("2026年1月5日");

    // 水合之后换成格式化的文本。最后那条“console.error 未调”没有额外的
    // 判别力：formatter 是模块加载时建好的（替身换不动 Intl），同一个进程、
    // 同一个时区里旧实现也不会报不一致——判别力来自上面的断言，这条留着
    // 是多一层的回归观察
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => {});
    const container = document.createElement("div");
    container.innerHTML = html;
    hydrateRoot(container, element);

    await waitFor(() => expect(container.textContent).not.toContain(LOCAL_ISO));
    expect(container.textContent).toContain("2026年1月5日");
    expect(consoleError).not.toHaveBeenCalled();
  });

  it("纯客户端渲染首帧就是格式化后的文本（列表里的现有组件测试不用改）", () => {
    render(<FormattedDateTime iso={LOCAL_ISO} format={formatDateTime} />);

    expect(screen.getByText(/2026年1月5日/)).toBeInTheDocument();
  });
});
