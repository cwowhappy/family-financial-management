import type { ReactElement } from "react";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger } from "@/features/app-shell/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type { CategoryResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createCategory, updateCategory } from "../api";
import { aCategory } from "../test-fixtures";
import { CategoryForm } from "./CategoryForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ createCategory: vi.fn(), updateCategory: vi.fn() }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const SALARY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71";
const DINE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const BREAKFAST_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";
const COFFEE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75";
const SOYMILK_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c76";

/**
 * WEB-U11 的分类：餐饮（一级）→ 早餐（二级）→ 豆浆（三级）；咖啡（一级）；
 * 宠物（已隐藏）；工资收入（收入）。
 */
function theTreeCategories(): CategoryResponse[] {
  return [
    aCategory({
      id: SALARY_ID,
      type: "INCOME",
      name: "工资收入",
      isPreset: true,
    }),
    aCategory({ id: DINE_ID, name: "餐饮", isPreset: true }),
    aCategory({ id: BREAKFAST_ID, name: "早餐", parentId: DINE_ID }),
    aCategory({ id: SOYMILK_ID, name: "豆浆", parentId: BREAKFAST_ID }),
    aCategory({ id: PET_ID, name: "宠物", isPreset: true, status: "HIDDEN" }),
    aCategory({ id: COFFEE_ID, name: "咖啡" }),
  ];
}

/**
 * 父分类已隐藏的下级（隐藏有下级的分类要先处理下级，所以「下级先隐藏、
 * 父分类随后也隐藏」是合法状态）：餐饮、早餐、豆浆 都已隐藏，咖啡正常。
 */
function theCategoriesWithHiddenDine(): CategoryResponse[] {
  return theTreeCategories().map((category) =>
    category.id === DINE_ID ||
    category.id === BREAKFAST_ID ||
    category.id === SOYMILK_ID
      ? { ...category, status: "HIDDEN" }
      : category,
  );
}

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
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

/** 打开父分类的下拉，按出现次序取全部选项的文字。 */
async function openParentOptions(user: UserEvent): Promise<string[]> {
  await user.click(screen.getByRole("combobox", { name: "父分类" }));
  const options = await screen.findAllByRole("option");
  return options.map((option) => option.textContent);
}

/**
 * 点类型切换的按钮：按钮样式的 Radio 的原生 input 有 `pointer-events: none`，
 * 点它外面包着的 label 才算点在控件上（照记一笔表单测试的写法）。
 */
async function chooseType(user: UserEvent, name: string) {
  const label = screen.getByRole("radio", { name }).closest("label");
  expect(label).not.toBeNull();
  await user.click(label as HTMLElement);
}

