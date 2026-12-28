import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aMemberProfile } from "@/features/family/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type { LedgerResponse, TransactionResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { deleteTransaction, updateTransaction } from "../api";
import { aCategory, aTransaction } from "../test-fixtures";
import { TransactionDetail } from "./TransactionDetail";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  updateTransaction: vi.fn(),
  deleteTransaction: vi.fn(),
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const TXN_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60";
const ACCOUNT_A_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_B_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";
const ACCOUNT_ARCHIVED_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c55";
const CATEGORY_DINING_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70";
const CATEGORY_BREAKFAST_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";
const CATEGORY_SOYMILK_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75";
const CATEGORY_HIDDEN_COFFEE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c78";
/** F-004 WEB-U36 的成员档案：张三、李四、小张（正常），老张、老王（已归档）。 */
const PROFILE_ZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c90";
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";
const PROFILE_XIAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c92";
const PROFILE_LAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c93";
const PROFILE_LAOWANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c94";

/** 造一个启用了人民币的账本。 */
function aLedger(): LedgerResponse {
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
  };
}

/** 正常现金账户的选项（页面从 GET /accounts 取来交给表单的）。 */
function cashAccounts() {
  return [
    anAccount({ id: ACCOUNT_A_ID, name: "A" }),
    anAccount({ id: ACCOUNT_B_ID, name: "B" }),
  ];
}

/** 支出分类的选项。 */
function expenseCategories() {
  return [aCategory({ id: CATEGORY_DINING_ID, name: "餐饮", type: "EXPENSE" })];
}

/**
 * WEB-U20 的选项：餐饮 → 早餐 → 豆浆 三级。编辑页取分类的选项还是
 * GET /categories（只有状态正常的），所以已隐藏的分类不在里面。
 */
function threeLevelCategories() {
  return [
    aCategory({ id: CATEGORY_DINING_ID, name: "餐饮", type: "EXPENSE" }),
    aCategory({
      id: CATEGORY_BREAKFAST_ID,
      name: "早餐",
      type: "EXPENSE",
      parentId: CATEGORY_DINING_ID,
    }),
    aCategory({
      id: CATEGORY_SOYMILK_ID,
      name: "豆浆",
      type: "EXPENSE",
      parentId: CATEGORY_BREAKFAST_ID,
    }),
  ];
}

