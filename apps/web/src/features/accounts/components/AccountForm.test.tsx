import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { apiClient, ApiError } from "@/lib/api-client";
import { todayInLedgerZone } from "@/lib/ledger-date";
import type {
  AccountResponse,
  CurrencyListResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createAccount, updateAccount } from "../api";
import { decimalsOf } from "../../currency/api";
import { anAccount } from "../test-fixtures";
import { AccountForm } from "./AccountForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ createAccount: vi.fn(), updateAccount: vi.fn() }));

// 币种清单走 TanStack Query（表单按所选币种拦小数位，WEB-U64）：替身在
// apiClient 这一层，真实的 fetchCurrencies/useCurrencies 参与取数，
// decimalsOf/currencyNameOf 读到的就是真实清单
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";

/** 造一个启用了人民币和美元的账本，本位币人民币。 */
function aLedger(overrides: Partial<LedgerResponse> = {}): LedgerResponse {
  return {
    id: LEDGER_ID,
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY", "USD"],
    familyId: null,
    createdAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一份币种清单（接口契约：GET /currencies 的响应，含 WEB-U64 的日元）。 */
function aCurrencyList(): CurrencyListResponse {
  return {
    items: [
      {
        code: "CNY",
        name: "人民币",
        numericCode: "156",
        decimals: 2,
        symbol: "¥",
      },
      {
        code: "USD",
        name: "美元",
        numericCode: "840",
        decimals: 2,
        symbol: "$",
      },
      {
        code: "JPY",
        name: "日元",
        numericCode: "392",
        decimals: 0,
        symbol: "¥",
      },
    ],
  };
}

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格；表单的币种清单用 Query 取数，包上关掉重试的 QueryClientProvider。 */
function renderForm(
  ui: ReactElement,
  ledgerOverrides: Partial<LedgerResponse> = {},
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <QueryClientProvider client={queryClient}>
        <CurrentLedgerProvider ledger={aLedger(ledgerOverrides)}>
          {ui}
        </CurrentLedgerProvider>
      </QueryClientProvider>
    </ConfigProvider>,
  );
}

/** 打开一个下拉并选中有说明文字的那一项（类型、币种用）。 */
async function chooseOption(user: UserEvent, label: string, option: string) {
  await user.click(screen.getByRole("combobox", { name: label }));
  await user.click(await screen.findByRole("option", { name: option }));
}

/** 打开图标下拉并选中 aria-label 是 icon 的那一项。 */
async function chooseIcon(user: UserEvent, icon: string) {
  await user.click(screen.getByRole("combobox", { name: "图标" }));
  await user.click(await screen.findByRole("option", { name: icon }));
}

describe("账户表单（WEB-U13、WEB-U14、WEB-U15、WEB-U16、WEB-U19、WEB-U64）", () => {
  beforeEach(() => {
    vi.mocked(createAccount).mockReset();
    vi.mocked(updateAccount).mockReset();
    vi.mocked(apiClient.get).mockReset();
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
    push.mockClear();
    refresh.mockClear();
  });

  it("添加账户：默认储蓄卡和账本的本位币，期初余额 0、期初日期是账本时区的今天，排序只在编辑时有", () => {
    renderForm(<AccountForm mode="create" />);

    expect(screen.getByLabelText("名称")).toHaveValue("");
    expect(screen.getByText("储蓄卡")).toBeInTheDocument();
    expect(screen.getByText("CNY")).toBeInTheDocument();
    expect(screen.getByLabelText("期初余额")).toHaveValue("0");
    expect(
      (screen.getByLabelText("期初日期") as HTMLInputElement).value,
    ).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(screen.queryByLabelText("排序")).not.toBeInTheDocument();
    // 默认不是信用卡，没有条款四项
    expect(screen.queryByLabelText("额度")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("账单日")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("还款日")).not.toBeInTheDocument();
    expect(
      screen.queryByLabelText("最低还款额比例（%）"),
    ).not.toBeInTheDocument();
  });

  it("类型选信用卡后出现条款四项、比例预填 10%、期初余额变成期初欠款，图标预选信用卡的默认图标、能换成别的（WEB-U13）", async () => {
    const user = userEvent.setup();
    renderForm(<AccountForm mode="create" />);

    // 默认的图标是储蓄卡的（bank）
    expect(screen.getByRole("img", { name: "bank" })).toBeInTheDocument();
    await chooseOption(user, "类型", "信用卡");

    expect(await screen.findByLabelText("额度")).toBeInTheDocument();
    expect(screen.getByLabelText("账单日")).toBeInTheDocument();
    expect(screen.getByLabelText("还款日")).toBeInTheDocument();
    expect(screen.getByLabelText("最低还款额比例（%）")).toHaveValue("10");
    expect(screen.queryByLabelText("期初余额")).not.toBeInTheDocument();
    expect(screen.getByLabelText("期初欠款")).toBeInTheDocument();
    // 图标预选跟着类型变成信用卡的默认图标（键 credit-card 映射的是
    // MoneyCollectOutlined，图标元素的可访问名称是组件名 money-collect）
    const creditIcon = screen.getByRole("img", { name: "money-collect" });
    expect(creditIcon.closest(".ant-select")).not.toBeNull();

    // 点开图标下拉能从预置集里换一个（键 card 的图标是 CreditCardOutlined）
    await chooseIcon(user, "credit-card");
    await waitFor(() => {
      const icons = screen.getAllByRole("img", { name: "credit-card" });
      expect(icons.some((icon) => icon.closest(".ant-select") !== null)).toBe(
        true,
      );
    });
  });

  it("客户端校验不过时不调接口：名称必填", async () => {
    renderForm(<AccountForm mode="create" />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("请输入名称")).toBeInTheDocument();
    expect(createAccount).not.toHaveBeenCalled();
  });

  it("有交易的账户：币种和类型的控件禁用、说明逐字，其余可以改（WEB-U14）", () => {
    renderForm(
      <AccountForm
        mode="edit"
        account={anAccount({
          id: ACCOUNT_ID,
          name: "工资卡",
          type: "DEBIT_CARD",
          icon: "debit-card",
          hasTransactions: true,
        })}
      />,
    );

    expect(screen.getByRole("combobox", { name: "类型" })).toBeDisabled();
    expect(screen.getByRole("combobox", { name: "币种" })).toBeDisabled();
    expect(screen.getByText("已有交易，不能修改")).toBeInTheDocument();
    // 用例里“可以改”的清单：名称、图标、排序、期初余额、期初日期
    expect(screen.getByRole("combobox", { name: "图标" })).toBeEnabled();
    expect(screen.getByLabelText("名称")).toBeEnabled();
    expect(screen.getByLabelText("期初余额")).toBeEnabled();
    expect(screen.getByLabelText("期初日期")).toBeEnabled();
    expect(screen.getByLabelText("排序")).toBeEnabled();
  });

  it("有交易的账户提交时类型和币种保持原值：控件根本改不了", async () => {
    vi.mocked(updateAccount).mockResolvedValue(anAccount());
    renderForm(
      <AccountForm
        mode="edit"
        account={anAccount({
          id: ACCOUNT_ID,
          name: "工资卡",
          type: "DEBIT_CARD",
          hasTransactions: true,
        })}
      />,
    );
    const user = userEvent.setup();

    // 控件是禁用的，点不开下拉
    await user.click(screen.getByRole("combobox", { name: "类型" }));
    expect(
      screen.queryByRole("option", { name: "信用卡" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() =>
      expect(updateAccount).toHaveBeenCalledWith(
        LEDGER_ID,
        ACCOUNT_ID,
        expect.objectContaining({ type: "DEBIT_CARD", currency: "CNY" }),
      ),
    );
    expect(push).toHaveBeenCalledWith("/accounts");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("期初日期晚于已有交易时，接口的说明和受影响的交易显示在表单上方，不在期初日期的输入框下（WEB-U15）", async () => {
    vi.mocked(updateAccount).mockRejectedValue(
      new ApiError(
        "ACT_OPENING_DATE_AFTER_TRANSACTIONS",
        "期初日期不能晚于已有的交易，一共 2 笔",
        {
          details: [
            {
              field: "openingDate",
              code: "TRANSACTION_AFTER_OPENING",
              message: "2026-12-20 支出 12.50 c餐饮",
            },
            {
              field: "openingDate",
              code: "TRANSACTION_AFTER_OPENING",
              message: "2026-12-25 转出 60.00 钱包现金",
            },
          ],
        },
      ),
    );
    renderForm(
      <AccountForm
        mode="edit"
        account={anAccount({
          id: ACCOUNT_ID,
          name: "工资卡",
          type: "DEBIT_CARD",
          icon: "debit-card",
          hasTransactions: true,
        })}
      />,
    );
    const user = userEvent.setup();
    // 期初日期改成今天（晚于账户里已有的交易，但不晚于今天——晚于今天的
    // 在客户端就被拦下，到不了接口）
    const lateDate = todayInLedgerZone();
    await user.clear(screen.getByLabelText("期初日期"));
    await user.type(screen.getByLabelText("期初日期"), lateDate);
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(
      await screen.findByText("期初日期不能晚于已有的交易，一共 2 笔"),
    ).toBeInTheDocument();
    expect(screen.getByText("2026-12-20 支出 12.50 c餐饮")).toBeInTheDocument();
    expect(
      screen.getByText("2026-12-25 转出 60.00 钱包现金"),
    ).toBeInTheDocument();
    // 两笔交易显示在表单上方的提示条里，没有落到期初日期的输入框下
    for (const message of screen.getAllByText(/^(2026-12-20|2026-12-25) /)) {
      expect(message.closest(".ant-alert")).toBeInTheDocument();
      expect(message.closest(".ant-form-item")).toBeNull();
    }
  });

  it("名称重复时接口的说明显示在名称的输入框下面，表单上方没有（WEB-U16）", async () => {
    vi.mocked(createAccount).mockRejectedValue(
      new ApiError("ACT_NAME_DUPLICATE", "这个名称已经有账户在用了"),
    );
    renderForm(<AccountForm mode="create" />);
    const user = userEvent.setup();
    await user.type(screen.getByLabelText("名称"), "钱包现金");
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText("这个名称已经有账户在用了");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("名称"),
    );
    expect(message.closest(".ant-alert")).toBeNull();
  });

  it("接口读出的金额带着列的小数位时，预填成表单能接受的写法，不改也能保存", async () => {
    const user = userEvent.setup();
    vi.mocked(updateAccount).mockResolvedValue(anAccount());
    renderForm(
      <AccountForm
        mode="edit"
        account={anAccount({
          id: ACCOUNT_ID,
          name: "信用卡",
          type: "CREDIT_CARD",
          category: "CREDIT",
          icon: "credit-card",
          hasTransactions: true,
          openingBalance: "1000.0000",
          creditLimit: "10000.5000",
          statementDay: 10,
          dueDay: 25,
          minPaymentRatio: "0.100000",
          balance: null,
          outstanding: "1000.0000",
          usedCredit: "1000",
          availableCredit: "9000.5000",
        })}
      />,
    );

    // 预填的写法：四位小数变成了表单能接受的写法；比例经 percentOf 变成百分数
    expect(screen.getByLabelText("期初欠款")).toHaveValue("1000");
    expect(screen.getByLabelText("额度")).toHaveValue("10000.5");
    expect(screen.getByLabelText("最低还款额比例（%）")).toHaveValue("10");

    // 什么都不改直接保存也能过校验：替身收到的就是预填的写法
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(updateAccount).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateAccount).mock.calls[0][2];
    expect(body.openingBalance).toBe("1000");
    expect(body.creditLimit).toBe("10000.5");
    // 期初欠款、额度的输入框下都没有格式类的校验错误
    for (const label of ["期初欠款", "额度"]) {
      const item = screen.getByLabelText(label).closest(".ant-form-item");
      expect(item?.querySelector(".ant-form-item-explain-error")).toBeNull();
    }
    expect(push).toHaveBeenCalledWith("/accounts");
  });

  it("接口 reject 了不是 ApiError 的错误时，表单上方显示“请求没有成功”，按钮恢复可点（W12）", async () => {
    const user = userEvent.setup();
    let rejectSubmit!: (reason: unknown) => void;
    vi.mocked(createAccount).mockImplementation(
      () =>
        new Promise<AccountResponse>((_resolve, reject) => {
          rejectSubmit = reject;
        }),
    );
    renderForm(<AccountForm mode="create" />);
    const saveButton = screen.getByRole("button", { name: "保存" });

    await user.type(screen.getByLabelText("名称"), "钱包现金");
    await user.click(saveButton);
    await waitFor(() => expect(createAccount).toHaveBeenCalled());
    expect(saveButton).toBeDisabled();

    rejectSubmit(new TypeError("Failed to fetch"));
    const message = await screen.findByText("请求没有成功");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(saveButton).toBeEnabled();
    expect(push).not.toHaveBeenCalled();
  });

  it("从信用卡改成现金时条款字段消失，提交的正文不带条款字段", async () => {
    vi.mocked(updateAccount).mockResolvedValue(anAccount());
    renderForm(
      <AccountForm
        mode="edit"
        account={anAccount({
          id: ACCOUNT_ID,
          name: "信用卡",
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
        })}
      />,
    );
    const user = userEvent.setup();
    await chooseOption(user, "类型", "现金");

    expect(screen.queryByLabelText("额度")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("账单日")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("还款日")).not.toBeInTheDocument();
    expect(
      screen.queryByLabelText("最低还款额比例（%）"),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateAccount).toHaveBeenCalled());
    const body = vi.mocked(updateAccount).mock.calls[0][2];
    expect(body).not.toHaveProperty("creditLimit");
    expect(body).not.toHaveProperty("statementDay");
    expect(body).not.toHaveProperty("dueDay");
    expect(body).not.toHaveProperty("minPaymentRatio");
  });

  it("提交中再触发一次提交事件（回车会派发的 submit 事件，这里直接注入）：接口只被调一次，成功后照旧回到账户管理（WEB-U19）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (value: AccountResponse) => void;
    vi.mocked(createAccount).mockImplementation(
      () =>
        new Promise<AccountResponse>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderForm(<AccountForm mode="create" />);

    await user.type(screen.getByLabelText("名称"), "钱包现金");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("名称"), "{enter}");
    await waitFor(() => expect(createAccount).toHaveBeenCalledTimes(1));
    // 提交函数还没有返回时再触发一次提交：把回车会派发的 submit 事件直接
    // 派发到表单上（这一刻按钮已禁用，不经过按钮）——函数上的护栏要挡的正是这条路
    const formElement = view.container.querySelector("form");
    expect(formElement).not.toBeNull();
    fireEvent.submit(formElement as HTMLFormElement);
    // 校验是异步的：等一个宏任务，让第二次提交的校验和 onFinish 跑完
    await act(async () => {
      await new Promise((resolve) => {
        setTimeout(resolve, 0);
      });
    });
    expect(createAccount).toHaveBeenCalledTimes(1);

    resolveSubmit(anAccount());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/accounts"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  /** 币种清单到手（写进模块的字典）之后，按币种的规则和文案才是对的。 */
  async function waitCurrenciesLoaded() {
    await waitFor(() => expect(decimalsOf("JPY")).toBe(0));
  }

  it("账本启用了三种币种时币种选项就是启用清单；币种选日元时期初余额按 0 位小数拦下，改输负数能提交（WEB-U64）", async () => {
    const user = userEvent.setup();
    renderForm(<AccountForm mode="create" />, {
      enabledCurrencies: ["CNY", "USD", "JPY"],
    });
    await waitCurrenciesLoaded();

    // 币种的选项是账本启用清单（三种，一个不多）
    await user.click(screen.getByRole("combobox", { name: "币种" }));
    const optionNames = (await screen.findAllByRole("option")).map(
      (option) => option.textContent,
    );
    expect(optionNames).toEqual(["CNY", "USD", "JPY"]);
    await user.click(screen.getByRole("option", { name: "JPY" }));

    await user.type(screen.getByLabelText("名称"), "日元现金");
    await user.clear(screen.getByLabelText("期初余额"));
    await user.type(screen.getByLabelText("期初余额"), "100.5");
    await user.click(screen.getByRole("button", { name: "保存" }));

    // 小数位的文案带币种名（日元 0 位）
    expect(await screen.findByText("日元最多 0 位小数")).toBeInTheDocument();
    expect(createAccount).not.toHaveBeenCalled();

    // 期初可负（signed 不带“大于 0”那条）：-1000 直接过
    await user.clear(screen.getByLabelText("期初余额"));
    await user.type(screen.getByLabelText("期初余额"), "-1000");
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() =>
      expect(createAccount).toHaveBeenCalledWith(
        LEDGER_ID,
        expect.objectContaining({ openingBalance: "-1000", currency: "JPY" }),
      ),
    );
    // 上一条提示随着校验通过退场（antd 的 leave 动画要走完）
    await waitFor(() =>
      expect(screen.queryByText("日元最多 0 位小数")).not.toBeInTheDocument(),
    );
  });

  it("币种选美元时额度按两位小数拦下，提示带币种名（WEB-U64）", async () => {
    const user = userEvent.setup();
    renderForm(<AccountForm mode="create" />, {
      enabledCurrencies: ["CNY", "USD", "JPY"],
    });
    await waitCurrenciesLoaded();

    await user.type(screen.getByLabelText("名称"), "美元信用卡");
    await chooseOption(user, "类型", "信用卡");
    await chooseOption(user, "币种", "USD");
    await user.type(screen.getByLabelText("额度"), "100.500");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("美元最多 2 位小数")).toBeInTheDocument();
    expect(createAccount).not.toHaveBeenCalled();
  });
});
