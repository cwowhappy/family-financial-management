import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aCategory } from "@/features/categories/test-fixtures";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aTag, aTagList } from "@/features/tags/test-fixtures";
import type {
  CategoryListResponse,
  LedgerListResponse,
  TagListResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import CategoriesPage from "./page";

// 列表里的入口是 next/link 的 Link，要 useRouter：换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), refresh: vi.fn(), push: vi.fn() }),
}));

// 服务端取数换成替身：断言取分类带了 includeHidden=true、标签也一起取了
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** WEB-U01 的五份分类：工资收入、餐饮（下有早餐）、宠物（已隐藏）、咖啡。 */
function theCategories(): CategoryListResponse {
  return {
    items: [
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71",
        type: "INCOME",
        name: "工资收入",
        isPreset: true,
      }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
        name: "餐饮",
        isPreset: true,
      }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73",
        name: "早餐",
        parentId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
        icon: "coffee",
      }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
        name: "宠物",
        isPreset: true,
        status: "HIDDEN",
      }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
        name: "咖啡",
      }),
    ],
  };
}

/** 造一份标签：两份就够页面用。 */
function theTags(): TagListResponse {
  return aTagList(
    aTag({ name: "可报销" }),
    aTag({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c81", name: "共同支出" }),
  );
}

/** 渲染分类与标签页：列表和标签一栏要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage() {
  const ui = await CategoriesPage();
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("分类与标签管理页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("WEB-U01：先要求登录，取分类带 includeHidden=true、标签一起取，分类在前、标签在后", async () => {
    requireUser.mockResolvedValue(aUser());
    serverRequest.mockImplementation(async (path: string) => {
      if (path === "/ledgers") {
        const ledgers: LedgerListResponse = {
          currentLedgerId: LEDGER_ID,
          fellBackToPersonal: false,
          items: [aLedger()],
        };
        return ledgers;
      }
      if (path === `/ledgers/${LEDGER_ID}/categories?includeHidden=true`) {
        return theCategories();
      }
      if (path === `/ledgers/${LEDGER_ID}/tags`) {
        return theTags();
      }
      throw new Error(`分类与标签页不该请求：${path}`);
    });

    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    // 管理页要连已隐藏的分类一起拿到（设计 4.1），标签也要一起取
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/categories?includeHidden=true`,
    );
    expect(serverRequest).toHaveBeenCalledWith(`/ledgers/${LEDGER_ID}/tags`);
    // 一共取三次：当前账本、分类、标签（没有多取的）
    expect(serverRequest).toHaveBeenCalledTimes(3);
    // 分类在前、标签在后
    const categoriesTitle = screen.getByText("分类管理");
    const tagsTitle = screen.getByText("标签");
    expect(
      categoriesTitle.compareDocumentPosition(tagsTitle) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    // 收入组在前、支出组在后
    const salary = screen.getByText("工资收入");
    const coffee = screen.getByText("咖啡");
    expect(
      salary.compareDocumentPosition(coffee) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    // 页头有「新增分类」的入口
    expect(screen.getByRole("link", { name: "新增分类" })).toHaveAttribute(
      "href",
      "/settings/categories/new",
    );
  });

  it("WEB-U29（管理页的那一条）：没登录时转到登录页，不取分类和标签", async () => {
    requireUser.mockImplementation(async () => {
      // 照 lib/auth.ts 的行为：redirect() 靠抛出特殊的错误终止渲染
      throw new Error("NEXT_REDIRECT:/login?next=%2Fsettings%2Fcategories");
    });

    await expect(CategoriesPage()).rejects.toThrow("NEXT_REDIRECT");
    expect(serverRequest).not.toHaveBeenCalled();
  });
});
