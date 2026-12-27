import type { ReactElement } from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { aTransaction, aTransactionListResponse } from "../test-fixtures";
import { TransactionList } from "./TransactionList";

// 分页里换页要用 useRouter：换成替身，去了哪里看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh: vi.fn() }),
}));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderList(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 指向流水详情的链接（列表里每一行是一个链接）。 */
function detailLinks(): HTMLElement[] {
  return screen
    .getAllByRole("link")
    .filter((link) => link.getAttribute("href")?.startsWith("/transactions/"));
}

describe("流水列表（WEB-U10、WEB-U11）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("三笔按接口的顺序显示：收入正数带收入的样式、支出是负数、转账显示两个账户，带本金的那行有标记，共 3 笔（WEB-U10）", () => {
    const income = aTransaction({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61",
      type: "INCOME",
      amount: "500",
      transactionDate: "2026-12-25",
      accountName: "A",
      categoryId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71",
      categoryName: "工资",
      isPrincipalFlow: true,
      principalAmount: "500",
    });
    const expense = aTransaction({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c62",
      transactionDate: "2026-12-26",
    });
    const transfer = aTransaction({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c63",
      type: "TRANSFER",
      amount: "60",
      transactionDate: "2026-12-20",
      accountName: "A",
      categoryId: null,
      categoryName: null,
      toAccountId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
      toAccountName: "B",
    });
    renderList(
      <TransactionList
        list={aTransactionListResponse([income, expense, transfer], 1, 50, 3)}
      />,
    );

    // “共 n 笔”取自接口的 total，不是本页的行数
    expect(screen.getByText("共 3 笔")).toBeInTheDocument();
    // 三行按接口给的顺序（交易日期倒序、记账时间倒序），每行链到详情
    expect(detailLinks().map((link) => link.getAttribute("href"))).toEqual([
      `/transactions/${income.id}`,
      `/transactions/${expense.id}`,
      `/transactions/${transfer.id}`,
    ]);
    const [incomeLink, expenseLink, transferLink] = detailLinks();
    // 收入按正数显示，带收入的样式（绿色）
    expect(within(incomeLink).getByText("500.00")).toHaveClass(
      "ant-typography-success",
    );
    // 带本金金额的那一行显示“本金”标记
    expect(within(incomeLink).getByText("本金")).toBeInTheDocument();
    // 支出按负数显示，用默认的颜色（红色留给余额为负这类警示，设计 4.2 只要求收入带样式）
    expect(within(expenseLink).getByText("-12.50")).not.toHaveClass(
      "ant-typography-danger",
    );
    // 转账一行的分类位置显示“转出账户 → 转入账户”，金额是转出视角的负数
    expect(within(transferLink).getByText("A → B")).toBeInTheDocument();
    expect(within(transferLink).getByText("-60.00")).toBeInTheDocument();
    // 账户一列显示转出账户的名称
    expect(within(transferLink).getByText("A")).toBeInTheDocument();
  });

  it("空列表显示“还没有流水”和“记一笔”的入口（WEB-U11）", () => {
    renderList(
      <TransactionList list={aTransactionListResponse([], 1, 50, 0)} />,
    );

    expect(screen.getByText("还没有流水")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new?next=%2Ftransactions",
    );
  });

  it("越界的页码提示“这一页没有流水”，分页还在，没有记一笔的入口", () => {
    renderList(
      <TransactionList list={aTransactionListResponse([], 5, 50, 60)} />,
    );

    expect(screen.getByText("这一页没有流水")).toBeInTheDocument();
    // 分页照常显示，让人能点回有数据的页
    expect(screen.getByText("共 60 笔")).toBeInTheDocument();
    expect(screen.getByText("第 5 页，共 2 页")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "上一页" })).toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: "记一笔" }),
    ).not.toBeInTheDocument();
    // “还没有流水”是账本里一笔都没有时的提示，这里不该出现
    expect(screen.queryByText("还没有流水")).not.toBeInTheDocument();
  });

  it("带账户筛选时，“记一笔”的入口带上这个账户（WEB-U11）", () => {
    renderList(
      <TransactionList
        list={aTransactionListResponse([], 1, 50, 0)}
        accountId="0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"
      />,
    );

    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new?next=%2Ftransactions&accountId=0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    );
  });

  it("60 笔时第一页 50 行，有“下一页”没有“上一页”，点它后换到第 2 页（WEB-U11）", async () => {
    const user = userEvent.setup();
    const all = Array.from({ length: 60 }, (_, index) =>
      aTransaction({
        id: `0197bd5e-7b1c-7eee-9c46-3e9c1a2b3${index.toString().padStart(2, "0")}`,
      }),
    );
    renderList(
      <TransactionList
        list={aTransactionListResponse(all.slice(0, 50), 1, 50, 60)}
      />,
    );

    expect(detailLinks()).toHaveLength(50);
    expect(screen.getByText("共 60 笔")).toBeInTheDocument();
    expect(screen.getByText("第 1 页，共 2 页")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "上一页" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "下一页" }));
    expect(push).toHaveBeenCalledWith("/transactions?page=2");
  });

  it("第 2 页有“上一页”没有“下一页”，换页时带上账户的筛选（WEB-U11）", async () => {
    const user = userEvent.setup();
    renderList(
      <TransactionList
        list={aTransactionListResponse([aTransaction()], 2, 50, 60)}
        accountId="0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"
      />,
    );

    expect(screen.getByRole("button", { name: "上一页" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "下一页" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "上一页" }));
    expect(push).toHaveBeenCalledWith(
      "/transactions?page=1&accountId=0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    );
  });
});
