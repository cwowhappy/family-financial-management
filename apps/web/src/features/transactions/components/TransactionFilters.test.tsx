import type { ReactElement } from "react";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { anAccount } from "@/features/accounts/test-fixtures";
import { aMemberProfile } from "@/features/family/test-fixtures";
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
/** F-004 WEB-U40 的成员档案：张三、李四（正常），老张、老王（已归档）。 */
const PROFILE_ZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c90";
const PROFILE_LI_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91";
const PROFILE_LAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c93";
const PROFILE_LAOWANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c94";

/** 渲染筛选栏并拿到渲染结果（结构性的断言要看容器）。 */
function renderBareFilters() {
  return renderFilters(
    <TransactionFilters
      search={readSearch({}, "2027-01-01")}
      categories={[]}
      accounts={[]}
    />,
  );
}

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

/**
 * 清空一个日期控件：点控件里的清空按钮（`allowClear` 的图标，可访问名来自
 * picker 缺省 locale 的 "Clear"——测试的 ConfigProvider 没配 locale 才是
 * 这个名字，配了要跟着改；按角色取，不贴 antd 的内部结构）。按钮在控件被
 * 聚焦/打开时才放开指针事件（样式上鼠标移入才可见），所以先点一下控件的
 * 输入框再点它。
 */
async function clearDatePicker(user: UserEvent, label: string): Promise<void> {
  await user.click(screen.getByLabelText(label));
  const item = screen.getByLabelText(label).closest(".ant-form-item");
  await user.click(
    within(item as HTMLElement).getByRole("button", { name: "Clear" }),
  );
}

/**
 * 选一个日期：点开控件的面板，点面板里带这个日期 title 的单元格。jsdom 里
 * CSS 动画不会结束：上一块面板还挂在 DOM 里（带着 ant-slide-up-leave 的
 * 动画类），所以按“不在离开动画里”限定到刚打开的那块面板。
 */
async function selectDate(
  user: UserEvent,
  label: string,
  date: string,
): Promise<void> {
  await user.click(screen.getByLabelText(label));
  const cell = (await screen.findAllByTitle(date)).find(
    (el) =>
      !el
        .closest(".ant-picker-dropdown")
        ?.classList.contains("ant-slide-up-leave"),
  );
  await user.click(cell as HTMLElement);
}

