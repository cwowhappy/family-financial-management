import type { ReactElement } from "react";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { aFamilyLedger, aLedger } from "@/features/app-shell/test-fixtures";
import { LedgerOverview } from "./LedgerOverview";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderOverview(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("账本概览（WEB-U01、WEB-U02）", () => {
  it("显示账本的名称、类型和本位币", () => {
    renderOverview(
      <LedgerOverview accounts={anAccountListResponse()} ledger={aLedger()} />,
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("个人账本")).toBeInTheDocument();
    // WEB-U09 的预期里有 CNY，任务说明写的是人民币，显示成“人民币（CNY）”
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
  });

  it("还没有资金账户时显示提示和添加的入口，不显示合计；四个记账入口照旧（WEB-U01）", () => {
    renderOverview(
      <LedgerOverview accounts={anAccountListResponse()} ledger={aLedger()} />,
    );

    expect(
      screen.getByText("还没有资金账户，请先添加资金账户"),
    ).toBeInTheDocument();
    // F-001 WEB-U09 的“没有添加的入口”由 F-002 的 WEB-U01 取代：
    // 空账户时给一个“添加资金账户”的按钮，链接到添加账户的页面
    expect(screen.getByRole("link", { name: "添加资金账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
    // 这时不显示合计（设计 4.2）
    expect(screen.queryByText(/现金账户余额合计/)).not.toBeInTheDocument();
    expect(screen.queryByText(/信用账户欠款合计/)).not.toBeInTheDocument();
    // 四个记账入口照旧显示（设计 4.2）
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new",
    );
    expect(screen.getByRole("link", { name: "转账" })).toHaveAttribute(
      "href",
      "/transfers/new",
    );
    expect(screen.getByRole("link", { name: "管理账户" })).toHaveAttribute(
      "href",
      "/accounts",
    );
    expect(screen.getByRole("link", { name: "全部流水" })).toHaveAttribute(
      "href",
      "/transactions",
    );
  });

  it("账户都是已归档的：显示“没有状态正常的资金账户”和添加的按钮，不显示合计，也不提示先添加（WEB-U01a）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse([anAccount({ status: "ARCHIVED" })])}
        ledger={aLedger()}
      />,
    );

    // 账户都在、只是全部归档了，不是“还没有资金账户”，文案分开
    expect(screen.getByText("没有状态正常的资金账户")).toBeInTheDocument();
    expect(
      screen.queryByText("还没有资金账户，请先添加资金账户"),
    ).not.toBeInTheDocument();
    // 两种空态都保留添加的入口
    expect(screen.getByRole("link", { name: "添加资金账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
    // 这时不显示合计（设计 4.2）
    expect(screen.queryByText(/现金账户余额合计/)).not.toBeInTheDocument();
    expect(screen.queryByText(/信用账户欠款合计/)).not.toBeInTheDocument();
    // 已归档的账户不进首页的列表
    expect(screen.queryByText("钱包现金")).not.toBeInTheDocument();
  });

  it("有账户时显示两项合计，四个记账入口都在（WEB-U02）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse([anAccount({ balance: "1234.50" })], {
          cashBalance: "1234.50",
          creditOutstanding: "0",
        })}
        ledger={aLedger()}
      />,
    );

    expect(screen.getByText("现金账户余额合计 1,234.50")).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    expect(
      screen.queryByText("还没有资金账户，请先添加资金账户"),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "转账" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "管理账户" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "全部流水" })).toBeInTheDocument();
  });

  it("映射表里没有的类型和币种原样显示代码", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aLedger({ type: "SAMPLE", baseCurrency: "USD" })}
      />,
    );

    expect(screen.getByText("SAMPLE")).toBeInTheDocument();
    expect(screen.getByText("USD")).toBeInTheDocument();
  });

  it("家庭账本显示“家庭账本”，后面带“全体成员可见”（WEB-U42）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aFamilyLedger()}
      />,
    );

    expect(screen.getByText("家庭账本（全体成员可见）")).toBeInTheDocument();
  });

  it("个人账本还是只显示“个人账本”，不带“全体成员可见”（WEB-U42）", () => {
    renderOverview(
      <LedgerOverview accounts={anAccountListResponse()} ledger={aLedger()} />,
    );

    expect(screen.getByText("个人账本")).toBeInTheDocument();
    expect(screen.queryByText(/全体成员可见/)).not.toBeInTheDocument();
  });
});
