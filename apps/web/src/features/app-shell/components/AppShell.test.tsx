import type { ReactElement } from "react";
import { render, screen } from "@testing-library/react";
import { ConfigProvider } from "antd";
import { describe, expect, it, vi } from "vitest";
import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";
import { useCurrentLedger } from "./current-ledger";
import { AppShell } from "./AppShell";

// 页头里的 next/link 和用户菜单要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderShell(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 造一个已登录的用户。 */
function aUser(): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
  };
}

/** 造一个当前的个人账本。 */
function aLedger(): LedgerResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    createdAt: "2026-12-27T08:00:00Z",
  };
}

describe("应用外壳", () => {
  it("页头有产品名、五个导航项和账本的名称", () => {
    renderShell(
      <AppShell user={aUser()} ledger={aLedger()}>
        <p>页面内容</p>
      </AppShell>,
    );

    expect(
      screen.getByRole("link", { name: "家庭财务管理系统" }),
    ).toHaveAttribute("href", "/");
    expect(screen.getByRole("link", { name: "首页" })).toHaveAttribute(
      "href",
      "/",
    );
    expect(screen.getByRole("link", { name: "流水" })).toHaveAttribute(
      "href",
      "/transactions",
    );
    expect(screen.getByRole("link", { name: "账户" })).toHaveAttribute(
      "href",
      "/accounts",
    );
    expect(screen.getByRole("link", { name: "分类与标签" })).toHaveAttribute(
      "href",
      "/settings/categories",
    );
    expect(screen.getByRole("link", { name: "设置" })).toHaveAttribute(
      "href",
      "/settings/account",
    );
    // 导航的顺序：首页、流水、账户、分类与标签、设置（设计 4.1）
    const navLinks = Array.from(
      screen.getByRole("navigation").querySelectorAll("a"),
    );
    expect(navLinks.map((link) => link.textContent)).toEqual([
      "首页",
      "流水",
      "账户",
      "分类与标签",
      "设置",
    ]);
    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("页面内容")).toBeInTheDocument();
  });

  it("WEB-U30：导航在账户后面有分类与标签，指向 /settings/categories", () => {
    renderShell(
      <AppShell user={aUser()} ledger={aLedger()}>
        <p>页面内容</p>
      </AppShell>,
    );

    const navLinks = Array.from(
      screen.getByRole("navigation").querySelectorAll("a"),
    );
    const labels = navLinks.map((link) => link.textContent);
    expect(labels.indexOf("分类与标签")).toBe(labels.indexOf("账户") + 1);
    expect(screen.getByRole("link", { name: "分类与标签" })).toHaveAttribute(
      "href",
      "/settings/categories",
    );
  });

  it("把当前账本交给子组件的客户端组件", () => {
    function ShowLedgerId() {
      const ledger = useCurrentLedger();
      return <p>子组件读到的账本：{ledger.id}</p>;
    }
    const ledger = aLedger();
    renderShell(
      <AppShell user={aUser()} ledger={ledger}>
        <ShowLedgerId />
      </AppShell>,
    );

    expect(
      screen.getByText(`子组件读到的账本：${ledger.id}`),
    ).toBeInTheDocument();
  });
});