describe("流水筛选栏（WEB-U21）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("地址栏不带条件进来：日期范围显示本月 2027-01-01 到 2027-01-31（跨年那一刻），七项都在（WEB-U21；含 F-004 WEB-U35：没有成员档案时没有“成员”）", () => {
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
    // 没有 memberProfiles 属性（个人账本）时没有“成员”这一项（F-004 WEB-U35）
    expect(screen.queryByLabelText("成员")).not.toBeInTheDocument();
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

  it("两个日期都清空、没勾“全部日期”，点“查询”：视同勾了——把勾打上，地址是 /transactions?range=all（F3-U03）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await clearDatePicker(user, "开始日期");
    await clearDatePicker(user, "结束日期");
    await user.click(screen.getByRole("button", { name: "查询" }));

    // 不再变回本月：地址写 range=all，不带 from、to（没有别的条件时就是它）
    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions?range=all");
    // 提交时把“全部日期”的勾打上（表单状态）
    expect(screen.getByLabelText("全部日期")).toBeChecked();
  });

  it("两个日期都清空、还有别的条件时：地址是关键词和 range=all 的组合，没有 from、to（F3-U03）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.type(screen.getByLabelText("关键词"), "午饭");
    await clearDatePicker(user, "开始日期");
    await clearDatePicker(user, "结束日期");
    await user.click(screen.getByRole("button", { name: "查询" }));

    // 用例预期格里的组合形态（顺序也钉住：q 在 range=all 之前）
    expect(push).toHaveBeenCalledTimes(1);
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭&range=all",
    );
    expect(screen.getByLabelText("全部日期")).toBeChecked();
  });

  it("只清了一个日期、没勾“全部日期”：不带清空的那个照常提交，不视同全部日期", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    await clearDatePicker(user, "结束日期");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions?from=2027-01-01");
    expect(screen.getByLabelText("全部日期")).not.toBeChecked();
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

describe("流水筛选栏的布局（评审 A）", () => {
  it("字段横排成栅格：表单顶层是一行 antd Row、八个格子，“查询”“重置”靠右（评审 A）", () => {
    const { container } = renderBareFilters();

    const form = container.querySelector("form");
    expect(form).not.toBeNull();
    // 顶层是一行栅格：关键词、日期（含“全部日期”）、类型、金额、分类、账户、
    // 本金往来、按钮八个格子，桌面上三行、窄屏自动换行
    const grid = form?.querySelector(":scope > .ant-row");
    expect(grid).not.toBeNull();
    expect(grid?.querySelectorAll(":scope > .ant-col")).toHaveLength(8);
    // “查询”“重置”在最后一行的末尾靠右
    const buttons = screen
      .getByRole("button", { name: "查询" })
      .closest(".ant-flex");
    expect(buttons).toHaveStyle({ justifyContent: "flex-end" });
  });
});

describe("流水筛选栏的日期控件（WEB-U78，决策 16）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("带着 from=2027-01-10&to=2027-01-20 进来两个控件显示那两天（WEB-U78 ①）", () => {
    renderFilters(
      <TransactionFilters
        search={readSearch(
          { from: "2027-01-10", to: "2027-01-20" },
          "2027-01-01",
        )}
        categories={[]}
        accounts={[]}
      />,
    );

    expect(screen.getByLabelText("开始日期")).toHaveValue("2027-01-10");
    expect(screen.getByLabelText("结束日期")).toHaveValue("2027-01-20");
  });

  it("选日期后点“查询”：地址带新的 from、to（YYYY-MM-DD），没有 range、page（WEB-U78 ②）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch(
          { from: "2027-01-10", to: "2027-01-20" },
          "2027-01-01",
        )}
        categories={[]}
        accounts={[]}
      />,
    );

    // jsdom 里稳定的选法：点开控件的面板，点面板里的日期单元格
    await selectDate(user, "开始日期", "2027-01-15");
    await selectDate(user, "结束日期", "2027-01-25");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith(
      "/transactions?from=2027-01-15&to=2027-01-25",
    );
  });

  it("两个控件都清空、没勾“全部日期”，点“查询”：地址写 range=all、勾打上（WEB-U78 ③的 F3-U03 逻辑）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch(
          { from: "2027-01-10", to: "2027-01-20" },
          "2027-01-01",
        )}
        categories={[]}
        accounts={[]}
      />,
    );

    await clearDatePicker(user, "开始日期");
    await clearDatePicker(user, "结束日期");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions?range=all");
    expect(screen.getByLabelText("全部日期")).toBeChecked();
  });

  it("勾“全部日期”后两个控件禁用（WEB-U78 ④）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch(
          { from: "2027-01-10", to: "2027-01-20" },
          "2027-01-01",
        )}
        categories={[]}
        accounts={[]}
      />,
    );

    await user.click(screen.getByLabelText("全部日期"));

    expect(screen.getByLabelText("开始日期")).toBeDisabled();
    expect(screen.getByLabelText("结束日期")).toBeDisabled();
  });

  it("带着 from=abc 进来控件显示为空，提交按没选（解析不出按空处理）（WEB-U78 ⑤）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({ from: "abc" }, "2027-01-01")}
        categories={[]}
        accounts={[]}
      />,
    );

    expect(screen.getByLabelText("开始日期")).toHaveValue("");
    expect(screen.getByLabelText("结束日期")).toHaveValue("");

    // 提交按没选：两个控件都空、没勾“全部日期”，视同勾了（F3-U03）；
    // 地址栏参数照 readSearch 的现有读法由服务端处理，前端不新增格式校验
    await user.click(screen.getByRole("button", { name: "查询" }));
    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions?range=all");
  });
});

describe("流水筛选栏提交前的防御（评审 F）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("关键词带首尾空白时提交的地址里是去掉空白的值；只有空白时地址里没有 q", async () => {
    const user = userEvent.setup();
    renderBareFilters();

    await user.type(screen.getByLabelText("关键词"), "  午饭  ");
    await user.click(screen.getByRole("button", { name: "查询" }));
    await waitFor(() => expect(push).toHaveBeenCalledTimes(1));
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭&from=2027-01-01&to=2027-01-31",
    );

    push.mockClear();
    await user.clear(screen.getByLabelText("关键词"));
    await user.type(screen.getByLabelText("关键词"), "   ");
    await user.click(screen.getByRole("button", { name: "查询" }));
    await waitFor(() => expect(push).toHaveBeenCalledTimes(1));
    // 关键词只剩空白等于没填：地址里没有 q（第一次提交过的日期还在表单里，
    // 由用户确认过、照常带上）
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?from=2027-01-01&to=2027-01-31",
    );
  });
});

