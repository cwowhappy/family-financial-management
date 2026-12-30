import type { ComponentProps, ReactElement } from "react";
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
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { aMemberProfile } from "@/features/family/test-fixtures";
import { apiClient, ApiError } from "@/lib/api-client";
import type {
  ExchangeRateResponse,
  LedgerResponse,
  TransactionDefaultsResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { decimalsOf } from "../../currency/api";
import { recordTransaction } from "../api";
import { IDEMPOTENCY_REUSE_NOTE } from "../idempotency-key";
import { aCategory, aTransaction } from "../test-fixtures";
import { RecordTransactionForm } from "./RecordTransactionForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ recordTransaction: vi.fn() }));

// 币种清单和汇率走 TanStack Query（F-005）：替身在 apiClient 这一层，真实的
// fetchCurrencies/useCurrencies/useExchangeRate 参与取数，decimalsOf 等同步
// 助手读到的就是真实清单（照账户表单测试的写法）
vi.mock("@/lib/api-client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api-client")>();
  return { ...actual, apiClient: { ...actual.apiClient, get: vi.fn() } };
});

// “今天”固定到 2026-12-28（WEB-U05：日期默认按账本的时区算）；多币种的用例
// 在各自的 beforeEach 里改成 2026-12-29（WEB-U54 的交易日期）
const clock = vi.hoisted(() => ({ today: "2026-12-28" }));
vi.mock("@/lib/ledger-date", () => ({
  todayInLedgerZone: () => clock.today,
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const ACCOUNT_A_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_B_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";
const ACCOUNT_C_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c52";
const ACCOUNT_D_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c55";
const CATEGORY_FOOD_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70";
const CATEGORY_TRAFFIC_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71";
const CATEGORY_SALARY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const CATEGORY_BREAKFAST_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";
const CATEGORY_SOYMILK_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75";
const CATEGORY_PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c76";
const CATEGORY_LITTER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c77";
const CATEGORY_HIDDEN_COFFEE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c78";
/** F-004 WEB-U34 的成员档案：张三、李四、小张（状态正常）、老张（已归档）。 */
const PROFILE_ZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c90";
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";
const PROFILE_XIAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c92";
const PROFILE_LAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c93";

/** UUID 的形状（WEB-U07：请求头的幂等键）。 */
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

/**
 * 汇率替身的配置（F-005）：键是 “date|source|target”，值是响应对象、“NONE”
 * （取不到，接口仍 200）或 “FAIL”（请求失败）。
 */
type RateStub = ExchangeRateResponse | "NONE" | "FAIL";
const rateTable = new Map<string, RateStub>();

/** 按用例配置汇率替身（beforeEach 里调用）。 */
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

/** WEB-U05 的选项：正常的现金账户 A、B，信用卡 C，已归档的 D。 */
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

/** WEB-U05 的分类：支出 c餐饮、c交通，收入 c工资。 */
function theCategories() {
  return [
    aCategory({ id: CATEGORY_FOOD_ID, name: "c餐饮", type: "EXPENSE" }),
    aCategory({
      id: CATEGORY_TRAFFIC_ID,
      name: "c交通",
      type: "EXPENSE",
      sortOrder: 1,
    }),
    aCategory({ id: CATEGORY_SALARY_ID, name: "c工资", type: "INCOME" }),
  ];
}

/**
 * WEB-U20 的分类：餐饮 → 早餐 → 豆浆 三级；宠物（已隐藏）下有猫砂（已隐藏）；
 * 咖啡（已隐藏）。页面取的是 GET /categories（只有状态正常的），这里连已
 * 隐藏的一起传进去，正好核实施工时防御性筛选：带不带都不影响结果。
 */
function theThreeLevelCategories() {
  return [
    aCategory({ id: CATEGORY_FOOD_ID, name: "餐饮" }),
    aCategory({
      id: CATEGORY_BREAKFAST_ID,
      name: "早餐",
      parentId: CATEGORY_FOOD_ID,
    }),
    aCategory({
      id: CATEGORY_SOYMILK_ID,
      name: "豆浆",
      parentId: CATEGORY_BREAKFAST_ID,
    }),
    aCategory({
      id: CATEGORY_PET_ID,
      name: "宠物",
      sortOrder: 1,
      status: "HIDDEN",
    }),
    aCategory({
      id: CATEGORY_LITTER_ID,
      name: "猫砂",
      parentId: CATEGORY_PET_ID,
      status: "HIDDEN",
    }),
    aCategory({
      id: CATEGORY_HIDDEN_COFFEE_ID,
      name: "咖啡",
      sortOrder: 2,
      status: "HIDDEN",
    }),
  ];
}

/** WEB-U05 的默认值：支出是（B，c交通），收入没有上次的记录。 */
function theDefaults(): TransactionDefaultsResponse {
  return {
    expense: { accountId: ACCOUNT_B_ID, categoryId: CATEGORY_TRAFFIC_ID },
    income: { accountId: null, categoryId: null },
    transfer: { accountId: ACCOUNT_A_ID },
    memberProfileId: null,
  };
}

/** 缺省的记一笔表单，属性可覆盖。 */
function theForm(
  overrides: Partial<ComponentProps<typeof RecordTransactionForm>> = {},
): ReactElement {
  return (
    <RecordTransactionForm
      accounts={theAccounts()}
      categories={theCategories()}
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

/** 一个字段输入框下方当前显示的错误（antd 渲染成 .ant-form-item-explain-error）。 */
function fieldMessages(label: string): string[] {
  const item = screen.getByLabelText(label).closest(".ant-form-item");
  return Array.from(
    item?.querySelectorAll(".ant-form-item-explain-error") ?? [],
  ).map((node) => node.textContent ?? "");
}

/** 打开一个下拉并选中那一项。 */
async function chooseOption(user: UserEvent, label: string, option: string) {
  await user.click(screen.getByRole("combobox", { name: label }));
  await user.click(await screen.findByRole("option", { name: option }));
}

/**
 * 点类型切换的按钮（WEB-U05）：按钮样式的 Radio 的原生 input 有
 * `pointer-events: none`，点它外面包着的 label 才算点在控件上。
 */
async function chooseType(user: UserEvent, name: string) {
  const label = screen.getByRole("radio", { name }).closest("label");
  expect(label).not.toBeNull();
  await user.click(label as HTMLElement);
}

/** 填一笔能通过客户端校验的支出：金额 12.50、账户 A、分类 c餐饮，提交。 */
async function fillValidExpenseAndSubmit(user: UserEvent) {
  await user.clear(screen.getByLabelText("金额"));
  await user.type(screen.getByLabelText("金额"), "12.50");
  await chooseOption(user, "资金账户", "A");
  await chooseOption(user, "分类", "c餐饮");
  await user.click(screen.getByRole("button", { name: "保存" }));
}

// 币种清单和汇率的取数替身（全文件的 describe 共用）：/currencies 回清单，
// /ledgers/{id}/exchange-rates 按查询串里的 date、source、target 从替身表里
// 分流——断言汇率查询的参数就断言 apiClient.get 收到的路径和查询串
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

describe("记一笔表单（WEB-U05、WEB-U06）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("类型默认是支出，日期默认是 2026-12-28（按账本的时区算），金额空着（WEB-U05）", () => {
    renderForm(theForm());

    expect(
      (screen.getByRole("radio", { name: "支出" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(
      (screen.getByRole("radio", { name: "收入" }) as HTMLInputElement).checked,
    ).toBe(false);
    expect(screen.getByLabelText("交易日期")).toHaveValue("2026-12-28");
    expect(screen.getByLabelText("金额")).toHaveValue("");
  });

  it("账户默认选 B（上次使用的），下拉里只有正常的现金账户 A、B（WEB-U05）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    expect(screen.getByText("B")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "资金账户" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual(["A", "B"]);
  });

  it("分类默认选 c交通，下拉里只有支出的分类（WEB-U05）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    expect(screen.getByText("c交通")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "c餐饮",
      "c交通",
    ]);
  });

  it("切到收入后分类下拉只有收入的分类、分类不预选，账户不动（WEB-U05）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    await chooseType(user, "收入");

    // 收入的默认分类是 null，不再预选；账户还是 B（不因切换类型被换掉）
    expect(screen.queryByText("c交通")).not.toBeInTheDocument();
    expect(screen.getByText("B")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual(["c工资"]);
  });

  it("分类的选项按层级到三级：餐饮、　早餐、　　豆浆；已隐藏的宠物、猫砂、咖啡不在里面（WEB-U20）", async () => {
    const user = userEvent.setup();
    renderForm(
      theForm({
        categories: theThreeLevelCategories(),
        defaults: {
          expense: { accountId: ACCOUNT_B_ID, categoryId: null },
          income: { accountId: null, categoryId: null },
          transfer: { accountId: ACCOUNT_A_ID },
          memberProfileId: null,
        },
      }),
    );

    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "　早餐",
      "　　豆浆",
    ]);
  });

  it("有图标的分类选项带图标，没有图标的不带（设计 4.2：有图标的显示图标）", async () => {
    const user = userEvent.setup();
    renderForm(
      theForm({
        categories: [
          aCategory({ id: CATEGORY_FOOD_ID, name: "餐饮" }),
          aCategory({
            id: CATEGORY_BREAKFAST_ID,
            name: "早餐",
            parentId: CATEGORY_FOOD_ID,
            icon: "coffee",
          }),
        ],
        defaults: {
          expense: { accountId: null, categoryId: null },
          income: { accountId: null, categoryId: null },
          transfer: { accountId: null },
          memberProfileId: null,
        },
      }),
    );

    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "　早餐",
    ]);
    // 早餐的选项里带 coffee 的图标（照分类管理页测试的断法）
    const breakfastOption = options.find(
      (option) => option.textContent === "　早餐",
    );
    expect(breakfastOption?.querySelector(".anticon-coffee")).not.toBeNull();
    expect(options[0]?.querySelector(".anticon")).toBeNull();
  });

  it("依次输入 0、-5、1.005、abc 后提交，金额下方恰好一条提示，都没有调接口（WEB-U06）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());
    const cases: [string, string][] = [
      ["0", "金额必须大于 0"],
      ["-5", "金额必须大于 0"],
      ["1.005", "金额最多 2 位小数"],
      ["abc", "请输入数字"],
    ];

    for (const [input, message] of cases) {
      await user.clear(screen.getByLabelText("金额"));
      await user.type(screen.getByLabelText("金额"), input);
      await user.click(screen.getByRole("button", { name: "保存" }));
      await waitFor(() => expect(fieldMessages("金额")).toEqual([message]));
    }

    expect(recordTransaction).not.toHaveBeenCalled();
  });

  it("金额的其它写法各只报一条：空、.5、1e3 报数字的提示，整数 16 位报整数位的提示", async () => {
    const user = userEvent.setup();
    renderForm(theForm());
    const cases: [string, string][] = [
      ["", "请输入金额"],
      [".5", "请输入数字"],
      ["1e3", "请输入数字"],
      ["1234567890123456", "金额的整数部分最多 15 位"],
    ];

    for (const [input, message] of cases) {
      await user.clear(screen.getByLabelText("金额"));
      // userEvent 不接受空的按键串：空着就是“什么都没输入”
      if (input) {
        await user.type(screen.getByLabelText("金额"), input);
      }
      await user.click(screen.getByRole("button", { name: "保存" }));
      await waitFor(() => expect(fieldMessages("金额")).toEqual([message]));
    }

    expect(recordTransaction).not.toHaveBeenCalled();
  });

  it("金额填对、分类没选时提交，分类下方提示“请选择分类”，不调接口（WEB-U06）", async () => {
    const user = userEvent.setup();
    renderForm(theForm());

    // 分类没有“清空”的控件：切到收入后收入的默认分类是 null，等价于清空
    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "12.50");
    await chooseType(user, "收入");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(fieldMessages("分类")).toEqual(["请选择分类"]));
    expect(recordTransaction).not.toHaveBeenCalled();
  });
});

