import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { readSearch, toHref, type TransactionSearch } from "../search-params";
import {
  aGainLoss,
  aTransaction,
  aTransactionListResponse,
  aTransfer,
} from "../test-fixtures";
import { TransactionList } from "./TransactionList";

// 分页里换页要用 useRouter：换成替身，去了哪里看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh: vi.fn() }),
}));

// 币种清单走 TanStack Query（F-005）：替身在 apiClient 这一层，真实的
// useCurrencies 参与取数，decimalsOf/formatWithCurrency 读到的就是真实清单
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

/** 造一份当前的条件，缺省什么都不筛（地址栏是 /transactions 的形态）。 */
function aSearch(
  overrides: Partial<TransactionSearch> = {},
): TransactionSearch {
  return { ...readSearch({}, "2027-01-01"), ...overrides };
}

/** 测试用的渲染：币种清单用 Query 取数，包上关掉重试的 QueryClientProvider，关掉波纹动效和两字按钮自动加的空格。 */
function renderList(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>
    </ConfigProvider>,
  );
}

/** 指向流水详情的链接（列表里每一行是一个链接）。 */
function detailLinks(): HTMLElement[] {
  return screen
    .getAllByRole("link")
    .filter((link) => link.getAttribute("href")?.startsWith("/transactions/"));
}

/** F-004 WEB-U39 用的成员档案标识（李四的档案）。 */
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";

/** WEB-U10 的三笔：收入 500（带本金金额）、支出 12.50、转账 60（A → B）。 */
function theThreeTransactions() {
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
  return { income, expense, transfer };
}

describe("流水列表（WEB-U10）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("三笔按接口的顺序显示：收入正数带收入的样式、支出是负数、转账没选账户时按转出视角是负数，带本金的那行有标记，共 3 笔（WEB-U10）", () => {
    const { income, expense, transfer } = theThreeTransactions();
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([income, expense, transfer], 1, 50, 3)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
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
    // 转账一行的分类位置显示“转出账户 → 转入账户”，没选账户时照 F-002 是负数
    expect(within(transferLink).getByText("A → B")).toBeInTheDocument();
    expect(within(transferLink).getByText("-60.00")).toBeInTheDocument();
    // 账户一列显示转出账户的名称
    expect(within(transferLink).getByText("A")).toBeInTheDocument();
  });

  it("按账户筛选时转账的正负按所选账户定：只选转入账户是正数，转出转入都选了不带正负号（WEB-U26 经由列表）", () => {
    const { transfer } = theThreeTransactions();
    const view = renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([transfer], 1, 50, 1)}
        accountIds={["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51"]}
        hasUserFilter
        search={aSearch({
          accountIds: ["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51"],
        })}
      />,
    );
    // 只选了转入账户 B：钱进来，是正数
    expect(screen.getByText("60.00")).toBeInTheDocument();
    expect(screen.queryByText("-60.00")).not.toBeInTheDocument();

    view.rerender(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider
          client={
            new QueryClient({ defaultOptions: { queries: { retry: false } } })
          }
        >
          <TransactionList
            baseCurrency="CNY"
            list={aTransactionListResponse([transfer], 1, 50, 1)}
            accountIds={[
              "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
              "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
            ]}
            hasUserFilter
            search={aSearch({
              accountIds: [
                "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
                "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
              ],
            })}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    );
    // 转出和转入都在所选范围里：不带正负号
    expect(screen.getByText("60.00")).toBeInTheDocument();
  });
});

describe("流水列表的空态（WEB-U27）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("没有条件、一笔都没有：显示“本月还没有流水”，带“记一笔”和“查看全部”（WEB-U27）", () => {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([], 1, 50, 0)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    expect(screen.getByText("本月还没有流水")).toBeInTheDocument();
    expect(
      screen.queryByText("没有找到符合条件的结果"),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "记一笔" })).toHaveAttribute(
      "href",
      "/transactions/new?next=%2Ftransactions",
    );
    expect(screen.getByRole("link", { name: "查看全部" })).toHaveAttribute(
      "href",
      "/transactions?range=all",
    );
  });

  it("有条件、没有结果：显示“没有找到符合条件的结果”，带“清除筛选”，没有记一笔的入口（WEB-U27）", () => {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([], 1, 50, 0)}
        accountIds={[]}
        hasUserFilter
        search={aSearch()}
      />,
    );

    expect(screen.getByText("没有找到符合条件的结果")).toBeInTheDocument();
    expect(screen.queryByText("本月还没有流水")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "清除筛选" })).toHaveAttribute(
      "href",
      "/transactions",
    );
    expect(
      screen.queryByRole("link", { name: "记一笔" }),
    ).not.toBeInTheDocument();
    // 空态里没有分页
    expect(screen.queryByText(/第 \d+ 页/)).not.toBeInTheDocument();
  });
});

