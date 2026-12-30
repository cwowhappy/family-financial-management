import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient, ApiError } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { archiveAccount, unarchiveAccount } from "../api";
import { anAccount } from "../test-fixtures";
import { AccountManageList } from "./AccountManageList";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  archiveAccount: vi.fn(),
  unarchiveAccount: vi.fn(),
}));

// 账户行的小数位清单走 TanStack Query（F-005）：替身在 apiClient 这一层
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 测试用的渲染：账户行用 Query 取币种清单，包上关掉重试的 QueryClientProvider，关掉波纹动效和两字按钮自动加的空格。 */
function renderList(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>
        <CurrentLedgerProvider
          ledger={{
            id: LEDGER_ID,
            name: "我的账本",
            type: "PERSONAL",
            status: "ACTIVE",
            icon: "wallet",
            baseCurrency: "CNY",
            enabledCurrencies: ["CNY"],
            familyId: null,
            createdAt: "2026-12-27T08:00:00Z",
          }}
        >
          {ui}
        </CurrentLedgerProvider>
      </QueryClientProvider>
    </ConfigProvider>,
  );
}

/** WEB-U17 的三份账户：正常的现金 A、已归档的 B、期初欠款 200 的信用卡 C。 */
function theAccounts() {
  return [
    anAccount({ name: "现金 A" }),
    anAccount({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
      name: "已归档 B",
      status: "ARCHIVED",
    }),
    anAccount({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52",
      name: "信用卡 C",
      type: "CREDIT_CARD",
      category: "CREDIT",
      icon: "credit-card",
      balance: null,
      creditLimit: "10000",
      statementDay: 10,
      dueDay: 25,
      minPaymentRatio: "0.10",
      outstanding: "200",
      usedCredit: "200",
      availableCredit: "9800",
    }),
  ];
}

describe("账户管理（WEB-U17）", () => {
  beforeEach(() => {
    vi.mocked(archiveAccount).mockReset();
    vi.mocked(unarchiveAccount).mockReset();
    refresh.mockClear();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
  });

  it("顶部有添加账户的入口，指向添加账户的页面", () => {
    renderList(
      <AccountManageList
        accounts={{
          items: theAccounts(),
          totals: {
            cashBalance: "0",
            creditOutstanding: "200",
            unconvertedAccountNames: [],
          },
        }}
      />,
    );

    expect(screen.getByRole("link", { name: "添加账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
  });

  it("点正常的账户的归档并确认后调归档接口，然后刷新服务端的取数", async () => {
    vi.mocked(archiveAccount).mockResolvedValue(undefined);
    renderList(
      <AccountManageList
        accounts={{
          items: theAccounts(),
          totals: {
            cashBalance: "0",
            creditOutstanding: "200",
            unconvertedAccountNames: [],
          },
        }}
      />,
    );
    const user = userEvent.setup();

    // 正常的列表里 A 在前，它的归档按钮是第一个（B 在已归档一栏里，还没有渲染）
    await user.click(screen.getAllByRole("button", { name: "归档" })[0]);
    await user.click(await screen.findByRole("button", { name: "确认归档" }));

    await waitFor(() =>
      expect(archiveAccount).toHaveBeenCalledWith(
        LEDGER_ID,
        "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
      ),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(unarchiveAccount).not.toHaveBeenCalled();
  });

  it("展开已归档一栏，点取消归档后调取消归档的接口，然后刷新", async () => {
    vi.mocked(unarchiveAccount).mockResolvedValue(undefined);
    renderList(
      <AccountManageList
        accounts={{
          items: theAccounts(),
          totals: {
            cashBalance: "0",
            creditOutstanding: "200",
            unconvertedAccountNames: [],
          },
        }}
      />,
    );
    const user = userEvent.setup();

    // 已归档的一栏默认折叠，先展开
    await user.click(screen.getByText(/已归档（1）/));
    // 正常列表一个 list 容器；已归档一栏展开后是第二个（ArchivedAccounts）
    expect(screen.getAllByRole("list")).toHaveLength(2);
    await user.click(await screen.findByRole("button", { name: "取消归档" }));

    await waitFor(() =>
      expect(unarchiveAccount).toHaveBeenCalledWith(
        LEDGER_ID,
        "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51",
      ),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(archiveAccount).not.toHaveBeenCalled();
  });

  it("信用卡归档失败时，接口的说明显示在这一项旁边，不刷新", async () => {
    vi.mocked(archiveAccount).mockRejectedValue(
      new ApiError(
        "ACT_CREDIT_OUTSTANDING",
        "这张信用卡还有欠款，结清之后才能归档",
      ),
    );
    renderList(
      <AccountManageList
        accounts={{
          items: theAccounts(),
          totals: {
            cashBalance: "0",
            creditOutstanding: "200",
            unconvertedAccountNames: [],
          },
        }}
      />,
    );
    const user = userEvent.setup();

    // 正常的列表里 A 在前、C 在后，C 的归档按钮是第二个
    await user.click(screen.getAllByRole("button", { name: "归档" })[1]);
    await user.click(await screen.findByRole("button", { name: "确认归档" }));

    const message =
      await screen.findByText("这张信用卡还有欠款，结清之后才能归档");
    // 接口的说明显示在这一项的动作旁边：它和这一项的动作（编辑——现在是
    // AppLinkButton，渲染成链接）在同一个动作区里
    const actionsArea = message.closest(".ant-flex");
    expect(actionsArea).toBeInTheDocument();
    expect(
      within(actionsArea as HTMLElement).getByRole("link", {
        name: "编辑",
      }),
    ).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
  });
});