describe("记一笔表单的提交（WEB-U07、WEB-U08、WEB-U19）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("填 12.50、选 A 和 c餐饮提交：接口调用一次，请求头带 UUID 形状的幂等键，正文金额是字符串、类型是支出（WEB-U07）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const [ledgerId, body, idempotencyKey] =
      vi.mocked(recordTransaction).mock.calls[0];
    expect(ledgerId).toBe(LEDGER_ID);
    expect(body.type).toBe("EXPENSE");
    expect(body.amount).toBe("12.50");
    expect(body.accountId).toBe(ACCOUNT_A_ID);
    expect(body.categoryId).toBe(CATEGORY_FOOD_ID);
    expect(body.transactionDate).toBe("2026-12-28");
    // 第三个参数就是幂等键（请求头的拼写由 features/transactions/api.ts 负责，
    // 头确实发出去的用例在 api-client.test.ts）
    expect(idempotencyKey).toMatch(UUID_PATTERN);
    expect(push).toHaveBeenCalledWith("/");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("提交期间按钮禁用（WEB-U07）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (value: TransactionResponse) => void;
    vi.mocked(recordTransaction).mockImplementation(
      () =>
        new Promise<TransactionResponse>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalled());
    // 提交期间按钮禁用（转圈；按钮里多了图标，按角色找，不按名字）
    expect(screen.getByRole("button")).toBeDisabled();
    resolveSubmit(aTransaction());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
  });

  it("接口返回 amount 的字段级错误时显示在金额下方，再提交带的还是同一个键（WEB-U07）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          { field: "amount", code: "POSITIVE", message: "金额必须大于 0" },
        ],
      }),
    );
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const firstKey = vi.mocked(recordTransaction).mock.calls[0][2];
    const message = await screen.findByText("金额必须大于 0");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("金额"),
    );

    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(2));
    const secondKey = vi.mocked(recordTransaction).mock.calls[1][2];
    expect(secondKey).toMatch(UUID_PATTERN);
    expect(secondKey).toBe(firstKey);
    expect(push).not.toHaveBeenCalled();
  });

  it("接口返回 409（幂等键重用）时提示条给出说明并生成新键，直接重交能成功（F-002 遗留第 13 条）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction)
      .mockRejectedValueOnce(
        new ApiError("IDEMPOTENCY_KEY_REUSED", "这个请求之前提交过，内容不一样"),
      )
      .mockResolvedValueOnce(aTransaction());
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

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

  it("成功后回到首页并重新取数（WEB-U08）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("接口返回 TXN_DATE_BEFORE_OPENING 时留在表单，说明显示在表单上方（WEB-U08）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockRejectedValue(
      new ApiError("TXN_DATE_BEFORE_OPENING", "交易日期不能早于账户的期初日期"),
    );
    renderForm(theForm());

    await fillValidExpenseAndSubmit(user);

    const message = await screen.findByText("交易日期不能早于账户的期初日期");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(message.closest(".ant-form-item")).toBeNull();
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

    await fillValidExpenseAndSubmit(user);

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

    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "12.50");
    await chooseOption(user, "资金账户", "A");
    await chooseOption(user, "分类", "c餐饮");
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

describe("记一笔表单的入口参数（控制者要求的另加用例）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("type=income 进入时类型是收入，分类按收入的默认值不预选", () => {
    renderForm(theForm({ type: "INCOME" }));

    expect(
      (screen.getByRole("radio", { name: "收入" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(screen.queryByText("c交通")).not.toBeInTheDocument();
  });

  it("accountId 在选项里时预选它", () => {
    renderForm(theForm({ accountId: ACCOUNT_A_ID }));

    expect(screen.getByText("A")).toBeInTheDocument();
    expect(screen.queryByText("B")).not.toBeInTheDocument();
  });

  it("accountId 不在选项里（比如信用卡）时用这个类型的默认账户 B", () => {
    renderForm(theForm({ accountId: ACCOUNT_C_ID }));

    expect(screen.getByText("B")).toBeInTheDocument();
    expect(screen.queryByText("A")).not.toBeInTheDocument();
  });

  it("next 是站内的路径时成功后回到那里", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm({ next: "/transactions" }));

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("next 是站外的地址时成功后回到首页", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm({ next: "https://evil.example.com/phishing" }));

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});

/**
 * F-004 的成员档案（设计 4.7、WEB-U34、WEB-U35）：页面在家庭账本下取了成员
 * 档案交给表单（`memberProfiles` 属性），个人账本不给这个属性。档案的顺序是
 * 接口给的创建时间序，选项由表单按姓名的拼音重排。
 */
describe("记一笔表单的成员（F-004 WEB-U34）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  /** WEB-U34 的档案：接口按创建时间给的顺序（张三在前），都状态正常。 */
  function theMemberProfiles() {
    return [
      aMemberProfile({ id: PROFILE_ZHANG_ID, name: "张三" }),
      aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
      aMemberProfile({ id: PROFILE_XIAOZHANG_ID, name: "小张" }),
    ];
  }

  /** 默认成员是张三的默认值（家庭账本里接口的 defaults.memberProfileId）。 */
  function theFamilyDefaults(): TransactionDefaultsResponse {
    return { ...theDefaults(), memberProfileId: PROFILE_ZHANG_ID };
  }

  it("有成员档案时“资金账户”之后显示必选的成员下拉，选项按姓名的拼音排，预选默认的档案，提交正文带 memberProfileId（WEB-U34）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(
      theForm({
        memberProfiles: theMemberProfiles(),
        defaults: theFamilyDefaults(),
      }),
    );

    // 预选默认的档案 张三
    expect(screen.getByText("张三")).toBeInTheDocument();
    // 选项按姓名的拼音排：李四、小张、张三（接口给的顺序是 张三、李四、小张）
    await user.click(screen.getByRole("combobox", { name: "成员" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "李四",
      "小张",
      "张三",
    ]);
    await user.keyboard("{Escape}");
    // “成员”在“资金账户”之后（表单项的次序，按 label 元素的先后）
    const labelTexts = [
      ...screen
        .getByLabelText("成员")
        .closest("form")!
        .querySelectorAll("label"),
    ].map((label) => label.textContent);
    expect(labelTexts.indexOf("成员")).toBe(labelTexts.indexOf("资金账户") + 1);

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    // 整正文比较：接口对不认识的键是拒（TXM-I06），逐字段断言抓不到多带的键
    expect(vi.mocked(recordTransaction).mock.calls[0][1]).toEqual({
      type: "EXPENSE",
      amount: "12.50",
      accountId: ACCOUNT_A_ID,
      categoryId: CATEGORY_FOOD_ID,
      transactionDate: "2026-12-28",
      memberProfileId: PROFILE_ZHANG_ID,
    });
  });

  it("默认成员不在选项里（已归档）时不预选，空着提交提示“请选择成员”，不调接口（WEB-U34）", async () => {
    const user = userEvent.setup();
    renderForm(
      theForm({
        memberProfiles: theMemberProfiles(),
        defaults: { ...theDefaults(), memberProfileId: PROFILE_LAOZHANG_ID },
      }),
    );

    // 已归档的老张不在选项里，不预选
    expect(screen.queryByText("老张")).not.toBeInTheDocument();
    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(fieldMessages("成员")).toEqual(["请选择成员"]));
    expect(recordTransaction).not.toHaveBeenCalled();
  });

  it("已归档的档案不在选项里（页面取的是状态正常的，带进来也不出）", async () => {
    const user = userEvent.setup();
    renderForm(
      theForm({
        memberProfiles: [
          ...theMemberProfiles(),
          aMemberProfile({
            id: PROFILE_LAOZHANG_ID,
            name: "老张",
            status: "ARCHIVED",
          }),
        ],
        defaults: theFamilyDefaults(),
      }),
    );

    await user.click(screen.getByRole("combobox", { name: "成员" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "李四",
      "小张",
      "张三",
    ]);
  });

  it("档案列表是空数组（家庭账本里一个状态正常的档案都没有）时仍显示必选的成员下拉，空着提交提示“请选择成员”", async () => {
    const user = userEvent.setup();
    renderForm(
      theForm({
        memberProfiles: [],
        defaults: { ...theDefaults(), memberProfileId: null },
      }),
    );

    expect(screen.getByLabelText("成员")).toBeInTheDocument();
    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(fieldMessages("成员")).toEqual(["请选择成员"]));
    expect(recordTransaction).not.toHaveBeenCalled();
  });
});

