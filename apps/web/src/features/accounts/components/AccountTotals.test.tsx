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
  });

  it("有余额为负的现金账户时，在合计下方提示", () => {
    render(
      <AccountTotals totals={someTotals()} hasNegativeCashBalance={true} />,
    );

    expect(screen.getByText("有账户的余额为负")).toBeInTheDocument();
  });
});
