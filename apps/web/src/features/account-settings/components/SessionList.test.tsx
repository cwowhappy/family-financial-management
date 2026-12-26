import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App as AntdApp, ConfigProvider } from "antd";
import zhCN from "antd/locale/zh_CN";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { SessionResponse } from "@/lib/api/types.gen";
import { fetchSessions, revokeSession } from "../api";
import { SessionList } from "./SessionList";

// 路由的跳转换成替身：退出登录后去了哪里，看替身收到了什么地址；
// 组件在 replace 之后还会刷新路由器的状态，一并换成替身
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ fetchSessions: vi.fn(), revokeSession: vi.fn() }));

/**
 * 测试用的渲染：列表用 TanStack Query 取数、成功和失败的提示从 antd 的 App
 * 上下文取，包上真正的提供者（locale 和真实应用的 Providers 一样配中文）；
 * QueryClient 关掉重试，出错时不拖慢用例。关掉波纹动效（jsdom 没有伪元素
 * 的计算样式）和两字按钮自动加的空格。
 */
function renderSessionList(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
        locale={zhCN}
      >
        <AntdApp>{ui}</AntdApp>
      </ConfigProvider>
    </QueryClientProvider>,
  );
}

/**
 * 用本地时区造 ISO 的时间字符串：时间的显示交给浏览器的本地化，时区跟着
 * 环境走，用本地时间造数再用同一规则算出期望文本，断言才不受机器时区影响。
 */
function isoAt(
  year: number,
  month: number,
  day: number,
  hour: number,
  minute: number,
): string {
  return new Date(year, month - 1, day, hour, minute).toISOString();
}

/** 会话时间显示成的文本（和组件同一规则：zh-CN 的 medium 日期加 short 时间）。 */
function displayedAt(iso: string): string {
  return new Intl.DateTimeFormat("zh-CN", {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(new Date(iso));
}

/** 造一个会话。 */
function aSession(overrides: Partial<SessionResponse> = {}): SessionResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    createdAt: isoAt(2026, 12, 1, 8, 0),
    expiresAt: isoAt(2026, 12, 31, 8, 0),
    lastUsedAt: isoAt(2026, 12, 27, 9, 15),
    ipAddress: "203.0.113.7",
    userAgent: "Mozilla/5.0 (Macintosh) Chrome/126.0",
    isCurrent: false,
    ...overrides,
  };
}

describe("会话列表（WEB-U10、WEB-U11）", () => {
  beforeEach(() => {
    vi.mocked(fetchSessions).mockReset();
    vi.mocked(revokeSession).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("两项都显示登录时间、最近使用、地址和客户端，当前的一项有标记，按钮是退出登录，另一项是结束会话（WEB-U10）", async () => {
    const current = aSession({ isCurrent: true });
    // 两项的时间各不相同，四个字段的文本才都能唯一地找到
    const other = aSession({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
      createdAt: isoAt(2026, 11, 20, 21, 5),
      lastUsedAt: isoAt(2026, 12, 26, 18, 40),
      ipAddress: "198.51.100.4",
      userAgent: "Mozilla/5.0 (iPhone) Safari/17.0",
    });
    vi.mocked(fetchSessions).mockResolvedValue({ items: [current, other] });
    renderSessionList(<SessionList />);

    expect(await screen.findByText("当前设备")).toBeInTheDocument();
    // 列表是语义化的 ul/li，两项都在
    expect(screen.getAllByRole("listitem")).toHaveLength(2);
    expect(
      screen.getByRole("button", { name: "退出登录" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "结束会话" }),
    ).toBeInTheDocument();
    for (const session of [current, other]) {
      expect(
        screen.getByText(`登录时间：${displayedAt(session.createdAt)}`),
      ).toBeInTheDocument();
      expect(
        screen.getByText(`最近使用：${displayedAt(session.lastUsedAt)}`),
      ).toBeInTheDocument();
      expect(
        screen.getByText(`地址：${session.ipAddress}`),
      ).toBeInTheDocument();
      expect(
        screen.getByText(`客户端：${session.userAgent}`),
      ).toBeInTheDocument();
    }
  });

  it("地址和客户端没有记录时显示占位符", async () => {
    vi.mocked(fetchSessions).mockResolvedValue({
      items: [aSession({ ipAddress: null, userAgent: null })],
    });
    renderSessionList(<SessionList />);

    expect(await screen.findByText("地址：—")).toBeInTheDocument();
    expect(screen.getByText("客户端：—")).toBeInTheDocument();
  });

  // Task 19 评审轻微 2：取数失败的提示分支此前零覆盖
  it("取数失败时显示接口返回的说明", async () => {
    vi.mocked(fetchSessions).mockRejectedValue(
      new ApiError("NETWORK_ERROR", "连接不上服务，请检查网络后重试"),
    );
    renderSessionList(<SessionList />);

    // 说明显示在提示条里，没有列表
    expect(
      await screen.findByText("连接不上服务，请检查网络后重试"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("连接不上服务，请检查网络后重试").closest(".ant-alert"),
    ).toBeInTheDocument();
    expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
  });

  it("点另一项的结束会话并确认后列表重新取数，那一项消失，提示成功（WEB-U11）", async () => {
    const current = aSession({ isCurrent: true });
    const other = aSession({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
      userAgent: "Mozilla/5.0 (iPhone) Safari/17.0",
    });
    vi.mocked(fetchSessions)
      .mockResolvedValueOnce({ items: [current, other] })
      .mockResolvedValueOnce({ items: [current] });
    vi.mocked(revokeSession).mockResolvedValue(undefined);
    renderSessionList(<SessionList />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: "结束会话" }));
    await user.click(await screen.findByRole("button", { name: "确定" }));

    expect(revokeSession).toHaveBeenCalledWith(other.id);
    // 列表重新取数：替身被再次调用，取回的列表里没有刚结束的那一项
    await waitFor(() => expect(fetchSessions).toHaveBeenCalledTimes(2));
    expect(await screen.findByText("会话已结束")).toBeInTheDocument();
    await waitFor(() =>
      expect(
        screen.queryByText(`客户端：${other.userAgent}`),
      ).not.toBeInTheDocument(),
    );
    // 当前的一项还在
    expect(
      screen.getByText(`客户端：${current.userAgent}`),
    ).toBeInTheDocument();
  });

  it("点当前设备的退出登录后结束会话并回到登录页", async () => {
    const current = aSession({ isCurrent: true });
    const other = aSession({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50" });
    vi.mocked(fetchSessions).mockResolvedValue({ items: [current, other] });
    vi.mocked(revokeSession).mockResolvedValue(undefined);
    renderSessionList(<SessionList />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: "退出登录" }));

    expect(revokeSession).toHaveBeenCalledWith(current.id);
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
  });
});
