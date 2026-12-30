import type { ReactElement } from "react";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger } from "@/features/app-shell/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type { CategoryListResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { deleteCategory, hideCategory, unhideCategory } from "../api";
import { aCategory } from "../test-fixtures";
import { CategoryManageList } from "./CategoryManageList";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  hideCategory: vi.fn(),
  unhideCategory: vi.fn(),
  deleteCategory: vi.fn(),
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const DINE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";

/**
 * WEB-U01 的五份分类：收入组里 工资收入（预置）；支出组里 餐饮（预置，
 * 下有 早餐：自定义，图标 coffee）、宠物（预置，已隐藏）、咖啡（自定义，一级）。
 */
function theCategories(): CategoryListResponse {
  return {
    items: [
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71",
        type: "INCOME",
        name: "工资收入",
        isPreset: true,
      }),
      aCategory({ id: DINE_ID, name: "餐饮", isPreset: true }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73",
        name: "早餐",
        parentId: DINE_ID,
        icon: "coffee",
      }),
      aCategory({ id: PET_ID, name: "宠物", isPreset: true, status: "HIDDEN" }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
        name: "咖啡",
      }),
    ],
  };
}

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderList(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

/** 取一个分类所在的行：列表每行有 `ant-listy-item` 的类名。 */
function rowOf(name: string): HTMLElement {
  const row = screen.getByText(name).closest(".ant-listy-item");
  expect(row).not.toBeNull();
  return row as HTMLElement;
}

describe("分类管理列表", () => {
  beforeEach(() => {
    vi.mocked(hideCategory).mockReset();
    vi.mocked(unhideCategory).mockReset();
    vi.mocked(deleteCategory).mockReset();
    refresh.mockClear();
  });

  it("行根带 listitem 的语义、以分类名为可访问名（端到端按角色找行，F-004 遗留第 17 条）", async () => {
    const user = userEvent.setup();
    renderList(<CategoryManageList categories={theCategories()} />);

    // 正常的四行（工资收入、餐饮、早餐、咖啡）是 listitem；已隐藏的一栏
    // 折着，那里的行（宠物）还没渲染
    // 行的可访问名是分类名（缩进不算——可访问名会去掉首尾的空白）
    expect(screen.getByRole("listitem", { name: "早餐" })).toBeInTheDocument();

    const items = () => screen.getAllByRole("listitem");
    expect(items()).toHaveLength(4);

    // 展开已隐藏的一栏：那里的行（宠物）也是 listitem（HiddenCategories）
    await user.click(screen.getByText(/已隐藏（1）/));
    await waitFor(() => expect(items()).toHaveLength(5));
    expect(screen.getByRole("listitem", { name: "宠物" })).toBeInTheDocument();

    // 容器的语义是 list：收入、支出两组各一个，展开已隐藏后是第三个
    expect(screen.getAllByRole("list")).toHaveLength(3);
  });

  it("WEB-U01：收入组在前、支出组在后，早餐缩进在餐饮下面并带图标，预置的标着预置，每项有该有的动作，已隐藏的折成一栏", async () => {
    renderList(<CategoryManageList categories={theCategories()} />);
    const user = userEvent.setup();

    // 收入组在前、支出组在后：组标题和工资收入、咖啡的先后
    const incomeHeading = screen.getByText("收入");
    const expenseHeading = screen.getByText("支出");
    expect(
      incomeHeading.compareDocumentPosition(expenseHeading) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    const salary = screen.getByText("工资收入");
    const coffee = screen.getByText("咖啡");
    expect(
      salary.compareDocumentPosition(coffee) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    // 早餐缩进显示在 餐饮 下面并带 coffee 的图标
    const breakfastName = screen.getByText("早餐");
    const breakfastRow = breakfastName.closest(
      ".ant-listy-item",
    ) as HTMLElement;
    expect(breakfastName.textContent).toBe("\u3000早餐");
    expect(
      rowOf("餐饮").compareDocumentPosition(breakfastRow) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(breakfastRow.querySelector(".anticon-coffee")).not.toBeNull();

    // 状态正常的每一项有「编辑」「合并」「隐藏」（正常的四项各一份）
    const editLinks = screen.getAllByRole("link", { name: "编辑" });
    expect(editLinks).toHaveLength(4);
    expect(editLinks[0]).toHaveAttribute(
      "href",
      "/settings/categories/0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71/edit",
    );
    const mergeLinks = screen.getAllByRole("link", { name: "合并" });
    expect(mergeLinks).toHaveLength(4);
    expect(mergeLinks[0]).toHaveAttribute(
      "href",
      "/settings/categories/0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71/merge",
    );
    expect(screen.getAllByRole("button", { name: "隐藏" })).toHaveLength(4);
    // 自定义的还有「删除」：早餐、咖啡 两份；预置的 餐饮 没有
    expect(screen.getAllByRole("button", { name: "删除" })).toHaveLength(2);
    expect(
      within(rowOf("咖啡")).getByRole("button", { name: "删除" }),
    ).toBeInTheDocument();
    expect(
      within(rowOf("餐饮")).queryByRole("button", { name: "删除" }),
    ).not.toBeInTheDocument();

    // 正常列表里预置的标着「预置」（工资收入、餐饮；宠物在已隐藏一栏，还没展开）
    expect(screen.getAllByText("预置")).toHaveLength(2);

    // 已隐藏的一栏：展开后 宠物 带着「取消隐藏」「编辑」「合并」，没有「隐藏」「删除」
    await user.click(screen.getByText(/已隐藏（1）/));
    const petRow = rowOf("宠物");
    expect(
      within(petRow).getByRole("button", { name: "取消隐藏" }),
    ).toBeInTheDocument();
    expect(
      within(petRow).getByRole("link", { name: "编辑" }),
    ).toBeInTheDocument();
    expect(
      within(petRow).getByRole("link", { name: "合并" }),
    ).toBeInTheDocument();
    expect(
      within(petRow).queryByRole("button", { name: "隐藏" }),
    ).not.toBeInTheDocument();
    expect(
      within(petRow).queryByRole("button", { name: "删除" }),
    ).not.toBeInTheDocument();
    expect(screen.getAllByText("预置")).toHaveLength(3);
  });

  it("WEB-U01：页头有新增分类的入口，指向新增分类的页面", () => {
    renderList(<CategoryManageList categories={theCategories()} />);

    expect(screen.getByRole("link", { name: "新增分类" })).toHaveAttribute(
      "href",
      "/settings/categories/new",
    );
  });

  it("WEB-U02：隐藏还有正常下级的分类失败时，接口的说明显示在这一项旁边，列表不变", async () => {
    vi.mocked(hideCategory).mockRejectedValue(
      new ApiError(
        "CAT_HAS_CHILDREN",
        "这个分类下面还有状态正常的分类，先处理下级再隐藏",
      ),
    );
    renderList(<CategoryManageList categories={theCategories()} />);
    const user = userEvent.setup();

    await user.click(
      within(rowOf("餐饮")).getByRole("button", { name: "隐藏" }),
    );
    await user.click(await screen.findByRole("button", { name: "确认隐藏" }));

    const message = await screen.findByText(
      "这个分类下面还有状态正常的分类，先处理下级再隐藏",
    );
    // 接口的说明显示在这一项的动作旁边：它和这一项的动作按钮（编辑）在同一个动作区里
    const actionsArea = message.closest(".ant-flex");
    expect(actionsArea).toBeInTheDocument();
    expect(
      within(actionsArea as HTMLElement).getByRole("link", { name: "编辑" }),
    ).toBeInTheDocument();
    expect(hideCategory).toHaveBeenCalledTimes(1);
    expect(hideCategory).toHaveBeenCalledWith(LEDGER_ID, DINE_ID);
    expect(refresh).not.toHaveBeenCalled();
    // 列表没有变：餐饮还在正常的列表里
    expect(screen.getByText("餐饮")).toBeInTheDocument();
  });

  it("WEB-U03：取消隐藏已隐藏的分类后调取消隐藏的接口一次，并刷新服务端的取数", async () => {
    vi.mocked(unhideCategory).mockResolvedValue(
      aCategory({ id: PET_ID, name: "宠物", isPreset: true }),
    );
    renderList(<CategoryManageList categories={theCategories()} />);
    const user = userEvent.setup();

    await user.click(screen.getByText(/已隐藏（1）/));
    await user.click(await screen.findByRole("button", { name: "取消隐藏" }));
    await user.click(
      await screen.findByRole("button", { name: "确认取消隐藏" }),
    );

    await waitFor(() => expect(unhideCategory).toHaveBeenCalledTimes(1));
    expect(unhideCategory).toHaveBeenCalledWith(LEDGER_ID, PET_ID);
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });
});