describe("记一笔表单没有成员档案的时候（F-004 WEB-U35）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("没有 memberProfiles 属性（个人账本）时没有“成员”这一项，提交正文里也没有 memberProfileId 键（WEB-U35）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm());

    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    // 强断言：键不存在（toEqual 把缺键和 undefined 视为相等）
    expect("memberProfileId" in body).toBe(false);
  });
});

/**
 * F-005 的多币种（WEB-U53 到 WEB-U57）：账本启用了多个币种时出现“币种”下拉
 * （默认所选账户的币种），外币消费显示汇率（按交易日期带出）、折算金额和
 * 实际扣款金额，实扣大于折算出现手续费的勾选框。汇率替身在 apiClient 这一层，
 * 按日期和币种对分流。
 */
describe("记一笔的币种下拉（F-005 WEB-U53）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
    clock.today = "2026-12-28";
  });

  // 正文“四个键都不带”的断言在本组最后一条（和这条只差一次提交，不留两份）
  it("账本只启用人民币时没有“币种”这一项，行为和现在一样（WEB-U53、需求第 51 条）", async () => {
    renderForm(theForm());
    await waitCurrenciesLoaded();

    expect(screen.queryByLabelText("币种")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("汇率")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("实际扣款金额")).not.toBeInTheDocument();
  });

  it("启用 [CNY,USD,EUR] 时有“币种”下拉、默认是所选账户的币种、选项恰好三个（WEB-U53）", async () => {
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD", "EUR"] });
    await waitCurrenciesLoaded();

    const dropdown = screen.getByLabelText("币种");
    expect(dropdown).toBeInTheDocument();
    // 默认是所选账户 B 的币种（人民币）；欧元不在字典里，只显示代码
    expect(screen.getByText("人民币 CNY")).toBeInTheDocument();
    await user.click(dropdown);
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "人民币 CNY",
      "美元 USD",
      "EUR",
    ]);
  });

  it("只启用人民币的账本记一笔：正文里没有 currency、exchangeRate、settledAmount、recordFee 四个键（需求第 51 条）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm());
    await waitCurrenciesLoaded();

    await fillValidExpenseAndSubmit(user);

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    for (const key of [
      "currency",
      "exchangeRate",
      "settledAmount",
      "recordFee",
    ]) {
      expect(key in body).toBe(false);
    }
  });
});

