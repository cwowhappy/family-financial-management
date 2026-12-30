import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import type { AccountTotals as AccountTotalsData } from "@/lib/api/types.gen";
import { AccountTotals } from "./AccountTotals";

/** 造两项合计（WEB-U02 的数据）。 */
function someTotals(
  overrides: Partial<AccountTotalsData> = {},
): AccountTotalsData {
  return {
    cashBalance: "0",
    creditOutstanding: "0",
    unconvertedAccountNames: [],
    ...overrides,
  };
}

describe("首页的两项合计（WEB-U02）", () => {
  it("显示现金账户余额合计和信用账户欠款合计，千分位和两位小数照金额的格式", () => {
    render(
      <AccountTotals
        totals={someTotals({
          cashBalance: "1214.50",
          creditOutstanding: "200",
        })}
        hasNegativeCashBalance={false}
      />,
    );

    expect(screen.getByText("现金账户余额合计 1,214.50")).toBeInTheDocument();
    expect(screen.getByText("信用账户欠款合计 200.00")).toBeInTheDocument();
    expect(screen.queryByText("有账户的余额为负")).not.toBeInTheDocument();
    // 不传 currencyLabel 时标题不带币种（WEB-U67：只启用人民币的账本和现在一样）
    expect(screen.queryByText(/（CNY）/)).not.toBeInTheDocument();
    expect(screen.queryByText(/未折算/)).not.toBeInTheDocument();
  });

  it("合计旁注明两项合计含已归档的账户（F-003 遗留第 16 条）", () => {
    render(
      <AccountTotals totals={someTotals()} hasNegativeCashBalance={false} />,
    );

    expect(screen.getByText("两项合计含已归档的账户")).toBeInTheDocument();
  });

  it("有余额为负的现金账户时，在合计下方提示", () => {
    render(
      <AccountTotals totals={someTotals()} hasNegativeCashBalance={true} />,
    );

    expect(screen.getByText("有账户的余额为负")).toBeInTheDocument();
  });
});

/**
 * F-005 的合计标注与未折算的注明（WEB-U65）：启用多个币种时父组件把
 * “（CNY）”传进来，标题带上本位币；有折算不出的账户时在合计下方注明。
 */
describe("合计的本位币标注与未折算的注明（F-005 WEB-U65）", () => {
  it("传了 currencyLabel 时两项合计的标题带本位币（WEB-U65）", () => {
    render(
      <AccountTotals
        totals={someTotals({
          cashBalance: "5032.01",
          creditOutstanding: "0",
        })}
        hasNegativeCashBalance={false}
        currencyLabel="（CNY）"
      />,
    );

    expect(
      screen.getByText("现金账户余额合计（CNY） 5,032.01"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("信用账户欠款合计（CNY） 0.00"),
    ).toBeInTheDocument();
  });

  it("有折算不出的账户时，合计下方注明个数和账户名（WEB-U65）", () => {
    render(
      <AccountTotals
        totals={someTotals({
          unconvertedAccountNames: ["新加坡元现金", "瑞士法郎现金"],
        })}
        hasNegativeCashBalance={false}
        currencyLabel="（CNY）"
      />,
    );

    expect(
      screen.getByText(
        "2 个账户的余额未折算（没有汇率数据），不计入合计：新加坡元现金、瑞士法郎现金",
      ),
    ).toBeInTheDocument();
  });

  it("没有折算不出的账户时不注明（WEB-U67）", () => {
    render(
      <AccountTotals
        totals={someTotals()}
        hasNegativeCashBalance={false}
        currencyLabel="（CNY）"
      />,
    );

    expect(screen.queryByText(/未折算/)).not.toBeInTheDocument();
  });
});
