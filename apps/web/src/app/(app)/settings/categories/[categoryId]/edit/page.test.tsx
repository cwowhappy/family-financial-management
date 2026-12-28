import { ConfigProvider } from "antd";
import { render, screen } from "@testing-library/react";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger, aUser } from "@/features/app-shell/test-fixtures";
import { aCategory } from "@/features/categories/test-fixtures";
import type {
  CategoryListResponse,
  LedgerListResponse,
} from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import EditCategoryPage from "./page";

// 表单里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言用路径里的标识从带已隐藏的列表里找分类
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const DINE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const BREAKFAST_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";

/** 三份分类：餐饮（一级）、早餐（二级，要编辑的这一笔）、宠物（已隐藏）。 */
function theCategories(): CategoryListResponse {
  return {
    items: [
      aCategory({ id: DINE_ID, name: "餐饮", isPreset: true }),
      aCategory({
        id: BREAKFAST_ID,
        name: "早餐",
        parentId: DINE_ID,
        icon: "coffee",
      }),
      aCategory({ id: PET_ID, name: "宠物", isPreset: true, status: "HIDDEN" }),
    ],
  };
}

/** 当前账本和分类列表的取数替身。 */
function mockRequests() {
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
    throw new Error(`编辑分类页不该请求：${path}`);
  });
}

/** 渲染编辑分类页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage(categoryId: string = BREAKFAST_ID) {
  const ui = await EditCategoryPage({
    params: Promise.resolve({ categoryId }),
    searchParams: Promise.resolve({}),
  });
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("编辑分类页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("WEB-U15：先要求登录，取分类带 includeHidden=true（已隐藏的也能编辑），从列表里找到这一笔填进表单", async () => {
    mockRequests();
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/categories?includeHidden=true`,
    );
    // 一共取两次：当前账本、分类（接口没有单个分类的 GET）
    expect(serverRequest).toHaveBeenCalledTimes(2);
    expect(screen.getByLabelText("名称")).toHaveValue("早餐");
    // 类型按这一笔显示：支出、只显示不能改（WEB-U15）
    const expenseRadio = screen.getByRole("radio", {
      name: "支出",
    }) as HTMLInputElement;
    expect(expenseRadio.checked).toBe(true);
    expect(expenseRadio).toBeDisabled();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
  });

  it("WEB-U29：没登录时转到登录页，不取分类", async () => {
    requireUser.mockImplementation(async () => {
      // 照 lib/auth.ts 的行为：redirect() 靠抛出特殊的错误终止渲染
      throw new Error("NEXT_REDIRECT:/login?next=%2Fsettings%2Fcategories");
    });

    await expect(
      EditCategoryPage({
        params: Promise.resolve({ categoryId: BREAKFAST_ID }),
        searchParams: Promise.resolve({}),
      }),
    ).rejects.toThrow("NEXT_REDIRECT");
    expect(serverRequest).not.toHaveBeenCalled();
  });

  it("列表里找不到路径里的标识（别的账本的、已经不存在的）时抛出带说明的错误，交给错误边界", async () => {
    mockRequests();

    await expect(
      EditCategoryPage({
        params: Promise.resolve({
          categoryId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3cff",
        }),
        searchParams: Promise.resolve({}),
      }),
    ).rejects.toThrow("找不到分类");
  });
});
