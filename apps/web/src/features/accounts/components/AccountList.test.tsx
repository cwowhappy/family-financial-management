import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { anAccount, anAccountList } from "../test-fixtures";
import { AccountList } from "./AccountList";

// 账户行的小数位清单走 TanStack Query（F-005）：替身在 apiClient 这一层
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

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

describe("首页的账户列表（WEB-U02、WEB-U03）", () => {
  beforeEach(() => {
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("现金账户显示图标、名称、类型和余额（WEB-U02）", () => {
    renderList(
      <AccountList
        baseCurrency="CNY"
        items={anAccountList(
          anAccount({ name: "钱包现金", balance: "1234.50" }),
        )}
      />,
    );

    expect(screen.getByRole("img", { name: "wallet" })).toBeInTheDocument();
    expect(screen.getByText("钱包现金")).toBeInTheDocument();
    expect(screen.getByText("现金")).toBeInTheDocument();
    expect(screen.getByText("1,234.50")).toBeInTheDocument();
    expect(screen.queryByText("已超限")).not.toBeInTheDocument();
    // 行的根是 listitem，容器的语义是 list（端到端按角色找）
    expect(screen.getByRole("list")).toBeInTheDocument();
    expect(
      screen.getByRole("listitem", { name: "钱包现金" }),
    ).toBeInTheDocument();
  });

  it("储蓄卡按现金账户显示余额，余额为负时标红（WEB-U02）", () => {
    renderList(
      <AccountList
        baseCurrency="CNY"
        items={anAccountList(
          anAccount({
            name: "工资卡",
            type: "DEBIT_CARD",
            category: "CASH",
            icon: "debit-card",
            balance: "-20",
          }),
        )}
      />,
    );

    expect(screen.getByRole("img", { name: "bank" })).toBeInTheDocument();
    expect(screen.getByText("储蓄卡")).toBeInTheDocument();
    expect(screen.getByText("-20.00")).toHaveClass("ant-typography-danger");
  });

  it("信用卡显示欠款、已用、可用，可用为正时不提示超限（WEB-U02）", () => {
    renderList(
      <AccountList
        baseCurrency="CNY"
        items={anAccountList(
          anAccount({
            name: "信用卡",
            type: "CREDIT_CARD",
            category: "CREDIT",
            balance: null,
            outstanding: "200",
            usedCredit: "200",
            availableCredit: "9800",
            creditLimit: "10000",
          }),
        )}
      />,
    );

    expect(screen.getByText("欠款 200.00")).toBeInTheDocument();
    expect(screen.getByText("已用 200.00")).toBeInTheDocument();
    expect(screen.getByText("可用 9,800.00")).toBeInTheDocument();
    expect(screen.queryByText("已超限")).not.toBeInTheDocument();
  });

  it("信用卡的可用额度为负时显示负数并提示已超限（WEB-U03）", () => {
    renderList(
      <AccountList
        baseCurrency="CNY"
        items={anAccountList(
          anAccount({
            name: "信用卡",
            type: "CREDIT_CARD",
            category: "CREDIT",
            balance: null,
            outstanding: "10500",
            usedCredit: "10500",
            availableCredit: "-500",
            creditLimit: "10000",
          }),
        )}
      />,
    );

    expect(screen.getByText("可用 -500.00")).toBeInTheDocument();
    expect(screen.getByText("已超限")).toBeInTheDocument();
  });

  it("接口给的图标不在预置集里时，按类型回退到默认的图标，不渲染空白（设计 4.3）", () => {
    renderList(
      <AccountList
        baseCurrency="CNY"
        items={anAccountList(
          anAccount({ icon: "card" }),
          anAccount({
            id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
            name: "备用现金",
            icon: "not-in-the-preset",
          }),
        )}
      />,
    );

    // 预置集里的键照常取（credit-card → CreditCardOutlined）
    expect(
      screen.getByRole("img", { name: "credit-card" }),
    ).toBeInTheDocument();
    // 查不到的键回退到 CASH 的默认图标（cash → WalletOutlined）
    expect(screen.getByRole("img", { name: "wallet" })).toBeInTheDocument();
  });
});