/** 测试用的渲染：表单要读当前账本的上下文，照账户表单的测试包一层。 */
function renderDetail(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

/** 改金额并保存（其它字段保持这一笔的原值）。 */
async function changeAmountAndSave(user: UserEvent, amount: string) {
  await user.clear(screen.getByLabelText("金额"));
  await user.type(screen.getByLabelText("金额"), amount);
  await user.click(screen.getByRole("button", { name: "保存" }));
}

describe("流水详情（WEB-U12、WEB-U19）", () => {
  beforeEach(() => {
    vi.mocked(updateTransaction).mockReset();
    vi.mocked(deleteTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("类型的控件是禁用的，上面是这一笔的字段（WEB-U12）", () => {
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({
          id: TXN_ID,
          note: "午饭",
        })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    expect(screen.getByRole("combobox", { name: "类型" })).toBeDisabled();
    // 详情的字段：日期、类型、分类、账户、金额（支出按负数显示）、备注
    const detail = within(
      screen.getByText("流水详情").closest(".ant-card") as HTMLElement,
    );
    expect(detail.getByText("2026-12-20")).toBeInTheDocument();
    expect(detail.getByText("支出")).toBeInTheDocument();
    expect(detail.getByText("餐饮")).toBeInTheDocument();
    expect(detail.getByText("-12.50")).toBeInTheDocument();
    expect(detail.getByText("午饭")).toBeInTheDocument();
    // 编辑表单里是这一笔的原值（金额的预填经 plainAmount 规范写法，
    // "12.50" 的末尾 0 被去掉，数值不变）
    expect(screen.getByLabelText("金额")).toHaveValue("12.5");
    expect(screen.getByLabelText("交易日期")).toHaveValue("2026-12-20");
    expect(screen.getByLabelText("备注")).toHaveValue("午饭");
  });

  it("接口读出的金额带着列的小数位时，预填成表单能接受的写法（12.5000 显示成 12.5）", () => {
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID, amount: "12.5000" })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    expect(screen.getByLabelText("金额")).toHaveValue("12.5");
  });

  it("不改金额只改备注也能保存：替身收到的金额是预填的写法，没有被自己的校验拦下", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID, amount: "12.5000" })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await user.type(screen.getByLabelText("备注"), "改过备注");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect(body.amount).toBe("12.5");
    expect(body.note).toBe("改过备注");
    // 金额的输入框下没有“小数最多两位”之类的校验错误
    const amountItem = screen.getByLabelText("金额").closest(".ant-form-item");
    expect(
      amountItem?.querySelector(".ant-form-item-explain-error"),
    ).toBeNull();
  });

  it("改金额提交：正文的类型和原来一样，金额原样是字符串，成功后回到列表并刷新（WEB-U12）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID, note: "午饭" })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await changeAmountAndSave(user, "15");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect(body.type).toBe("EXPENSE");
    expect(body.amount).toBe("15");
    expect(body.accountId).toBe(ACCOUNT_A_ID);
    expect(body.categoryId).toBe(CATEGORY_DINING_ID);
    expect(body.transactionDate).toBe("2026-12-20");
    expect(body.note).toBe("午饭");
    expect(push).toHaveBeenCalledWith("/transactions");
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(deleteTransaction).not.toHaveBeenCalled();
  });

  it("这一笔的账户已归档时，下拉里保留它为选中的选项，只改金额也能提交，正文里的账户还是原来那个（需求第 40 条）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    const archived = aTransaction({
      id: TXN_ID,
      amount: "30",
      accountId: ACCOUNT_ARCHIVED_ID,
      accountName: "旧账户",
      transactionDate: "2026-12-01",
    });
    // 已归档的账户不在正常的选项里（GET /accounts 默认不返回它）
    renderDetail(
      <TransactionDetail
        transaction={archived}
        accounts={[anAccount({ id: ACCOUNT_A_ID, name: "A" })]}
        categories={expenseCategories()}
      />,
    );

    // 当前值没有被清掉，作为选项保留并注明已归档
    expect(screen.getByText("旧账户（已归档）")).toBeInTheDocument();
    await changeAmountAndSave(user, "40");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect(body.amount).toBe("40");
    expect(body.accountId).toBe(ACCOUNT_ARCHIVED_ID);
  });

  it("这一笔的分类已隐藏时，选项里保留它并注明已隐藏、其余是状态正常的三级选项；提交时原样带回（WEB-U20、需求第 40 条）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    const hiddenCoffee = aTransaction({
      id: TXN_ID,
      amount: "30",
      categoryId: CATEGORY_HIDDEN_COFFEE_ID,
      categoryName: "咖啡",
    });
    renderDetail(
      <TransactionDetail
        transaction={hiddenCoffee}
        accounts={cashAccounts()}
        categories={threeLevelCategories()}
      />,
    );

    // 当前值没有被清掉，作为选项保留并注明已隐藏
    expect(screen.getByText("咖啡（已隐藏）")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "分类" }));
    // 正常的选项按层级到三级，加上当前值的咖啡（已隐藏）；别的已隐藏分类不在
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "　早餐",
      "　　豆浆",
      "咖啡（已隐藏）",
    ]);

    // 只改金额保存：接口只检查改动过的引用，正文的分类还是 咖啡
    await changeAmountAndSave(user, "40");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect(body.amount).toBe("40");
    expect(body.categoryId).toBe(CATEGORY_HIDDEN_COFFEE_ID);
  });

  it("编辑转账时是转出、转入两个账户，没有分类；提交带 fromAccountId 和 toAccountId", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({
          id: TXN_ID,
          type: "TRANSFER",
          amount: "60",
          accountName: "A",
          categoryId: null,
          categoryName: null,
          toAccountId: ACCOUNT_B_ID,
          toAccountName: "B",
        })}
        accounts={cashAccounts()}
        categories={[]}
      />,
    );

    // 详情的转账字段显示两个账户
    expect(screen.getByText("A → B")).toBeInTheDocument();
    expect(screen.queryByLabelText("分类")).not.toBeInTheDocument();
    expect(screen.getByLabelText("转出账户")).toBeInTheDocument();
    expect(screen.getByLabelText("转入账户")).toBeInTheDocument();
    await changeAmountAndSave(user, "70");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect(body.type).toBe("TRANSFER");
    expect(body.amount).toBe("70");
    expect(body.fromAccountId).toBe(ACCOUNT_A_ID);
    expect(body.toAccountId).toBe(ACCOUNT_B_ID);
    expect(body.categoryId).toBeUndefined();
  });

  it("接口返回的字段级错误落到对应输入框下，没有明细的显示在表单上方（照账户表单的写法）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "请求的参数有误", {
        details: [
          {
            field: "transactionDate",
            code: "AFTER_TODAY",
            message: "交易日期不能晚于今天",
          },
        ],
      }),
    );
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await changeAmountAndSave(user, "15");

    const message = await screen.findByText("交易日期不能晚于今天");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("交易日期"),
    );
    expect(push).not.toHaveBeenCalled();
  });

  it("编辑表单的接口 reject 了不是 ApiError 的错误时，表单上方显示“请求没有成功”，按钮恢复可点（W12）", async () => {
    const user = userEvent.setup();
    let rejectSubmit!: (reason: unknown) => void;
    vi.mocked(updateTransaction).mockImplementation(
      () =>
        new Promise<TransactionResponse>((_resolve, reject) => {
          rejectSubmit = reject;
        }),
    );
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );
    const saveButton = screen.getByRole("button", { name: "保存" });

    await changeAmountAndSave(user, "15");
    await waitFor(() => expect(updateTransaction).toHaveBeenCalled());
    expect(saveButton).toBeDisabled();

    rejectSubmit(new TypeError("Failed to fetch"));
    const message = await screen.findByText("请求没有成功");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(saveButton).toBeEnabled();
    expect(push).not.toHaveBeenCalled();
  });

  it("编辑表单提交中再触发一次提交事件（回车会派发的 submit 事件，这里直接注入）：接口只被调一次，成功后照旧回到列表（WEB-U19）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (value: TransactionResponse) => void;
    vi.mocked(updateTransaction).mockImplementation(
      () =>
        new Promise<TransactionResponse>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await user.clear(screen.getByLabelText("金额"));
    await user.type(screen.getByLabelText("金额"), "15");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("金额"), "{enter}");
    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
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
    expect(updateTransaction).toHaveBeenCalledTimes(1);

    resolveSubmit(aTransaction());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("点“删除”先出现确认，确认后才调删除的接口并回到列表（WEB-U12）", async () => {
    const user = userEvent.setup();
    vi.mocked(deleteTransaction).mockResolvedValue(undefined);
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await user.click(screen.getByRole("button", { name: "删除" }));
    expect(
      await screen.findByText("确定删除这一笔流水吗？"),
    ).toBeInTheDocument();
    expect(deleteTransaction).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "确认删除" }));

    await waitFor(() =>
      expect(deleteTransaction).toHaveBeenCalledWith(LEDGER_ID, TXN_ID),
    );
    expect(push).toHaveBeenCalledWith("/transactions");
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(updateTransaction).not.toHaveBeenCalled();
  });

  it("删除失败时把接口的说明显示在按钮旁边，不跳转", async () => {
    const user = userEvent.setup();
    vi.mocked(deleteTransaction).mockRejectedValue(
      new ApiError("TXN_ACCOUNT_NOT_USABLE", "接口的说明"),
    );
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    await user.click(screen.getByRole("button", { name: "删除" }));
    await user.click(await screen.findByRole("button", { name: "确认删除" }));

    expect(await screen.findByText("接口的说明")).toBeInTheDocument();
    expect(push).not.toHaveBeenCalled();
  });
});

