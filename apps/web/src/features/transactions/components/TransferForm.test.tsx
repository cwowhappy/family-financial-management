import type { ComponentProps, ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ConfigProvider } from "antd";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { apiClient, ApiError } from "@/lib/api-client";
import type {
  ExchangeRateResponse,
  LedgerResponse,
  TransactionDefaultsResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { decimalsOf } from "../../currency/api";
import { NO_RATE_MESSAGE } from "./FxRateFields";
import { recordTransaction } from "../api";
import { IDEMPOTENCY_REUSE_NOTE } from "../idempotency-key";
import { aTransaction } from "../test-fixtures";
import { TransferForm } from "./TransferForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ recordTransaction: vi.fn() }));

// 币种清单和汇率走 TanStack Query（F-005）：替身在 apiClient 这一层，真实的
// fetchCurrencies/useCurrencies/useExchangeRate 参与取数，decimalsOf 等同步
// 助手读到的就是真实清单（照记一笔表单测试的写法）
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

// “今天”固定到 2026-12-28（WEB-U05 同款：日期默认按账本的时区算）
vi.mock("@/lib/ledger-date", () => ({
  todayInLedgerZone: () => "2026-12-28",
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_A_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_B_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";
const ACCOUNT_C_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52";
const ACCOUNT_D_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c55";

/** UUID 的形状（WEB-U09a：请求头的幂等键）。 */
const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** 造一个启用了人民币的账本，可覆盖。 */
function aLedger(overrides: Partial<LedgerResponse> = {}): LedgerResponse {
  return {
    id: LEDGER_ID,
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    familyId: null,
    createdAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** WEB-U05 同款选项：正常的现金账户 A、B，信用卡 C，已归档的 D。 */
function theAccounts() {
  return [
    anAccount({ id: ACCOUNT_A_ID, name: "A" }),
    anAccount({ id: ACCOUNT_B_ID, name: "B" }),
    anAccount({
      id: ACCOUNT_C_ID,
      name: "C",
      type: "CREDIT_CARD",
      category: "CREDIT",
      creditLimit: "10000",
      statementDay: 1,
      dueDay: 28,
      balance: null,
      outstanding: "0",
      usedCredit: "0",
      availableCredit: "10000",
    }),
    anAccount({ id: ACCOUNT_D_ID, name: "D", status: "ARCHIVED" }),
  ];
}

/** 默认值：上次转账的转出账户是 A。 */
function theDefaults(): TransactionDefaultsResponse {
  return {
    expense: { accountId: ACCOUNT_A_ID, categoryId: null },
    income: { accountId: null, categoryId: null },
    transfer: { accountId: ACCOUNT_A_ID },
    memberProfileId: null,
  };
}

/**
 * 汇率替身的配置（F-005）：键是 “date|source|target”，值是响应对象、“NONE”
 * （取不到，接口仍 200）或 “FAIL”（请求失败）。
 */
type RateStub = ExchangeRateResponse | "NONE" | "FAIL";
const rateTable = new Map<string, RateStub>();

/** 按用例配置汇率替身（各用例里调用）。 */
function stubRates(entries: Array<[string, string, string, RateStub]>) {
  rateTable.clear();
  for (const [date, source, target, stub] of entries) {
    rateTable.set(`${date}|${source}|${target}`, stub);
  }
}

/** 造一个按日期命中的汇率响应。 */
function aRate(date: string, rate: string): ExchangeRateResponse {
  return { requestedDate: date, rate, rateDate: date, basis: "ON_DATE" };
}

/** 缺省的转账表单，属性可覆盖。 */
function theForm(
  overrides: Partial<ComponentProps<typeof TransferForm>> = {},
): ReactElement {
  return (
    <TransferForm
      accounts={theAccounts()}
      defaults={theDefaults()}
      {...overrides}
    />
  );
}

/** 测试用的渲染：表单要读当前账本的上下文，币种清单和汇率用 Query 取数，照账户表单的测试包上关掉重试的 QueryClientProvider。 */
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

/** 一个字段输入框下方当前显示的错误。 */
function fieldMessages(label: string): string[] {
  const item = screen.getByLabelText(label).closest(".ant-form-item");
  return Array.from(
    item?.querySelectorAll(".ant-form-item-explain-error") ?? [],
  ).map((node) => node.textContent ?? "");
}

/**
 * 打开一个下拉并选中那一项：jsdom 里先开的下拉不会在开第二个时自动收起，
 * 同名选项会有两份，按 combobox 的 aria-controls 圈定它自己的选项再点
 * （openDropdownOptions 的同款写法）。
 */
async function chooseOption(user: UserEvent, label: string, option: string) {
  const combobox = screen.getByRole("combobox", { name: label });
  await user.click(combobox);
  const listId =
    combobox.getAttribute("aria-controls") ??
    combobox.getAttribute("aria-owns");
  const list = listId ? document.getElementById(listId) : null;
  const target = list
    ? within(list).getByRole("option", { name: option })
    : await screen.findByRole("option", { name: option });
  await user.click(target);
}

/**
 * 打开一个下拉并返回它自己的选项：jsdom 里先开的下拉不会在开第二个时自动
 * 收起，按 combobox 的 aria-controls 圈定各自的选项，不混在一起。
 */
async function openDropdownOptions(
  user: UserEvent,
  label: string,
): Promise<HTMLElement[]> {
  const combobox = screen.getByRole("combobox", { name: label });
  await user.click(combobox);
  const listId =
    combobox.getAttribute("aria-controls") ??
    combobox.getAttribute("aria-owns");
  const list = listId ? document.getElementById(listId) : null;
  if (!list) {
    return screen.getAllByRole("option");
  }
  return within(list).getAllByRole("option");
}

// 币种清单和汇率的取数替身（全文件的 describe 共用）：/currencies 回清单，
// /ledgers/{id}/exchange-rates 按查询串里的 date、source、target 从替身表里
// 分流——照记一笔表单测试的写法
beforeEach(() => {
  vi.mocked(apiClient.get).mockReset();
  vi.mocked(apiClient.get).mockImplementation(async (path: string) => {
    if (path === "/currencies") {
      return aCurrencyList();
    }
    const match = path.match(/^\/ledgers\/([^/]+)\/exchange-rates\?(.+)$/);
    if (match) {
      const params = new URLSearchParams(match[2]);
      const stub = rateTable.get(
        `${params.get("date")}|${params.get("source")}|${params.get("target")}`,
      );
      if (stub === undefined) {
        throw new Error(`汇率替身没有配置这个查询：${path}`);
      }
      if (stub === "FAIL") {
        throw new Error("汇率服务不可用");
      }
      if (stub === "NONE") {
        return {
          requestedDate: params.get("date"),
          rate: null,
          rateDate: null,
          basis: "NONE",
        };
      }
      return stub;
    }
    throw new Error(`未预期的请求：${path}`);
  });
});

/** 币种清单到手（写进模块的字典）之后，币种的文案和规则才是对的。 */
async function waitCurrenciesLoaded() {
  await waitFor(() => expect(decimalsOf("JPY")).toBe(0));
}

describe("转账表单（WEB-U09、WEB-U09a、WEB-U19）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("转出账户默认选上次转账的转出账户 A，转入账户不预选，日期默认 2026-12-28", () => {
    renderForm(theForm());

    expect(screen.getByText("A")).toBeInTheDocument();
    expect(screen.queryByText("B")).not.toBeInTheDocument();
    expect(screen.getByLabelText("交易日期")).toHaveValue("2026-12-28");
  });

  it("转出和转入都选 A 后提交：提示“转出和转入不能是同一个账户”，没有调接口（WEB-U09）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    await chooseOption(user, "转入账户", "A");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() =>
      expect(fieldMessages("转入账户")).toEqual(["转出和转入不能是同一个账户"]),
    );
    expect(recordTransaction).not.toHaveBeenCalled();
    expect(push).not.toHaveBeenCalled();
  });

  it("两个下拉里只有正常的现金账户 A、B，没有信用卡 C 和已归档的 D（WEB-U09a）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    // jsdom 里先开的下拉不会在开第二个时自动收起，按 combobox 的
    // aria-controls 圈定各自的选项，不混在一起
    let options = await openDropdownOptions(user, "转出账户");
    expect(options.map((option) => option.textContent)).toEqual(["A", "B"]);

    options = await openDropdownOptions(user, "转入账户");
    expect(options.map((option) => option.textContent)).toEqual(["A", "B"]);
  });

  it("转出 A、转入 B、金额 60 提交：接口调用一次，请求头带幂等键，正文是 TRANSFER，成功后回到首页（WEB-U09a）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm());

    // 转账没有“成员”这一项（F-004 WEB-U38：转账的成员由接口定，TXM-I05）
    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const [ledgerId, body, idempotencyKey] =
      vi.mocked(recordTransaction).mock.calls[0];
    expect(ledgerId).toBe(LEDGER_ID);
    expect(body.type).toBe("TRANSFER");
    expect(body.fromAccountId).toBe(ACCOUNT_A_ID);
    expect(body.toAccountId).toBe(ACCOUNT_B_ID);
    expect(body.amount).toBe("60");
    expect(body.categoryId).toBeUndefined();
    // 正文里没有 memberProfileId 键（WEB-U38；toEqual 把缺键和 undefined 视为相等）
    expect("memberProfileId" in body).toBe(false);
    // 第三个参数就是幂等键（请求头的拼写由 features/transactions/api.ts 负责）
    expect(idempotencyKey).toMatch(UUID_PATTERN);
    expect(push).toHaveBeenCalledWith("/");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("接口返回 409（幂等键重用）时提示条给出说明并生成新键，直接重交能成功（F-002 遗留第 13 条）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction)
      .mockRejectedValueOnce(
        new ApiError("IDEMPOTENCY_KEY_REUSED", "这个请求之前提交过，内容不一样"),
      )
      .mockResolvedValueOnce(aTransaction());
    renderForm(theForm());

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    // 提示条是接口的说明加上固定的解释（409 只在同一个键已经记下之后出现）
    const message = await screen.findByText("这个请求之前提交过，内容不一样");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(screen.getByText(IDEMPOTENCY_REUSE_NOTE)).toBeInTheDocument();

    // 直接重交：第二次带的是新键，接口的其它参数不变
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
    const [firstLedgerId, firstBody, firstKey] =
      vi.mocked(recordTransaction).mock.calls[0];
    const [secondLedgerId, secondBody, secondKey] =
      vi.mocked(recordTransaction).mock.calls[1];
    expect(secondKey).toMatch(UUID_PATTERN);
    expect(secondKey).not.toBe(firstKey);
    expect(secondLedgerId).toBe(firstLedgerId);
    expect(secondBody).toEqual(firstBody);
  });

  it("接口的说明没有明细时显示在表单上方，留在表单不跳转", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockRejectedValue(
      new ApiError("TXN_SAME_ACCOUNT", "接口的说明"),
    );
    renderForm(theForm());

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("接口的说明")).toBeInTheDocument();
    expect(push).not.toHaveBeenCalled();
  });

  it("接口 reject 了不是 ApiError 的错误时，表单上方显示“请求没有成功”，按钮恢复可点（W12）", async () => {
    const user = userEvent.setup();
    let rejectSubmit!: (reason: unknown) => void;
    vi.mocked(recordTransaction).mockImplementation(
      () =>
        new Promise<TransactionResponse>((_resolve, reject) => {
          rejectSubmit = reject;
        }),
    );
    renderForm(theForm());

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(recordTransaction).toHaveBeenCalled());
    // 提交期间按钮禁用（转圈；按钮里多了图标，按角色找，不按名字——表单里只有这一个按钮）
    const saveButton = screen.getByRole("button");
    expect(saveButton).toBeDisabled();

    rejectSubmit(new TypeError("Failed to fetch"));
    const message = await screen.findByText("请求没有成功");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    // 失败后 pending 复位：按钮上的图标没了，名字恢复成“保存”
    expect(saveButton).toBeEnabled();
    expect(push).not.toHaveBeenCalled();
  });

  it("提交中再触发一次提交事件（回车会派发的 submit 事件，这里直接注入）：接口只被调一次，成功后照旧回到首页（WEB-U19）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (value: TransactionResponse) => void;
    vi.mocked(recordTransaction).mockImplementation(
      () =>
        new Promise<TransactionResponse>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderForm(theForm());

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("金额"), "{enter}");
    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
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
    expect(recordTransaction).toHaveBeenCalledTimes(1);

    resolveSubmit(aTransaction());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});

