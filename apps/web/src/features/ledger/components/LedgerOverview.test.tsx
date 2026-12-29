import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import {
  anAccount,
  anAccountListResponse,
} from "@/features/accounts/test-fixtures";
import { aFamilyLedger, aLedger } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { LedgerOverview } from "./LedgerOverview";

// 概览里的四个入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn() }),
}));

// 账户列表行里的小数位走 TanStack Query（F-005）：替身在 apiClient 这一层，
// 真实的 useCurrencies 参与取数（照流水列表测试的写法）
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

/** 测试用的渲染：币种清单用 Query 取数，包上关掉重试的 QueryClientProvider，关掉波纹动效和两字按钮自动加的空格。 */
function renderOverview(ui: ReactElement) {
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

/** 缺省传清单里的三种币（`currencies` 是服务端页面取来交给概览的）。 */
function theCurrencies() {
  return aCurrencyList().items;
}

describe("账本概览（WEB-U01、WEB-U02）", () => {
  beforeEach(() => {
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("显示账本的名称、类型和本位币", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aLedger()}
        currencies={theCurrencies()}
      />,
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("个人账本")).toBeInTheDocument();
    // WEB-U09 的预期里有 CNY，任务说明写的是人民币，显示成“人民币（CNY）”
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
  });

  it("还没有资金账户时显示提示和添加的入口，不显示合计；四个记账入口照旧（WEB-U01）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aLedger()}
        currencies={theCurrencies()}
      />,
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
        currencies={theCurrencies()}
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
        currencies={theCurrencies()}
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

  it("币种清单里没有的币种原样显示代码（清单由服务端页面传进来，不在组件里写死）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aLedger({ type: "SAMPLE", baseCurrency: "USD" })}
        currencies={[]}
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
        currencies={theCurrencies()}
      />,
    );

    expect(screen.getByText("家庭账本（全体成员可见）")).toBeInTheDocument();
  });

  it("个人账本还是只显示“个人账本”，不带“全体成员可见”（WEB-U42）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse()}
        ledger={aLedger()}
        currencies={theCurrencies()}
      />,
    );

    expect(screen.getByText("个人账本")).toBeInTheDocument();
    expect(screen.queryByText(/全体成员可见/)).not.toBeInTheDocument();
  });
});

/**
 * 首页的折算余额与未折算的注明（F-005 WEB-U65，用例 v0.6）：只有外币账户的
 * 余额旁显示折算的本位币金额——C（美元）有 ≈ 和折算日期；A 是本位币账户，
 * 接口给的 baseBalance 也不显示（需求第 45、51 条）；F（新加坡元）没有汇率
 * 数据，只显示账户币种的余额；两项合计的标题带本位币，下方注明未折算的
 * 账户。
 */
describe("账本概览的折算余额与合计（F-005 WEB-U65）", () => {
  const ACCOUNT_F_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c53";

  beforeEach(() => {
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  /** WEB-U65 的三份账户：A（CNY）、C（USD、有折算日期）、F（SGD、无汇率数据）。 */
  function theAccounts() {
    return [
      anAccount({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
        name: "钱包现金",
        currency: "CNY",
        balance: "900.00",
        baseBalance: "900.00",
        baseBalanceAsOf: "2026-12-30",
      }),
      anAccount({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
        name: "美元现金",
        currency: "USD",
        balance: "514.72",
        baseBalance: "3700.01",
        baseBalanceAsOf: "2026-12-28",
      }),
      anAccount({
        id: ACCOUNT_F_ID,
        name: "新加坡元现金",
        currency: "SGD",
        balance: "100.00",
        baseBalance: null,
        baseBalanceAsOf: null,
      }),
    ];
  }

  it("只有外币账户的余额旁显示折算金额，A（本位币）不显示，C 带折算日期，F 没有折算（WEB-U65）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse(theAccounts(), {
          cashBalance: "5032.01",
          creditOutstanding: "0",
          unconvertedAccountNames: ["新加坡元现金"],
        })}
        ledger={aLedger({ enabledCurrencies: ["CNY", "USD", "SGD"] })}
        currencies={theCurrencies()}
      />,
    );

    // 只有外币账户的余额旁有折算的本位币金额（≈ 3,700.01 页面上只有一份）
    expect(screen.getByText("≈ 3,700.01")).toBeInTheDocument();
    // A 是本位币账户：接口给了 baseBalance 也不显示折算行（需求第 45、51 条）
    expect(screen.queryByText("≈ 900.00")).not.toBeInTheDocument();
    // 折算日期只在外币账户的折算行里：C（美元）有，A（人民币）没有
    expect(screen.getByText("按 2026-12-28 的汇率")).toBeInTheDocument();
    expect(screen.queryByText("按 2026-12-30 的汇率")).not.toBeInTheDocument();
    // F 没有汇率数据：只显示账户币种的余额（100.00 是它独有的数），没有任何折算内容
    expect(screen.getByText("新加坡元现金")).toBeInTheDocument();
    expect(screen.queryByText("≈ 100.00")).not.toBeInTheDocument();
  });

  it("启用多个币种时两项合计的标题带本位币，下方注明未折算的账户（WEB-U65）", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse(theAccounts(), {
          cashBalance: "5032.01",
          creditOutstanding: "0",
          unconvertedAccountNames: ["新加坡元现金"],
        })}
        ledger={aLedger({ enabledCurrencies: ["CNY", "USD", "SGD"] })}
        currencies={theCurrencies()}
      />,
    );

    expect(
      screen.getByText("现金账户余额合计（CNY） 5,032.01"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("信用账户欠款合计（CNY） 0.00"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "1 个账户的余额未折算（没有汇率数据），不计入合计：新加坡元现金",
      ),
    ).toBeInTheDocument();
  });

  it("只启用人民币（WEB-U67）：合计的标题不带本位币，也没有 ≈、未折算和别的币种代码", () => {
    renderOverview(
      <LedgerOverview
        accounts={anAccountListResponse([anAccount({ balance: "1234.50" })], {
          cashBalance: "1234.50",
          creditOutstanding: "0",
        })}
        ledger={aLedger()}
        currencies={theCurrencies()}
      />,
    );

    expect(screen.queryByText(/≈/)).not.toBeInTheDocument();
    expect(screen.queryByText(/未折算/)).not.toBeInTheDocument();
    // 合计的标题不带本位币（“人民币（CNY）”是本来就有的“本位币”那一行，不算新内容）
    expect(screen.queryByText(/合计（CNY）/)).not.toBeInTheDocument();
    expect(screen.queryByText(/USD/)).not.toBeInTheDocument();
  });
});