describe("记一笔的外币消费：汇率、折算与实扣（F-005 WEB-U54）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
    clock.today = "2026-12-29";
    stubRates([["2026-12-29", "USD", "CNY", aRate("2026-12-29", "7.2")]]);
  });

  /** 填到 WEB-U54 的状态：账户 A、分类 c餐饮、币种美元、金额 100（日期缺省就是 2026-12-29）。 */
  async function fillUsdExpense(user: UserEvent) {
    await chooseOption(user, "资金账户", "A");
    await chooseOption(user, "分类", "c餐饮");
    await chooseOption(user, "币种", "美元 USD");
    await user.clear(screen.getByLabelText("金额（USD）"));
    await user.type(screen.getByLabelText("金额（USD）"), "100");
  }

  it("选美元带出 7.2：汇率查询的参数恰好是日期和币种对，折算 720.00、实扣预填 720.00、来源标“自动”（WEB-U54）", async () => {
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);

    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("7.2"),
    );
    // 汇率按交易日期带出，查询恰好一次（同一键 10 分钟内不重发）
    expect(
      vi
        .mocked(apiClient.get)
        .mock.calls.map(([path]) => String(path))
        .filter((path) => path.includes("/exchange-rates")),
    ).toEqual([
      `/ledgers/${LEDGER_ID}/exchange-rates?date=2026-12-29&source=USD&target=CNY`,
    ]);
    expect(screen.getByText("折算金额 720.00")).toBeInTheDocument();
    expect(screen.getByLabelText("实际扣款金额")).toHaveValue("720.00");
    expect(screen.getByText("自动")).toBeInTheDocument();
    expect(screen.queryByText("手动")).not.toBeInTheDocument();
  });

  it("把汇率改成 7.25：折算 725.00、实扣的默认值跟着变 725.00、来源标“手动”（WEB-U54）", async () => {
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("7.2"),
    );

    await user.clear(screen.getByLabelText("汇率"));
    await user.type(screen.getByLabelText("汇率"), "7.25");

    expect(screen.getByText("折算金额 725.00")).toBeInTheDocument();
    await waitFor(() =>
      expect(screen.getByLabelText("实际扣款金额")).toHaveValue("725.00"),
    );
    expect(screen.getByText("手动")).toBeInTheDocument();
    expect(screen.queryByText("自动")).not.toBeInTheDocument();
  });

  it("金额改成 200：折算 1450.00、实扣的默认值跟着变（WEB-U54；用例原文印的 1440.00 与它自带的公式 200.00 × 7.25 对不上，按公式断言）", async () => {
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("7.2"),
    );
    await user.clear(screen.getByLabelText("汇率"));
    await user.type(screen.getByLabelText("汇率"), "7.25");

    await user.clear(screen.getByLabelText("金额（USD）"));
    await user.type(screen.getByLabelText("金额（USD）"), "200");

    // 折算的显示走 formatAmount（千分位）：四位数的折算带逗号
    expect(await screen.findByText("折算金额 1,450.00")).toBeInTheDocument();
    await waitFor(() =>
      expect(screen.getByLabelText("实际扣款金额")).toHaveValue("1450.00"),
    );
  });

  it("提交正文：currency 是 USD、手动汇率 7.25、实扣 1450.00，没有 recordFee 键（WEB-U54；实扣按公式 200.00 × 7.25）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("7.2"),
    );
    await user.clear(screen.getByLabelText("汇率"));
    await user.type(screen.getByLabelText("汇率"), "7.25");
    await user.clear(screen.getByLabelText("金额（USD）"));
    await user.type(screen.getByLabelText("金额（USD）"), "200");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect(body.currency).toBe("USD");
    // 汇率是用户手改过的：正文带手动值（自动带出的不带——服务端自己取）
    expect(body.exchangeRate).toBe("7.25");
    expect(body.settledAmount).toBe("1450.00");
    expect("recordFee" in body).toBe(false);
    expect(push).toHaveBeenCalledWith("/");
  });
});

