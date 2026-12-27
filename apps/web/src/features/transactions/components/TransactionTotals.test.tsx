import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TransactionTotals } from "./TransactionTotals";

describe("流水的收支合计（WEB-U25）", () => {
  it("列表上面一行显示“收入合计 512.50”“支出合计 312.50”（WEB-U25）", () => {
    render(<TransactionTotals incomeTotal="512.50" expenseTotal="312.50" />);

    expect(screen.getByText("收入合计 512.50")).toBeInTheDocument();
    expect(screen.getByText("支出合计 312.50")).toBeInTheDocument();
  });

  it("金额走 formatAmount 的显示格式（千分位、两位小数）", () => {
    render(<TransactionTotals incomeTotal="1234567.8" expenseTotal="0" />);

    expect(screen.getByText("收入合计 1,234,567.80")).toBeInTheDocument();
    expect(screen.getByText("支出合计 0.00")).toBeInTheDocument();
  });
});
