import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aFamilyLedger, aLedger } from "@/features/app-shell/test-fixtures";
import { aCurrencyList } from "@/features/currency/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type { LedgerResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { updateLedgerSettings } from "../api";
import { LedgerSettingsForm } from "./LedgerSettingsForm";

// 保存成功后的刷新换成替身：成功刷新、失败不刷新，看替身被调的情况
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ updateLedgerSettings: vi.fn() }));

/** 币种清单（夹具三种：人民币、美元、日元——欧元故意不在清单里）。 */
const CURRENCIES = aCurrencyList().items;

/** 测试用的渲染包装：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮
    自动加的空格；表单不调 useCurrencies，不需要 QueryClientProvider（和账户
    表单的包装差这一层）。 */
function wrap(ui: ReactElement, ledger: LedgerResponse): ReactElement {
  return (
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={ledger}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>
  );
}

function renderForm(
  ui: ReactElement,
  ledger: LedgerResponse = aLedger(),
): ReturnType<typeof render> {
  return render(wrap(ui, ledger));
}

/** 打开“启用的币种”多选并选中/取消一项（多选的选项点了即生效）。 */
async function toggleOption(
  user: ReturnType<typeof userEvent.setup>,
  option: string,
) {
  await user.click(screen.getByRole("combobox", { name: "启用的币种" }));
  await user.click(await screen.findByRole("option", { name: option }));
}