describe("记一笔的手续费勾选框（F-005 WEB-U55）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
    clock.today = "2026-12-29";
    stubRates([["2026-12-29", "USD", "CNY", aRate("2026-12-29", "7.2")]]);
  });

  async function fillUsdExpense(user: UserEvent) {
    await chooseOption(user, "资金账户", "A");
    await chooseOption(user, "分类", "c餐饮");
    await chooseOption(user, "币种", "美元 USD");
    await user.clear(screen.getByLabelText("金额（USD）"));
    await user.type(screen.getByLabelText("金额（USD）"), "100");
    await waitFor(() =>
      expect(screen.getByLabelText("汇率")).toHaveValue("7.2"),
    );
  }

  it("实扣输 720.50 出现勾选框和差额 0.50、默认不勾；720.00 和 719.99 时没有勾选框（WEB-U55）", async () => {
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await user.clear(screen.getByLabelText("实际扣款金额"));
    await user.type(screen.getByLabelText("实际扣款金额"), "720.50");

    const checkbox = await screen.findByRole("checkbox");
    expect(checkbox).not.toBeChecked();
    expect(screen.getByText("把差额（0.50）记一笔手续费")).toBeInTheDocument();

    await user.clear(screen.getByLabelText("实际扣款金额"));
    await user.type(screen.getByLabelText("实际扣款金额"), "720.00");
    await waitFor(() =>
      expect(screen.queryByRole("checkbox")).not.toBeInTheDocument(),
    );

    await user.clear(screen.getByLabelText("实际扣款金额"));
    await user.type(screen.getByLabelText("实际扣款金额"), "719.99");
    await waitFor(() =>
      expect(screen.queryByRole("checkbox")).not.toBeInTheDocument(),
    );
  });

  it("勾上后提交正文带 recordFee: true（WEB-U55）", async () => {
    const user = userEvent.setup();
    vi.mocked(recordTransaction).mockResolvedValue(aTransaction());
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await user.clear(screen.getByLabelText("实际扣款金额"));
    await user.type(screen.getByLabelText("实际扣款金额"), "720.50");
    await user.click(await screen.findByRole("checkbox"));
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(recordTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(recordTransaction).mock.calls[0][1];
    expect(body.recordFee).toBe(true);
  });
});

