import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { anAccount } from "../test-fixtures";
import { AccountListItem } from "./AccountListItem";

// 小数位的清单走 TanStack Query（F-005）：替身在 apiClient 这一层，真实的
// useCurrencies 参与取数（照流水列表测试的写法）
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

/** 测试用的渲染：币种清单用 Query 取数，包上关掉重试的 QueryClientProvider，关掉波纹动效。 */
function renderItem(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <ConfigProvider wave={{ disabled: true }}>
      <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>
    </ConfigProvider>,
  );
}

describe("账户行的折算余额（F-005 WEB-U65）", () => {
  it("行根带 listitem 的语义、以账户名称为可访问名（端到端按角色找行，F-004 遗留第 17 条）", () => {
    renderItem(<AccountListItem account={anAccount()} baseCurrency="CNY" />);

    expect(
      screen.getByRole("listitem", { name: "钱包现金" }),
    ).toBeInTheDocument();
  });

  beforeEach(() => {
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("外币账户的余额旁显示折算的本位币金额和折算日期（WEB-U65）", () => {
    renderItem(
      <AccountListItem
        account={anAccount({
          name: "美元现金",
          currency: "USD",
          balance: "514.72",
          baseBalance: "3700.01",
          baseBalanceAsOf: "2026-12-28",
        })}
        baseCurrency="CNY"
      />,
    );

    expect(screen.getByText("≈ 3,700.01")).toBeInTheDocument();
    expect(screen.getByText("按 2026-12-28 的汇率")).toBeInTheDocument();
  });

  it("本位币账户不显示折算行，即使接口给了 baseBalance（WEB-U65）", () => {
    renderItem(
      <AccountListItem
        account={anAccount({
          currency: "CNY",
          balance: "900.00",
          baseBalance: "900.00",
          baseBalanceAsOf: "2026-12-30",
        })}
        baseCurrency="CNY"
      />,
    );

    // 余额照常显示；折算金额和折算日期都只给外币账户（需求第 45、51 条：
    // 接口对本位币账户也返回 baseBalance，显示出来就是和余额重复的新内容）
    expect(screen.getByText("900.00")).toBeInTheDocument();
    expect(screen.queryByText("≈ 900.00")).not.toBeInTheDocument();
    expect(screen.queryByText("按 2026-12-30 的汇率")).not.toBeInTheDocument();
    expect(screen.queryByText(/≈/)).not.toBeInTheDocument();
  });

  it("baseBalance 为空（没有汇率数据）时不显示任何折算内容（WEB-U65）", () => {
    renderItem(
      <AccountListItem
        account={anAccount({
          name: "新加坡元现金",
          currency: "SGD",
          balance: "100.00",
          baseBalance: null,
          baseBalanceAsOf: null,
        })}
        baseCurrency="CNY"
      />,
    );

    expect(screen.getByText("100.00")).toBeInTheDocument();
    expect(screen.queryByText(/≈/)).not.toBeInTheDocument();
    expect(screen.queryByText(/的汇率/)).not.toBeInTheDocument();
  });
});