describe("详情之后回到带条件的列表（需求第 43 条，评审 H）", () => {
  beforeEach(() => {
    vi.mocked(updateTransaction).mockReset();
    vi.mocked(deleteTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("保存成功后回到 next 指的列表地址（评审 H）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
        next="/transactions?q=午饭&page=2"
      />,
    );

    await changeAmountAndSave(user, "15");

    await waitFor(() =>
      expect(push).toHaveBeenCalledWith("/transactions?q=午饭&page=2"),
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("删除成功后回到 next 指的列表地址（评审 H）", async () => {
    const user = userEvent.setup();
    vi.mocked(deleteTransaction).mockResolvedValue(undefined);
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
        next="/transactions?q=午饭"
      />,
    );

    await user.click(screen.getByRole("button", { name: "删除" }));
    await user.click(await screen.findByRole("button", { name: "确认删除" }));

    await waitFor(() =>
      expect(push).toHaveBeenCalledWith("/transactions?q=午饭"),
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("next 是站外地址时照 safeNextPath 的口径回退到 /transactions（评审 H）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
        next="https://evil.example.com/list"
      />,
    );

    await changeAmountAndSave(user, "15");

    await waitFor(() => expect(push).toHaveBeenCalledWith("/transactions"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});

/**
 * F-004 的成员档案（设计 4.7、WEB-U36、U37、U38、U39）：详情页在家庭账本下
 * 取了成员档案（带已归档的）交给详情和编辑表单（`memberProfiles` 属性）。
 */
describe("详情和编辑表单的成员（F-004 WEB-U36、U37）", () => {
  beforeEach(() => {
    vi.mocked(updateTransaction).mockReset();
    vi.mocked(deleteTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  /** WEB-U36 的档案：页面带 includeArchived 取来，正常的三份、已归档的两份。 */
  function theMemberProfiles() {
    return [
      aMemberProfile({ id: PROFILE_ZHANG_ID, name: "张三" }),
      aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
      aMemberProfile({ id: PROFILE_XIAOZHANG_ID, name: "小张" }),
      aMemberProfile({
        id: PROFILE_LAOZHANG_ID,
        name: "老张",
        status: "ARCHIVED",
      }),
      aMemberProfile({
        id: PROFILE_LAOWANG_ID,
        name: "老王",
        status: "ARCHIVED",
      }),
    ];
  }

  it("编辑页的成员选项是正常的按拼音排，这一笔自己的已归档档案补在最后并注明，别的已归档的不在；选中的是这一笔的（WEB-U36）", async () => {
    const user = userEvent.setup();
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({
          id: TXN_ID,
          memberProfileId: PROFILE_LAOZHANG_ID,
          memberProfileName: "老张",
        })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
        memberProfiles={theMemberProfiles()}
      />,
    );

    // 选中的是这一笔的档案 老张（已归档）
    expect(screen.getByText("老张（已归档）")).toBeInTheDocument();
    // 选项：正常的 李四、小张、张三 按拼音排，加这一笔自己的 老张（已归档）；
    // 页面取来的另一个已归档的 老王 不在
    await user.click(screen.getByRole("combobox", { name: "成员" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "李四",
      "小张",
      "张三",
      "老张（已归档）",
    ]);
  });

  it("不改成员直接保存：正文里的 memberProfileId 还是这一笔的 老张（WEB-U37）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({
          id: TXN_ID,
          memberProfileId: PROFILE_LAOZHANG_ID,
          memberProfileName: "老张",
          note: "午饭",
        })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
        memberProfiles={theMemberProfiles()}
      />,
    );

    await changeAmountAndSave(user, "40");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    // 整正文比较：没改的成员原样带回，别的键也没有多带（接口对不认识的键是拒）
    expect(vi.mocked(updateTransaction).mock.calls[0][2]).toEqual({
      type: "EXPENSE",
      amount: "40",
      accountId: ACCOUNT_A_ID,
      categoryId: CATEGORY_DINING_ID,
      transactionDate: "2026-12-20",
      note: "午饭",
      memberProfileId: PROFILE_LAOZHANG_ID,
    });
  });

  it("编辑转账时没有“成员”这一项，正文里也没有 memberProfileId 键（WEB-U38：转账的成员由接口定）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateTransaction).mockResolvedValue(aTransaction());
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({
          id: TXN_ID,
          type: "TRANSFER",
          amount: "60",
          accountName: "A",
          categoryId: null,
          categoryName: null,
          toAccountId: ACCOUNT_B_ID,
          toAccountName: "B",
        })}
        accounts={cashAccounts()}
        categories={[]}
        memberProfiles={theMemberProfiles()}
      />,
    );

    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
    await changeAmountAndSave(user, "70");

    await waitFor(() => expect(updateTransaction).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateTransaction).mock.calls[0][2];
    expect("memberProfileId" in body).toBe(false);
  });
});

describe("详情的成员一行（F-004 WEB-U39、WEB-U35）", () => {
  beforeEach(() => {
    vi.mocked(updateTransaction).mockReset();
    vi.mocked(deleteTransaction).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  function renderCard(transaction: TransactionResponse) {
    renderDetail(
      <TransactionDetail
        transaction={transaction}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );
    return within(
      screen.getByText("流水详情").closest(".ant-card") as HTMLElement,
    );
  }

  it("memberProfileName 不为空时在“账户”之后多一行“成员：李四”（WEB-U39）", () => {
    const detail = renderCard(
      aTransaction({
        id: TXN_ID,
        memberProfileId: PROFILE_LI_ID,
        memberProfileName: "李四",
      }),
    );

    expect(detail.getByText("成员")).toBeInTheDocument();
    expect(detail.getByText("李四")).toBeInTheDocument();
    // “成员”一行在“账户”之后（Descriptions 的行按 items 的顺序渲染）
    const labels = detail.getAllByText(
      /^(日期|类型|分类|账户|成员|金额|备注)$/,
    );
    expect(labels.map((label) => label.textContent)).toEqual([
      "日期",
      "类型",
      "分类",
      "账户",
      "成员",
      "金额",
      "备注",
    ]);
  });

  it("memberProfileName 为空（个人账本）时没有“成员”这一行（WEB-U35）", () => {
    const detail = renderCard(aTransaction({ id: TXN_ID }));

    expect(detail.queryByText("成员")).not.toBeInTheDocument();
  });

  it("没有 memberProfiles 属性（个人账本的页面不取档案）时编辑表单没有“成员”这一项（WEB-U35）", () => {
    renderDetail(
      <TransactionDetail
        transaction={aTransaction({ id: TXN_ID })}
        accounts={cashAccounts()}
        categories={expenseCategories()}
      />,
    );

    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
  });
});