/**
 * F-005 的跨币种转账（WEB-U63）：两个账户币种不同时显示“汇率”（转出→转入，
 * 按交易日期带出）和“转入金额”（转入账户的币种，默认转出 × 汇率），改哪个
 * 另一个跟着反算、以最后改的为准；表单下方预览两条腿折算本位币的金额和预计
 * 的汇兑损益；取不到自动汇率且两个都空时不能保存；同币种的表单和现在一样。
 */
describe("转账表单的跨币种（F-005 WEB-U63）", () => {
  /** WEB-U63 的选项：人民币现金 A 和美元现金 C。 */
  function theFxAccounts() {
    return [
      anAccount({ id: ACCOUNT_A_ID, name: "A" }),
      anAccount({ id: ACCOUNT_C_ID, name: "C", currency: "USD" }),
    ];
  }

  /** 默认转出账户是 A。 */
  function theFxDefaults(): TransactionDefaultsResponse {
    return {
      expense: { accountId: null, categoryId: null },
      income: { accountId: null, categoryId: null },
      transfer: { accountId: ACCOUNT_A_ID },
      memberProfileId: null,
    };
  }

  /** WEB-U63 的汇率替身：CNY→USD 0.138889、USD→CNY 7.2（转入腿折算用）。 */
  function stubWebU63Rates() {
    stubRates([
      ["2026-12-28", "CNY", "USD", aRate("2026-12-28", "0.138889")],
      ["2026-12-28", "USD", "CNY", aRate("2026-12-28", "7.2")],
    ]);
  }

  /** 渲染并填到 WEB-U63 的状态：A→C、转出 100、自动汇率已带出。 */
  async function fillCnyToUsd(user: UserEvent) {
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();
    await chooseOption(user, "转入账户", "C");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("0.138889"),
    );
  }

  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("选 A→C、转出输 100：汇率按日期带出 0.138889、转入金额 13.89、来源标“自动”，预览 100.00 / 100.01 和收益 0.01（WEB-U63）", async () => {
    stubWebU63Rates();
    const user = userEvent.setup();
    await fillCnyToUsd(user);

    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );
    expect(
      screen.getByText("两条腿折算本位币 100.00 / 100.01"),
    ).toBeInTheDocument();
    expect(screen.getByText("预计的汇兑损益：收益 0.01")).toBeInTheDocument();
    expect(screen.getByText("自动")).toBeInTheDocument();
    // 汇率查询恰好两条：转出→转入的带出和转入腿→本位币的折算（转出腿就是
    // 本位币，不查）
    const ratePaths = vi
      .mocked(apiClient.get)
      .mock.calls.map(([path]) => String(path))
      .filter((path) => path.includes("/exchange-rates"))
      .sort();
    expect(ratePaths).toEqual(
      [
        `/ledgers/${LEDGER_ID}/exchange-rates?date=2026-12-28&source=CNY&target=USD`,
        `/ledgers/${LEDGER_ID}/exchange-rates?date=2026-12-28&source=USD&target=CNY`,
      ].sort(),
    );
  });

  it("改转入金额 14.00：汇率反算 0.14、来源标“手动”，预览 100.00 / 100.80 和收益 0.80；提交正文带 toAmount、不带 conversionRate（WEB-U63、补充说明更正 3）", async () => {
    stubWebU63Rates();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );

    await user.clear(screen.getByLabelText("转入金额"));
    await user.type(screen.getByLabelText("转入金额"), "14.00");

    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("0.14"),
    );
    expect(
      screen.getByText("两条腿折算本位币 100.00 / 100.80"),
    ).toBeInTheDocument();
    expect(screen.getByText("预计的汇兑损益：收益 0.80")).toBeInTheDocument();
    expect(screen.getByText("手动")).toBeInTheDocument();
    expect(screen.queryByText("自动")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect(body.toAmount).toBe("14.00");
    expect("conversionRate" in body).toBe(false);
    expect(push).toHaveBeenCalledWith("/");
  });

  it("改汇率 0.15：转入金额跟着变 15.00；提交正文带 conversionRate、不带 toAmount（WEB-U63、补充说明更正 3）", async () => {
    stubWebU63Rates();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );

    await user.clear(screen.getByLabelText("汇率"));
    await user.type(screen.getByLabelText("汇率"), "0.15");

    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("15.00"),
    );

    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect(body.conversionRate).toBe("0.15");
    expect("toAmount" in body).toBe(false);
  });

  it("都没手改时提交：正文没有 conversionRate、toAmount 两个键（服务端按自动汇率算，补充说明更正 3）", async () => {
    stubWebU63Rates();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );

    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect("conversionRate" in body).toBe(false);
    expect("toAmount" in body).toBe(false);
  });

  it("改转出金额：按最后改的一边重算另一边——最后改的是转入金额时反算汇率（补充说明第二节第 3 条）", async () => {
    stubWebU63Rates();
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );
    await user.clear(screen.getByLabelText("转入金额"));
    await user.type(screen.getByLabelText("转入金额"), "14.00");
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("0.14"),
    );

    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "200");

    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("0.07"),
    );
    expect(screen.getByLabelText("转入金额")).toHaveValue("14.00");
  });

  it("改交易日期：汇率和转入金额清空、按新日期重新带出；转入腿小于转出腿时显示“损失”（补充说明第二节第 2、4 条）", async () => {
    stubRates([
      ["2026-12-28", "CNY", "USD", aRate("2026-12-28", "0.138889")],
      ["2026-12-28", "USD", "CNY", aRate("2026-12-28", "7.2")],
      ["2026-12-27", "CNY", "USD", aRate("2026-12-27", "0.125")],
      ["2026-12-27", "USD", "CNY", aRate("2026-12-27", "7.1")],
    ]);
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );

    await user.clear(screen.getByLabelText("交易日期"));
    await user.type(screen.getByLabelText("交易日期"), "2026-12-27");

    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("0.125"),
    );
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("12.50"),
    );
    expect(
      screen.getByText("两条腿折算本位币 100.00 / 88.75"),
    ).toBeInTheDocument();
    expect(screen.getByText("预计的汇兑损益：损失 11.25")).toBeInTheDocument();
  });

  it("两条腿折算的本位币金额相等（C→A：美元转人民币 100、转入 720.00）：显示“不产生汇兑损益”，没有收益或损失的字样（补充说明第二节第 4 条）", async () => {
    stubWebU63Rates();
    const user = userEvent.setup();
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();
    await chooseOption(user, "转出账户", "C");
    await chooseOption(user, "转入账户", "A");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");

    // 转出腿 100.00 × 7.20 = 720.00，转入腿就是 720.00 人民币：差额恰为 0
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("720.00"),
    );
    expect(
      screen.getByText("两条腿折算本位币 720.00 / 720.00"),
    ).toBeInTheDocument();
    expect(screen.getByText("不产生汇兑损益")).toBeInTheDocument();
    expect(screen.queryByText(/收益 \d/)).not.toBeInTheDocument();
    expect(screen.queryByText(/损失 \d/)).not.toBeInTheDocument();
  });

  it("取不到（NONE）且汇率、转入金额都空：显示那句说明、提交按钮禁用；手填汇率后能提交、转入金额跟着算出（WEB-U63、需求第 37 条）", async () => {
    stubRates([
      ["2026-12-28", "CNY", "USD", "NONE"],
      ["2026-12-28", "USD", "CNY", aRate("2026-12-28", "7.2")],
    ]);
    const user = userEvent.setup();
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();
    await chooseOption(user, "转入账户", "C");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");

    expect(await screen.findByText(NO_RATE_MESSAGE)).toBeInTheDocument();
    expect(screen.getByLabelText("汇率")).toHaveValue("");
    expect(screen.getByLabelText("转入金额")).toHaveValue("");
    expect(screen.getByRole("button", { name: "保存" })).toBeDisabled();

    await user.type(screen.getByLabelText("汇率"), "0.2");
    expect(screen.getByRole("button", { name: "保存" })).toBeEnabled();
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("20.00"),
    );
  });

  it("汇率请求失败：同样显示那句说明、两个都空时不能保存（补充说明第二节第 2 条）", async () => {
    stubRates([
      ["2026-12-28", "CNY", "USD", "FAIL"],
      ["2026-12-28", "USD", "CNY", aRate("2026-12-28", "7.2")],
    ]);
    const user = userEvent.setup();
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();
    await chooseOption(user, "转入账户", "C");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");

    expect(await screen.findByText(NO_RATE_MESSAGE)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeDisabled();
  });

  it("转入腿折算的汇率取不到：预览显示“取不到汇率，暂时算不出折算金额”，不显示折算的数字（补充说明第二节第 4 条）", async () => {
    stubRates([
      ["2026-12-28", "CNY", "USD", aRate("2026-12-28", "0.138889")],
      ["2026-12-28", "USD", "CNY", "NONE"],
    ]);
    const user = userEvent.setup();
    await fillCnyToUsd(user);
    await waitFor(() =>
      expect(screen.getByLabelText("转入金额")).toHaveValue("13.89"),
    );

    expect(
      await screen.findByText("取不到汇率，暂时算不出折算金额"),
    ).toBeInTheDocument();
    expect(screen.queryByText(/两条腿折算本位币/)).not.toBeInTheDocument();
    expect(screen.queryByText(/预计的汇兑损益/)).not.toBeInTheDocument();
  });

  it("换转出账户到日元账户：金额按新币种的小数位重新校验（补充说明第二节第 2 条）", async () => {
    stubRates([
      ["2026-12-28", "JPY", "USD", aRate("2026-12-28", "0.006667")],
      ["2026-12-28", "JPY", "CNY", aRate("2026-12-28", "0.048")],
      ["2026-12-28", "USD", "CNY", aRate("2026-12-28", "7.2")],
    ]);
    const user = userEvent.setup();
    renderForm(
      theForm({
        accounts: [
          ...theFxAccounts(),
          anAccount({ id: ACCOUNT_D_ID, name: "J", currency: "JPY" }),
        ],
        defaults: theFxDefaults(),
      }),
      { enabledCurrencies: ["CNY", "USD", "JPY"] },
    );
    await waitCurrenciesLoaded();
    await chooseOption(user, "转入账户", "C");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100.5");

    await chooseOption(user, "转出账户", "J");
    await waitFor(() =>
      expect(fieldMessages("金额")).toEqual(["日元最多 0 位小数"]),
    );
  });

  it("同币种（A→B 都是人民币）：没有汇率、转入金额和预览，也没有汇率查询；提交正文没有 conversionRate、toAmount 键（WEB-U63、WEB-U67、需求第 30 条）", async () => {
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    const user = userEvent.setup();
    renderForm(theForm());
    await waitCurrenciesLoaded();

    await chooseOption(user, "转入账户", "B");
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "60");

    expect(screen.queryByLabelText("汇率")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("转入金额")).not.toBeInTheDocument();
    expect(screen.queryByText(/折算本位币/)).not.toBeInTheDocument();
    expect(screen.queryByText(/汇兑损益/)).not.toBeInTheDocument();
    expect(
      vi
        .mocked(apiClient.get)
        .mock.calls.map(([path]) => String(path))
        .filter((path) => path.includes("/exchange-rates")),
    ).toEqual([]);

    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect("conversionRate" in body).toBe(false);
    expect("toAmount" in body).toBe(false);
  });
});
