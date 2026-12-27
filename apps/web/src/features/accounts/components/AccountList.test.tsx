import type { ReactElement } from "react";
import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import type { AccountResponse } from "@/lib/api/types.gen";
import { AccountList } from "./AccountList";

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

/** 造一个账户，缺省是一张正常的现金账户。 */
function anAccount(overrides: Partial<AccountResponse> = {}): AccountResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "钱包现金",
    type: "CASH",
    category: "CASH",
    currency: "CNY",
    icon: "cash",
    openingBalance: "0",
    openingDate: "2026-12-01",
    creditLimit: null,
    statementDay: null,
    dueDay: null,
    minPaymentRatio: null,
    status: "ACTIVE",
    sortOrder: 0,
    hasTransactions: false,
    balance: "0",
    outstanding: null,
    usedCredit: null,
    availableCredit: null,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一个列表：顺序照接口给的（sortOrder 升序、创建时间升序），不再排。 */
function anAccountList(...items: AccountResponse[]): AccountResponse[] {
  return items;
}

describe("首页的账户列表（WEB-U02、WEB-U03）", () => {
  it("现金账户显示图标、名称、类型和余额（WEB-U02）", () => {
    renderList(
      <AccountList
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
  });

  it("储蓄卡按现金账户显示余额，余额为负时标红（WEB-U02）", () => {
    renderList(
      <AccountList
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