describe("记一笔取不到自动汇率的时候（F-005 WEB-U56）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
    clock.today = "2026-12-29";
  });

  const NO_RATE_MESSAGE = "取不到这一天的自动汇率，可以手动填写或稍后重试";

  /** 填到外币消费的状态（汇率接口返回什么由用例配置）。 */
  async function fillUsdExpense(user: UserEvent) {
    await chooseOption(user, "资金账户", "A");
    await chooseOption(user, "分类", "c餐饮");
    await chooseOption(user, "币种", "美元 USD");
    await user.clear(screen.getByLabelText("金额（USD）"));
    await user.type(screen.getByLabelText("金额（USD）"), "100");
  }

  it("basis 是 NONE：显示提示、汇率框可以手填（WEB-U56）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", "NONE"]]);
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);

    expect(await screen.findByText(NO_RATE_MESSAGE)).toBeInTheDocument();
    expect(screen.getByLabelText("汇率")).toHaveValue("");
    await user.type(screen.getByLabelText("汇率"), "7.19");
    expect(screen.getByLabelText("汇率")).toHaveValue("7.19");
  });

  it("汇率请求失败：同样显示提示（WEB-U56）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", "FAIL"]]);
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);

    expect(await screen.findByText(NO_RATE_MESSAGE)).toBeInTheDocument();
  });

  it("不填汇率也不填实扣提交：422 的说明落在实扣输入框下（WEB-U56）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", "NONE"]]);
    vi.mocked(recordTransaction).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "settledAmount",
            code: "REQUIRED",
            message: "实际扣款金额必填",
          },
        ],
      }),
    );
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText("实际扣款金额必填");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("实际扣款金额"),
    );
    expect(push).not.toHaveBeenCalled();
  });

  it("填了实扣、缺汇率提交：TXN_EXCHANGE_RATE_REQUIRED 的说明落在表单上方（WEB-U56）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", "NONE"]]);
    vi.mocked(recordTransaction).mockRejectedValue(
      new ApiError(
        "TXN_EXCHANGE_RATE_REQUIRED",
        "取不到这个日期的汇率，请手动填写汇率或者稍后重试",
      ),
    );
    const user = userEvent.setup();
    renderForm(theForm(), { enabledCurrencies: ["CNY", "USD"] });
    await waitCurrenciesLoaded();

    await fillUsdExpense(user);
    await user.clear(screen.getByLabelText("实际扣款金额"));
    await user.type(screen.getByLabelText("实际扣款金额"), "500.00");
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText(
      "取不到这个日期的汇率，请手动填写汇率或者稍后重试",
    );
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(message.closest(".ant-form-item")).toBeNull();
    expect(push).not.toHaveBeenCalled();
  });
});