describe("流水列表（WEB-U11）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("60 笔时第一页 50 行，有“下一页”，分页把条件原样带上、只换 page（WEB-U11）", async () => {
    const user = userEvent.setup();
    const all = Array.from({ length: 60 }, (_, index) =>
      aTransaction({
        id: `0197bd5e-7b1c-7eee-9c46-3e9c1a2b3${index.toString().padStart(2, "0")}`,
      }),
    );
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse(all.slice(0, 50), 1, 50, 60)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch({ page: 1 })}
      />,
    );

    expect(detailLinks()).toHaveLength(50);
    expect(screen.getByText("共 60 笔")).toBeInTheDocument();
    expect(screen.getByText("第 1 页，共 2 页")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "下一页" }));
    expect(push).toHaveBeenCalledWith("/transactions?page=2");
  });

  it("第 2 页换页时把地址栏的条件（关键词、账户）原样带上（WEB-U28 的前一半）", async () => {
    const user = userEvent.setup();
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([aTransaction()], 2, 50, 60)}
        accountIds={["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"]}
        hasUserFilter
        search={aSearch({
          page: 2,
          keyword: "午饭",
          accountIds: ["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"],
        })}
      />,
    );

    await user.click(screen.getByRole("button", { name: "上一页" }));
    // 第 1 页不写 page（toHref 的口径，WEB-U21）：地址不带 page 就是第 1 页；
    // 浏览器地址栏显示解码后的文字，比较前先解码
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      `/transactions?q=午饭&accountId=0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50`,
    );
  });
});

describe("流水列表的详情链接（需求第 43 条，评审 H）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("列表带了条件时，行链接把列表的地址编码进 next，保存或删除后回到带条件的列表（评审 H）", () => {
    const { income } = theThreeTransactions();
    const search = aSearch({
      keyword: "午饭",
      accountIds: ["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"],
      page: 2,
    });
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([income], 2, 50, 1)}
        accountIds={["0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50"]}
        hasUserFilter
        search={search}
      />,
    );

    expect(detailLinks().map((link) => link.getAttribute("href"))).toEqual([
      `/transactions/${income.id}?next=${encodeURIComponent(toHref(search))}`,
    ]);
  });

  it("列表没有任何条件（地址就是 /transactions）时，行链接保持原样、不带 next（评审 H）", () => {
    const { income } = theThreeTransactions();
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([income], 1, 50, 1)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    expect(detailLinks().map((link) => link.getAttribute("href"))).toEqual([
      `/transactions/${income.id}`,
    ]);
  });

  it("列表带了成员条件时，行链接的 next 里编码着 member=…（F-004 WEB-U39 的链接断言）", () => {
    const { income } = theThreeTransactions();
    const search = aSearch({
      memberProfileIds: ["a", "b"],
      page: 2,
    });
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([income], 2, 50, 1)}
        accountIds={[]}
        hasUserFilter
        search={search}
      />,
    );

    expect(detailLinks().map((link) => link.getAttribute("href"))).toEqual([
      `/transactions/${income.id}?next=${encodeURIComponent(toHref(search))}`,
    ]);
    expect(toHref(search)).toContain("member=a&member=b");
  });
});

describe("流水列表的成员一列（F-004 WEB-U39）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("memberProfileName 不为空时每行在账户之后显示成员的姓名（WEB-U39）", () => {
    const expense = aTransaction({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c62",
      transactionDate: "2026-12-26",
      memberProfileId: PROFILE_LI_ID,
      memberProfileName: "李四",
    });
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([expense], 1, 50, 1)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    const row = detailLinks()[0] as HTMLElement;
    const account = within(row).getByText("钱包现金");
    const member = within(row).getByText("李四");
    // 成员的姓名在账户名称之后（家庭账本的流水行：账户、成员）
    expect(
      account.compareDocumentPosition(member) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it("memberProfileName 为空（个人账本的流水）时行上不显示成员（WEB-U35）", () => {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([aTransaction()], 1, 50, 1)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    expect(screen.queryByText("李四")).not.toBeInTheDocument();
  });
});

/**
 * F-005 的三种行（WEB-U60）：外币行金额后面两行显示原币（带币种）和折算的
 * 本位币金额；跨币种转账行显示转入金额（带币种）；汇兑损益行有类型标签
 * “汇兑收益”、挂在转入账户名下、金额不加收支的正负号前缀。
 */