describe("分类表单（WEB-U10 到 WEB-U16）", () => {
  beforeEach(() => {
    vi.mocked(createCategory).mockReset();
    vi.mocked(updateCategory).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("WEB-U10：新增时类型默认是支出，名称、父分类、图标、本金往来都在，支出下没有被动收入；切到收入后出现被动收入，再切回支出又消失", async () => {
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={[]} />);

    expect(
      (screen.getByRole("radio", { name: "支出" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(screen.getByLabelText("名称")).toBeInTheDocument();
    expect(
      screen.getByRole("combobox", { name: "父分类" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "图标" })).toBeInTheDocument();
    expect(
      screen.getByRole("checkbox", { name: "本金往来" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("checkbox", { name: "被动收入" }),
    ).not.toBeInTheDocument();

    await chooseType(user, "收入");
    expect(
      screen.getByRole("checkbox", { name: "被动收入" }),
    ).toBeInTheDocument();

    await chooseType(user, "支出");
    expect(
      screen.queryByRole("checkbox", { name: "被动收入" }),
    ).not.toBeInTheDocument();
  });

  it("WEB-U10：收入分类勾上被动收入提交，正文带 type INCOME 和 passiveIncome true；保存后回到分类管理", async () => {
    vi.mocked(createCategory).mockResolvedValue(
      aCategory({ id: SALARY_ID, type: "INCOME", name: "理财收益" }),
    );
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={[]} />);

    await user.type(screen.getByLabelText("名称"), "理财收益");
    await chooseType(user, "收入");
    await user.click(screen.getByRole("checkbox", { name: "被动收入" }));
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(createCategory).toHaveBeenCalledTimes(1));
    expect(vi.mocked(createCategory).mock.calls[0][0]).toBe(LEDGER_ID);
    expect(vi.mocked(createCategory).mock.calls[0][1]).toEqual({
      type: "INCOME",
      name: "理财收益",
      passiveIncome: true,
      principalFlow: false,
    });
    expect(push).toHaveBeenCalledWith("/settings/categories");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("WEB-U11：父分类的选项是同类型、状态正常、没到第三级的分类，一级的在前、下级缩进；没有第三级、已隐藏和别的类型的", async () => {
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={theTreeCategories()} />);

    expect(await openParentOptions(user)).toEqual([
      "无",
      "餐饮",
      "咖啡",
      "　早餐",
    ]);
  });

  it("WEB-U11：编辑时父分类的选项里没有自己和自己的下级", async () => {
    const user = userEvent.setup();
    renderForm(
      <CategoryForm
        mode="edit"
        category={aCategory({
          id: BREAKFAST_ID,
          name: "早餐",
          parentId: DINE_ID,
          icon: "coffee",
        })}
        categories={theTreeCategories()}
      />,
    );

    // 编辑 早餐：选项里没有 早餐 自己和它的下级 豆浆
    expect(await openParentOptions(user)).toEqual(["无", "餐饮", "咖啡"]);
  });

  it("WEB-U12：名称留空提交提示请输入名称；输入 11 个字提交提示名称最多 10 个字；都没有调接口", async () => {
    vi.mocked(createCategory).mockResolvedValue(aCategory());
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={[]} />);

    await user.click(screen.getByRole("button", { name: "保存" }));
    expect(await screen.findByText("请输入名称")).toBeInTheDocument();
    expect(createCategory).not.toHaveBeenCalled();

    await user.type(screen.getByLabelText("名称"), "一二三四五六七八九十百");
    await user.click(screen.getByRole("button", { name: "保存" }));
    expect(await screen.findByText("名称最多 10 个字")).toBeInTheDocument();
    expect(createCategory).not.toHaveBeenCalled();
  });

  it("WEB-U12：名称去掉首尾空白再提交，正文里的 name 是去掉空白后的", async () => {
    vi.mocked(createCategory).mockResolvedValue(aCategory());
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={[]} />);

    await user.type(screen.getByLabelText("名称"), " 早茶 ");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(createCategory).toHaveBeenCalledTimes(1));
    expect(vi.mocked(createCategory).mock.calls[0][1].name).toBe("早茶");
  });

  it("WEB-U13：接口的错误按码落位——重名落名称下面，和父分类有关的落父分类下面，表单不清空", async () => {
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={theTreeCategories()} />);
    await user.type(screen.getByLabelText("名称"), "早茶");
    const submit = () =>
      user.click(screen.getByRole("button", { name: "保存" }));

    vi.mocked(createCategory).mockRejectedValueOnce(
      new ApiError("CAT_NAME_DUPLICATE", "同一个父分类下已经有同名的分类"),
    );
    await submit();
    let message = await screen.findByText("同一个父分类下已经有同名的分类");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("名称"),
    );
    expect(message.closest(".ant-alert")).toBeNull();

    vi.mocked(createCategory).mockRejectedValueOnce(
      new ApiError("CAT_DEPTH_EXCEEDED", "挂上去之后超过三级了"),
    );
    await submit();
    message = await screen.findByText("挂上去之后超过三级了");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByRole("combobox", { name: "父分类" }),
    );
    expect(message.closest(".ant-alert")).toBeNull();

    vi.mocked(createCategory).mockRejectedValueOnce(
      new ApiError("CAT_PARENT_CYCLE", "父分类不能是自己或自己的下级"),
    );
    await submit();
    message = await screen.findByText("父分类不能是自己或自己的下级");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByRole("combobox", { name: "父分类" }),
    );

    // 三次失败之后表单不清空：名称还在，接口调了三次
    expect(screen.getByLabelText("名称")).toHaveValue("早茶");
    expect(createCategory).toHaveBeenCalledTimes(3);
  });

  it("WEB-U13：接口没有给出业务错误时（比如网络断了），表单上方显示请求没有成功，按钮恢复可点", async () => {
    vi.mocked(createCategory).mockRejectedValue(
      new TypeError("Failed to fetch"),
    );
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={[]} />);

    await user.type(screen.getByLabelText("名称"), "早茶");
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText("请求没有成功");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeEnabled();
    expect(push).not.toHaveBeenCalled();
  });

  it("WEB-U14：能从内置的图标集里选一个图标；不选时提交的正文里没有图标（支出分类的 passiveIncome 是 false）", async () => {
    vi.mocked(createCategory).mockResolvedValue(aCategory());
    const user = userEvent.setup();
    renderForm(<CategoryForm mode="create" categories={theTreeCategories()} />);

    // 不选图标直接提交：正文里没有 icon，也没有 parentId
    await user.type(screen.getByLabelText("名称"), "早茶");
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(createCategory).toHaveBeenCalledTimes(1));
    let body = vi.mocked(createCategory).mock.calls[0][1];
    expect(body).not.toHaveProperty("icon");
    expect(body).not.toHaveProperty("parentId");
    expect(body.passiveIncome).toBe(false);
    expect(body.principalFlow).toBe(false);

    // 从内置图标集里选一个再提交：正文里的 icon 是选中的键
    await user.click(screen.getByRole("combobox", { name: "图标" }));
    await user.click(await screen.findByRole("option", { name: "coffee" }));
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(createCategory).toHaveBeenCalledTimes(2));
    body = vi.mocked(createCategory).mock.calls[1][1];
    expect(body.icon).toBe("coffee");
  });

  it("WEB-U15：编辑已隐藏的分类：类型只显示、不能改，旁边没有换类型的入口；其余字段按这一笔预填", () => {
    renderForm(
      <CategoryForm
        mode="edit"
        category={aCategory({
          id: COFFEE_ID,
          name: "咖啡",
          parentId: DINE_ID,
          icon: "coffee",
          status: "HIDDEN",
          isPrincipalFlow: true,
        })}
        categories={theTreeCategories()}
      />,
    );

    // 类型只显示、不能改：两个单选都在且禁用，支出是选中的
    const expenseRadio = screen.getByRole("radio", { name: "支出" });
    expect(expenseRadio).toBeDisabled();
    expect(expenseRadio).toBeChecked();
    expect(screen.getByRole("radio", { name: "收入" })).toBeDisabled();
    // 旁边没有换类型的入口：没有类型的选择框
    expect(
      screen.queryByRole("combobox", { name: "类型" }),
    ).not.toBeInTheDocument();
    // 其余字段按这一笔预填
    expect(screen.getByLabelText("名称")).toHaveValue("咖啡");
    expect(screen.getByRole("checkbox", { name: "本金往来" })).toBeChecked();
    // 图标预选 coffee：选择框里的图标是 coffee
    const icons = screen.getAllByRole("img", { name: "coffee" });
    expect(icons.some((icon) => icon.closest(".ant-select") !== null)).toBe(
      true,
    );
  });

  it("WEB-U15：编辑提交调 PUT，正文里没有 type，保存后回到分类管理", async () => {
    vi.mocked(updateCategory).mockResolvedValue(
      aCategory({ id: COFFEE_ID, name: "下午茶" }),
    );
    const user = userEvent.setup();
    renderForm(
      <CategoryForm
        mode="edit"
        category={aCategory({
          id: COFFEE_ID,
          name: "咖啡",
          parentId: DINE_ID,
          icon: "coffee",
          isPrincipalFlow: true,
        })}
        categories={theTreeCategories()}
      />,
    );

    await user.clear(screen.getByLabelText("名称"));
    await user.type(screen.getByLabelText("名称"), "下午茶");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateCategory).toHaveBeenCalledTimes(1));
    expect(updateCategory).toHaveBeenCalledWith(LEDGER_ID, COFFEE_ID, {
      name: "下午茶",
      parentId: DINE_ID,
      icon: "coffee",
      passiveIncome: false,
      principalFlow: true,
    });
    // 正文里没有 type
    const body = vi.mocked(updateCategory).mock.calls[0][2];
    expect(body).not.toHaveProperty("type");
    expect(push).toHaveBeenCalledWith("/settings/categories");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("WEB-U15：编辑时点掉图标再提交，正文里没有 icon（PUT 整体替换，等于清掉）", async () => {
    vi.mocked(updateCategory).mockResolvedValue(aCategory());
    const user = userEvent.setup();
    renderForm(
      <CategoryForm
        mode="edit"
        category={aCategory({
          id: COFFEE_ID,
          name: "咖啡",
          icon: "coffee",
        })}
        categories={theTreeCategories()}
      />,
    );

    // 图标有值时选择框里有清除按钮；清除发生在 click（pointer 和键盘都能触发），
    // jsdom 里样式表不生效、pointer-events 的限制用 fireEvent 派发绕过
    // （照 WEB-U19 用 fireEvent 的做法）
    const clear = document.querySelector(".ant-select-clear");
    expect(clear).not.toBeNull();
    fireEvent.click(clear as HTMLElement);
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateCategory).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateCategory).mock.calls[0][2];
    expect(body).not.toHaveProperty("icon");
    expect(body.name).toBe("咖啡");
  });

  it("WEB-U15：编辑父分类已隐藏的分类时选择框显示父分类的名称加（已隐藏），不改父分类直接保存正文里还是它", async () => {
    vi.mocked(updateCategory).mockResolvedValue(aCategory());
    const user = userEvent.setup();
    renderForm(
      <CategoryForm
        mode="edit"
        category={aCategory({
          id: BREAKFAST_ID,
          name: "早餐",
          parentId: DINE_ID,
          status: "HIDDEN",
        })}
        categories={theCategoriesWithHiddenDine()}
      />,
    );

    // 选择框显示的是父分类的名称加（已隐藏），不是一串标识
    expect(screen.getByText("餐饮（已隐藏）")).toBeInTheDocument();

    // 打开下拉：当前值的父分类在选项里，「无」之后、正常选项之前
    await user.click(screen.getByRole("combobox", { name: "父分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "无",
      "餐饮（已隐藏）",
      "咖啡",
    ]);

    // 不改父分类直接保存：正文里 parentId 原样（服务端对不改层级的情况放行）
    await user.click(screen.getByRole("button", { name: "保存" }));
    await waitFor(() => expect(updateCategory).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateCategory).mock.calls[0][2];
    expect(body.parentId).toBe(DINE_ID);
    expect(push).toHaveBeenCalledWith("/settings/categories");
  });
});