describe("记一笔：账户币种不是本位币（F-005 WEB-U57）", () => {
  beforeEach(() => {
    vi.mocked(recordTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
    clock.today = "2026-12-29";
  });

  /** WEB-U57 的选项：人民币现金 A 和美元现金 C。 */
  function theFxAccounts() {
    return [
      anAccount({ id: ACCOUNT_A_ID, name: "A" }),
      anAccount({ id: ACCOUNT_C_ID, name: "C", currency: "USD" }),
    ];
  }

  /** 默认账户是美元现金 C。 */
  function theFxDefaults(): TransactionDefaultsResponse {
    return {
      expense: { accountId: ACCOUNT_C_ID, categoryId: CATEGORY_FOOD_ID },
      income: { accountId: null, categoryId: null },
      transfer: { accountId: ACCOUNT_A_ID },
      memberProfileId: null,
    };
  }

  it("账户 C（USD）、币种缺省美元：没有汇率输入项，按自动汇率显示折算 720.00、能保存（WEB-U57）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", aRate("2026-12-29", "7.2")]]);
    const user = userEvent.setup();
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();

    // 币种缺省是账户的币种（美元）；交易币种和账户相同，金额的标题不带代码
    expect(screen.getByText("美元 USD")).toBeInTheDocument();
    expect(screen.getByLabelText("金额")).toBeInTheDocument();

    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");

    // 没有汇率和实扣的输入项
    expect(screen.queryByLabelText("汇率")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("实际扣款金额")).not.toBeInTheDocument();
    // 表单下方显示按自动汇率折算的本位币金额
    expect(await screen.findByText("折算金额 720.00")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeEnabled();
  });

  it("折算的汇率取不到：显示提示、保存禁用（WEB-U57、需求第 26 条）", async () => {
    stubRates([["2026-12-29", "USD", "CNY", "NONE"]]);
    const user = userEvent.setup();
    renderForm(
      theForm({ accounts: theFxAccounts(), defaults: theFxDefaults() }),
      { enabledCurrencies: ["CNY", "USD"] },
    );
    await waitCurrenciesLoaded();

    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "100");

    expect(
      await screen.findByText("取不到这一天的自动汇率，可以手动填写或稍后重试"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeDisabled();
  });
});