describe("账本设置表单（WEB-U48、WEB-U49、WEB-U50、WEB-U51、WEB-U52）", () => {
  beforeEach(() => {
    vi.mocked(updateLedgerSettings).mockReset();
    refresh.mockClear();
  });

  it("个人账本：类型和名称是只读文本，本位币只显示，没有改名称、图标、类型、本位币的控件，启用的币种预选（WEB-U48）", () => {
    renderForm(
      <LedgerSettingsForm ledger={aLedger()} currencies={CURRENCIES} />,
    );

    expect(screen.getByText("个人账本")).toBeInTheDocument();
    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
    // 多选的预选是已启用的清单；没启用的不在选中项里
    expect(screen.getByText("人民币 CNY")).toBeInTheDocument();
    expect(screen.queryByText("美元 USD")).not.toBeInTheDocument();
    // 页面上只有“启用的币种”这一个下拉；没有名称、图标、类型、本位币的输入控件
    expect(screen.getAllByRole("combobox")).toHaveLength(1);
    expect(
      screen.queryByRole("combobox", { name: "本位币" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("combobox", { name: "类型" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("combobox", { name: "图标" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
  });

  it("家庭账本管理员：类型“家庭账本”、名称旁注“随家庭名称”，有保存按钮（WEB-U49）", () => {
    renderForm(
      <LedgerSettingsForm
        ledger={aFamilyLedger()}
        currencies={CURRENCIES}
        role="ADMIN"
      />,
    );

    expect(screen.getByText("家庭账本")).toBeInTheDocument();
    expect(screen.getByText("张家")).toBeInTheDocument();
    expect(screen.getByText("随家庭名称")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
    // 本位币和启用的币种照显示，多选可以改（用例原文）
    expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "启用的币种" })).toBeEnabled();
  });

  it("选项是清单的全量，勾上两个币种保存：接口被调一次、正文是勾选的集合，成功后刷新（WEB-U50）", async () => {
    const user = userEvent.setup();
    const ledger = aLedger({ enabledCurrencies: ["CNY"] });
    vi.mocked(updateLedgerSettings).mockResolvedValue(
      aLedger({ enabledCurrencies: ["CNY", "USD", "JPY"] }),
    );
    renderForm(<LedgerSettingsForm ledger={ledger} currencies={CURRENCIES} />);

    await user.click(screen.getByRole("combobox", { name: "启用的币种" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "人民币 CNY",
      "美元 USD",
      "日元 JPY",
    ]);
    await user.click(screen.getByRole("option", { name: "美元 USD" }));
    await user.click(screen.getByRole("option", { name: "日元 JPY" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(updateLedgerSettings).toHaveBeenCalledTimes(1);
    const [calledLedgerId, body] =
      vi.mocked(updateLedgerSettings).mock.calls[0];
    expect(calledLedgerId).toBe(ledger.id);
    // 整体替换：正文是勾选后的集合（不钉数组次序）
    expect([...body.enabledCurrencies].sort()).toEqual(["CNY", "JPY", "USD"]);
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(await screen.findByText("已保存")).toBeInTheDocument();
  });

  it("取消勾选本位币再保存：被前端的校验拦下，接口不被调（WEB-U50）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateLedgerSettings).mockResolvedValue(aLedger());
    renderForm(
      <LedgerSettingsForm
        ledger={aLedger({ enabledCurrencies: ["CNY", "USD"] })}
        currencies={CURRENCIES}
      />,
    );

    await toggleOption(user, "人民币 CNY");
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("本位币不能停用")).toBeInTheDocument();
    expect(updateLedgerSettings).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("把勾选全部清空再保存：只报“至少要有一个”，不叠“本位币不能停用”，接口不被调（WEB-U50）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateLedgerSettings).mockResolvedValue(aLedger());
    renderForm(
      <LedgerSettingsForm
        ledger={aLedger({ enabledCurrencies: ["CNY"] })}
        currencies={CURRENCIES}
      />,
    );

    await toggleOption(user, "人民币 CNY");
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(
      await screen.findByText("启用的币种至少要有一个"),
    ).toBeInTheDocument();
    expect(screen.queryByText("本位币不能停用")).not.toBeInTheDocument();
    expect(updateLedgerSettings).not.toHaveBeenCalled();
  });

  it("停用在用的币种失败：两条明细连成一句显示在表单上方，勾选保持、不刷新（WEB-U51）", async () => {
    const user = userEvent.setup();
    const ledger = aFamilyLedger({ enabledCurrencies: ["CNY", "USD", "JPY"] });
    vi.mocked(updateLedgerSettings).mockRejectedValue(
      new ApiError("SET_CURRENCY_IN_USE", "有账户在用的币种不能停用", {
        details: [
          {
            field: "enabledCurrencies",
            code: "IN_USE",
            message: "USD 被这些账户在用：美元现金",
          },
          {
            field: "enabledCurrencies",
            code: "IN_USE",
            message: "EUR 被这些账户在用：欧元卡、欧元现金",
          },
        ],
      }),
    );
    renderForm(
      <LedgerSettingsForm
        ledger={ledger}
        currencies={CURRENCIES}
        role="ADMIN"
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "启用的币种" }));
    await user.click(await screen.findByRole("option", { name: "美元 USD" }));
    await user.click(await screen.findByRole("option", { name: "日元 JPY" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "保存" }));

    // SET_CURRENCY_IN_USE 的明细是在用的每个币种一条、field 相同，两句都要在，
    // 用“；”连成一句（fieldErrorsOf 会互相覆盖，不能用它）
    expect(
      await screen.findByText(
        "USD 被这些账户在用：美元现金；EUR 被这些账户在用：欧元卡、欧元现金",
      ),
    ).toBeInTheDocument();
    // 勾选保持取消后的值：人民币还在，美元、日元不在（看多选框自己显示的
    // 选中项；下拉的浮层还挂在文档里，选项的名称不能拿来数）
    await waitFor(() => {
      const selectRoot = screen
        .getByRole("combobox", { name: "启用的币种" })
        .closest(".ant-select");
      expect(selectRoot?.textContent).toBe("人民币 CNY");
    });
    expect(updateLedgerSettings).toHaveBeenCalledTimes(1);
    const [, body] = vi.mocked(updateLedgerSettings).mock.calls[0];
    expect(body.enabledCurrencies).toEqual(["CNY"]);
    expect(refresh).not.toHaveBeenCalled();
  });

  it("保存失败没有明细：表单上方显示接口的说明（WEB-U51）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateLedgerSettings).mockRejectedValue(
      new ApiError("SET_CURRENCY_NOT_FOUND", "启用了字典里没有的币种"),
    );
    renderForm(
      <LedgerSettingsForm ledger={aLedger()} currencies={CURRENCIES} />,
    );

    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(
      await screen.findByText("启用了字典里没有的币种"),
    ).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("家庭账本成员和只读角色：多选禁用、没有保存按钮（WEB-U52）", () => {
    for (const role of ["MEMBER", "READ_ONLY"] as const) {
      const { unmount } = renderForm(
        <LedgerSettingsForm
          ledger={aFamilyLedger()}
          currencies={CURRENCIES}
          role={role}
        />,
      );

      expect(screen.getByText("家庭账本")).toBeInTheDocument();
      // 名称、本位币照显示（成员能看到设置），只是不能改
      expect(screen.getByText("张家")).toBeInTheDocument();
      expect(screen.getByText("人民币（CNY）")).toBeInTheDocument();
      expect(
        screen.getByRole("combobox", { name: "启用的币种" }),
      ).toBeDisabled();
      expect(
        screen.queryByRole("button", { name: "保存" }),
      ).not.toBeInTheDocument();
      unmount();
    }
  });

  it("提交中再触发一次提交事件：接口只被调一次，成功后照旧刷新（WEB-U19 的做法）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (value: LedgerResponse) => void;
    vi.mocked(updateLedgerSettings).mockImplementation(
      () =>
        new Promise<LedgerResponse>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderForm(
      <LedgerSettingsForm ledger={aLedger()} currencies={CURRENCIES} />,
    );

    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(updateLedgerSettings).toHaveBeenCalledTimes(1));
    // 提交函数还没有返回时再触发一次提交：把 submit 事件直接派发到表单上
    //（这一刻按钮已禁用，不经过按钮）——函数上的护栏要挡的正是这条路
    const formElement = view.container.querySelector("form");
    expect(formElement).not.toBeNull();
    fireEvent.submit(formElement as HTMLFormElement);
    // 校验是异步的：等一个宏任务，让第二次提交的校验和 onFinish 跑完
    await act(async () => {
      await new Promise((resolve) => {
        setTimeout(resolve, 0);
      });
    });
    expect(updateLedgerSettings).toHaveBeenCalledTimes(1);

    resolveSubmit(aLedger({ enabledCurrencies: ["CNY"] }));
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("账本属性带新的启用清单重渲染：多选的预选跟着换（Form 的 key 钉住）", () => {
    const currencies = CURRENCIES;
    const before = aLedger({ enabledCurrencies: ["CNY"] });
    const after = aLedger({ enabledCurrencies: ["CNY", "USD"] });
    const { rerender } = renderForm(
      <LedgerSettingsForm ledger={before} currencies={currencies} />,
      before,
    );
    expect(screen.getByText("人民币 CNY")).toBeInTheDocument();
    expect(screen.queryByText("美元 USD")).not.toBeInTheDocument();

    rerender(
      wrap(
        <LedgerSettingsForm ledger={after} currencies={currencies} />,
        after,
      ),
    );

    // Form 只在挂载时读 initialValues：key 挂上账本标识和启用清单，重挂载后
    // 预选换成新的清单
    expect(screen.getByText("人民币 CNY")).toBeInTheDocument();
    expect(screen.getByText("美元 USD")).toBeInTheDocument();
  });
});
