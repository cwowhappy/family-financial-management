import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { hydrateRoot } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { FormattedDateTime, formatDateTime } from "./format-time";

describe("时间在水合之后格式化（F-004 遗留第 7 条）", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("formatDateTime 的口径不变：本地的时间文本，坏数据给占位符", () => {
    expect(formatDateTime("2026-01-05T00:30:00Z")).toMatch(
      /2026年1月5日 \d{2}:30/,
    );
    expect(formatDateTime("not-a-date")).toBe("—");
  });

  it("服务端渲染的 HTML 出原始的 ISO 串，水合不报不一致，水合之后换成格式化文本", async () => {
    const iso = "2026-01-05T00:30:00Z";
    const element = <FormattedDateTime iso={iso} format={formatDateTime} />;

    // 服务端渲染：出原始的串（两边的首帧一致，不再有水合不一致）
    const html = renderToString(element);
    expect(html).toContain(iso);
    expect(html).not.toContain("2026年1月5日");

    // 用服务端的 HTML 起水合（jsdom 里没有真实的流式水合，直接 hydrate）
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => {});
    const container = document.createElement("div");
    container.innerHTML = html;
    hydrateRoot(container, element);

    // 水合之后换成格式化的文本；整个过程控制台没有水合不一致的报错
    await waitFor(() => expect(container.textContent).not.toContain(iso));
    expect(container.textContent).toMatch(/2026年1月5日/);
    expect(consoleError).not.toHaveBeenCalled();
  });

  it("纯客户端渲染首帧就是格式化后的文本（现有的组件测试不用改）", () => {
    render(
      <FormattedDateTime iso="2026-01-05T00:30:00Z" format={formatDateTime} />,
    );

    expect(screen.getByText(/2026年1月5日/)).toBeInTheDocument();
  });
});