describe("流水筛选栏的初始值（评审 G）", () => {
  it("地址栏带的类型、金额、分类、账户、本金往来回填进筛选栏（WEB-U21 的初始值）", () => {
    renderFilters(
      <TransactionFilters
        search={readSearch(
          {
            type: "EXPENSE",
            min: "10",
            max: "99",
            category: CATEGORY_FOOD_ID,
            accountId: ACCOUNT_CASH_ID,
            principal: "false",
          },
          "2027-01-01",
        )}
        categories={theCategories()}
        accounts={theAccounts()}
      />,
    );

    // 类型回填支出（多选的选中项）
    expect(screen.getByText("支出")).toBeInTheDocument();
    // 金额区间回填
    expect(screen.getByLabelText("最小金额")).toHaveValue("10");
    expect(screen.getByLabelText("最大金额")).toHaveValue("99");
    // 分类、账户按名称显示选中项
    expect(screen.getByText("餐饮")).toBeInTheDocument();
    expect(screen.getByText("现金")).toBeInTheDocument();
    // 本金往来回填“否”
    expect(screen.getByText("否")).toBeInTheDocument();
  });

  it("地址栏的 member 条件回填进成员多选（F-004 WEB-U40 的初始值）", () => {
    renderFilters(
      <TransactionFilters
        search={readSearch(
          { from: "2027-01-01", to: "2027-01-31", member: PROFILE_ZHANG_ID },
          "2027-01-01",
        )}
        categories={[]}
        accounts={[]}
        memberProfiles={[
          aMemberProfile({ id: PROFILE_ZHANG_ID, name: "张三" }),
          aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
        ]}
      />,
    );

    expect(screen.getByLabelText("成员")).toBeInTheDocument();
    // 选中的成员按名称显示（下拉关着，只有选中项的标签）
    expect(screen.getByText("张三")).toBeInTheDocument();
  });
});

/**
 * F-004 的成员筛选（设计 4.7、WEB-U40）：流水页在家庭账本下取了成员档案
 * （带已归档的）交给筛选栏（`memberProfiles` 属性）。
 */
describe("流水筛选栏的成员多选（F-004 WEB-U40）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  /**
   * WEB-U40 的档案：接口按创建时间给的顺序（老张、老王、张三、李四），老张、
   * 老王已归档。两个已归档的按拼音是 老王 在 老张 前，和接口给的顺序相反，
   * 能分出“已归档的一组排没排”。
   */
  function theMemberProfiles() {
    return [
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
      aMemberProfile({ id: PROFILE_ZHANG_ID, name: "张三" }),
      aMemberProfile({ id: PROFILE_LI_ID, name: "李四" }),
    ];
  }

  it("有成员档案时“资金账户”之后显示成员多选；选项正常的在前、已归档的在后注明，两组各自按拼音排（WEB-U40）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
        memberProfiles={theMemberProfiles()}
      />,
    );

    // “成员”在“资金账户”之后（表单项的次序，按 label 元素的先后）
    const labelTexts = [
      ...screen
        .getByLabelText("成员")
        .closest("form")!
        .querySelectorAll("label"),
    ].map((label) => label.textContent);
    expect(labelTexts.indexOf("成员")).toBe(labelTexts.indexOf("资金账户") + 1);

    await user.click(screen.getByRole("combobox", { name: "成员" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "李四",
      "张三",
      "老王（已归档）",
      "老张（已归档）",
    ]);
  });

  it("选张三和李四点“查询”：地址 from、to、member 可重复，没有 page（WEB-U40）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({}, "2027-01-01")}
        categories={[]}
        accounts={[]}
        memberProfiles={theMemberProfiles()}
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "成员" }));
    await user.click(await screen.findByRole("option", { name: "张三" }));
    await user.click(await screen.findByRole("option", { name: "李四" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "查询" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      `/transactions?from=2027-01-01&to=2027-01-31&member=${PROFILE_ZHANG_ID}&member=${PROFILE_LI_ID}`,
    );
  });

  it("选了成员点“重置”：地址回 /transactions（成员条件也清掉）", async () => {
    const user = userEvent.setup();
    renderFilters(
      <TransactionFilters
        search={readSearch({ member: PROFILE_ZHANG_ID }, "2027-01-01")}
        categories={[]}
        accounts={[]}
        memberProfiles={theMemberProfiles()}
      />,
    );

    await user.click(screen.getByRole("button", { name: "重置" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions");
  });
});