describe("流水列表的多币种行（F-005 WEB-U60）", () => {
  const USD_ACCOUNT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52";

  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  /** WEB-U60 的三笔：USD 消费、人民币 → 美元的转账、汇兑收益行。 */
  function theMultiCurrencyTransactions() {
    return [
      aTransaction({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61",
        type: "EXPENSE",
        amount: "100.00",
        currency: "USD",
        baseAmount: "720.00",
        accountName: "美元现金",
        transactionDate: "2026-12-25",
      }),
      aTransfer({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c62",
        amount: "100.00",
        currency: "CNY",
        baseAmount: "100.00",
        accountName: "人民币现金",
        toAccountId: USD_ACCOUNT_ID,
        toAccountName: "美元现金",
        toCurrency: "USD",
        toAmount: "13.89",
        toBaseAmount: "100.01",
        conversionRate: "0.138889",
        transactionDate: "2026-12-24",
      }),
      aGainLoss({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c63",
        accountId: USD_ACCOUNT_ID,
        accountName: "美元现金",
        transactionDate: "2026-12-24",
      }),
    ];
  }

  function renderRows(items: ReturnType<typeof theMultiCurrencyTransactions>) {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse(items, 1, 50, items.length)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );
    const links = detailLinks();
    expect(links).toHaveLength(items.length);
    return links.map((link) => within(link));
  }

  it("外币消费行在金额后面两行显示原币金额（带币种）和折算的本位币金额（WEB-U60）", () => {
    const [expense] = renderRows(theMultiCurrencyTransactions());

    // 金额本体照旧带正负号（支出是负数），后面第一行原币带币种、第二行折算不带后缀
    expect(expense.getByText("-100.00")).toBeInTheDocument();
    expect(expense.getByText("100.00 USD")).toBeInTheDocument();
    expect(expense.getByText("720.00")).toBeInTheDocument();
  });

  it("跨币种转账行在金额后面显示转入金额（带币种），同币种转账没有这一行（WEB-U60）", () => {
    const [, transfer] = renderRows(theMultiCurrencyTransactions());

    expect(transfer.getByText("-100.00")).toBeInTheDocument();
    expect(transfer.getByText("13.89 USD")).toBeInTheDocument();
  });

  it("同币种的转账行没有转入金额这一行（WEB-U60 对照，WEB-U67 的一半）", () => {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([aTransfer()], 1, 50, 1)}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    const row = within(detailLinks()[0] as HTMLElement);
    expect(row.getByText("-60.00")).toBeInTheDocument();
    expect(row.queryByText(/USD/)).not.toBeInTheDocument();
  });

  it("汇兑损益行有类型标签“汇兑收益”、挂在转入账户名下，金额 0.01 不带正负号前缀（WEB-U60）", () => {
    const [, , gainLoss] = renderRows(theMultiCurrencyTransactions());

    expect(gainLoss.getByText("汇兑收益")).toBeInTheDocument();
    // 挂在转入账户名下（accountName 就是转入账户）
    expect(gainLoss.getByText("美元现金")).toBeInTheDocument();
    // 精确匹配钉住“无前缀”：金额是 0.01 本身，不是 +0.01 也不是 -0.01
    const amount = gainLoss.getByText("0.01", { exact: true });
    expect(amount.textContent).toBe("0.01");
    expect(gainLoss.queryByText("+0.01")).not.toBeInTheDocument();
    expect(gainLoss.queryByText("-0.01")).not.toBeInTheDocument();
  });
});

/**
 * WEB-U67（只启用人民币的账本，流水列表这一半）：同币种、无实扣的夹具下，
 * 列表里没有折算和币种的新内容。
 */
describe("流水列表只启用人民币时没有多币种内容（F-005 WEB-U67）", () => {
  beforeEach(() => {
    push.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("同币种、无实扣的流水行没有折算的两行，也没有 USD、≈、未折算、（CNY）的字样（WEB-U67）", () => {
    renderList(
      <TransactionList
        baseCurrency="CNY"
        list={aTransactionListResponse([aTransaction()])}
        accountIds={[]}
        hasUserFilter={false}
        search={aSearch()}
      />,
    );

    // 金额本体只出现一次（外币行的两行若误触发，会多出 "12.50" 和折算行）
    expect(screen.getAllByText("-12.50")).toHaveLength(1);
    // 折算的第一行对本位币不带后缀、就是 "12.50" 本身——精确匹配钉住它不出现
    expect(
      screen.queryByText("12.50", { exact: true }),
    ).not.toBeInTheDocument();
    expect(screen.queryByText(/USD/)).not.toBeInTheDocument();
    expect(screen.queryByText(/≈/)).not.toBeInTheDocument();
    expect(screen.queryByText(/未折算/)).not.toBeInTheDocument();
    expect(screen.queryByText(/（CNY）/)).not.toBeInTheDocument();
  });
});
