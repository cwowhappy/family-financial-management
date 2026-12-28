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
import { ConfigProvider } from "antd";
import { anAccount } from "@/features/accounts/test-fixtures";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { ApiError } from "@/lib/api-client";
import type {
  LedgerResponse,
  TransactionDefaultsResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { recordTransaction } from "../api";
import { aTransaction } from "../test-fixtures";
import { TransferForm } from "./TransferForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ recordTransaction: vi.fn() }));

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

/** 测试用的渲染：表单要读当前账本的上下文，照账户表单的测试包一层。 */
function renderForm(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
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

/** 打开一个下拉并选中那一项。 */
async function chooseOption(user: UserEvent, label: string, option: string) {
  await user.click(screen.getByRole("combobox", { name: label }));
  await user.click(await screen.findByRole("option", { name: option }));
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
