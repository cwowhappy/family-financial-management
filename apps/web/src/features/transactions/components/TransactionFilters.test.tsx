import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { anAccount } from "@/features/accounts/test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { aCategory } from "../test-fixtures";
import { readSearch } from "../search-params";
import { TransactionFilters } from "./TransactionFilters";

// 筛选栏点“查询”“重置”要用 useRouter：换成替身，去了哪里看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh: vi.fn() }),
}));

const CATEGORY_FOOD_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70";
const CATEGORY_PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c76";
const ACCOUNT_CASH_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50";
const ACCOUNT_SAVINGS_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c51";

/** WEB-U23 的分类：餐饮（正常）、宠物（已隐藏）。 */
function theCategories() {
  return [
    aCategory({ id: CATEGORY_FOOD_ID, name: "餐饮" }),
    aCategory({
      id: CATEGORY_PET_ID,
      name: "宠物",
      sortOrder: 1,
      status: "HIDDEN",
    }),
  ];
}

/** WEB-U23 的账户：现金（正常）、储蓄卡（已归档）。 */
function theAccounts() {
  return [
    anAccount({ id: ACCOUNT_CASH_ID, name: "现金" }),
    anAccount({ id: ACCOUNT_SAVINGS_ID, name: "储蓄卡", status: "ARCHIVED" }),
  ];
}

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderFilters(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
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

describe("流水筛选栏（WEB-U21）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("地址栏不带条件进来：日期范围显示本月 2027-01-01 到 2027-01-31（跨年那一刻），七项都在（WEB-U21）", () => {
    // “今天”按用例表固定在 2026-12-31T16:30:00Z——上海已是 2027-01-01
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    expect(screen.getByLabelText("开始日期")).toHaveValue("2027-01-01");
    expect(screen.getByLabelText("结束日期")).toHaveValue("2027-01-31");
    // 关键词、日期、类型、金额、分类、账户、本金往来七项都在（日期含“全部”开关）
    for (const label of [
      "关键词",
      "全部日期",
      "开始日期",
      "结束日期",
      "交易类型",
      "最小金额",
      "最大金额",
      "分类",
      "资金账户",
      "本金往来",
    ]) {
      expect(screen.getByLabelText(label)).toBeInTheDocument();
    }
  });

  it("填关键词“午饭”、选类型“支出”，点“查询”：地址带上条件、没有 page、日期补本月（WEB-U21）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.type(screen.getByLabelText("关键词"), "午饭");
    await user.click(screen.getByRole("combobox", { name: "交易类型" }));
    await user.click(await screen.findByRole("option", { name: "支出" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭&type=EXPENSE&from=2027-01-01&to=2027-01-31",
    );
  });

  it("点“重置”：地址是 /transactions（日期回到本月由页面按默认条件重新渲染，页面测试核）(WEB-U21)", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.click(screen.getByRole("button", { name: "重置" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions");
  });

  it("勾“全部日期”后日期输入禁用，点“查询”：地址写 range=all、不带日期", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.click(screen.getByLabelText("全部日期"));
    expect(screen.getByLabelText("开始日期")).toBeDisabled();
    expect(screen.getByLabelText("结束日期")).toBeDisabled();
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions?range=all");
  });
});

describe("流水筛选栏（WEB-U22）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("最小填 300、最大填 60，点“查询”：提示“最小金额不能大于最大金额”，不跳转（WEB-U22）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.type(screen.getByLabelText("最小金额"), "300");
    await user.type(screen.getByLabelText("最大金额"), "60");
    await user.click(screen.getByRole("button", { name: "查询" }));

    await waitFor(() =>
      expect(fieldMessages("最大金额")).toEqual(["最小金额不能大于最大金额"]),
    );
    expect(push).not.toHaveBeenCalled();
  });

  it("最小金额不是数字时只报格式的问题，不比大小也不跳转", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.type(screen.getByLabelText("最小金额"), "abc");
    await user.type(screen.getByLabelText("最大金额"), "1");
    await user.click(screen.getByRole("button", { name: "查询" }));

    await waitFor(() =>
      expect(fieldMessages("最小金额")).toEqual([
        "金额要是数字，整数最多 15 位、小数最多两位",
      ]),
    );
    expect(fieldMessages("最大金额")).toEqual([]);
    expect(push).not.toHaveBeenCalled();
  });
});

describe("流水筛选栏（WEB-U23）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("分类选项里正常的在前、已隐藏的排在后面并注明“已隐藏”（WEB-U23）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={theCategories()}
        accounts={[]}
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "宠物（已隐藏）",
    ]);
  });

  it("账户选项里已归档的注明“已归档”（WEB-U23）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={theAccounts()}
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "资金账户" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "现金",
      "储蓄卡（已归档）",
    ]);
  });

  it("分类的三级选项按层级缩进，选中的原样带回地址", async () => {
    const user = userEvent.setup();
    const categories = [
      aCategory({ id: CATEGORY_FOOD_ID, name: "餐饮" }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
        name: "早餐",
        parentId: CATEGORY_FOOD_ID,
      }),
    ];
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={categories}
        accounts={[]}
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "　早餐",
    ]);
    // 选项的可及名称会去掉首尾的空白，缩进的空格进不去：按列表里的元素点
    await user.click(options[1]);
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push.mock.calls[0][0]).toBe(
      `/transactions?from=2027-01-01&to=2027-01-31&category=0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74`,
    );
  });
});
