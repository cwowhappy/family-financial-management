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
import MergeCategoryPage from "./page";

// 表单里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言用路径里的标识从带已隐藏的列表里找来源
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";

/** 已隐藏的 宠物（来源）和一两个能当目标的分类。 */
function theCategories(): CategoryListResponse {
  return {
    items: [
      aCategory({ id: PET_ID, name: "宠物", isPreset: true, status: "HIDDEN" }),
      aCategory({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
        name: "咖啡",
      }),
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
    throw new Error(`合并分类页不该请求：${path}`);
  });
}

/** 渲染合并分类页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage(categoryId: string = PET_ID) {
  const ui = await MergeCategoryPage({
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

describe("合并分类页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("WEB-U16：先要求登录，取分类带 includeHidden=true（已隐藏的也能当来源），找到来源并显示它的名称和提示", async () => {
    mockRequests();
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/categories?includeHidden=true`,
    );
    // 一共取两次：当前账本、分类
    expect(serverRequest).toHaveBeenCalledTimes(2);
    expect(
      screen.getByText("宠物名下的流水都会改归目标，宠物变为已隐藏"),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("combobox", { name: "目标分类" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "确认合并" }),
    ).toBeInTheDocument();
  });

  it("WEB-U29：没登录时转到登录页，不取分类", async () => {
    requireUser.mockImplementation(async () => {
      // 照 lib/auth.ts 的行为：redirect() 靠抛出特殊的错误终止渲染
      throw new Error("NEXT_REDIRECT:/login?next=%2Fsettings%2Fcategories");
    });

    await expect(
      MergeCategoryPage({
        params: Promise.resolve({ categoryId: PET_ID }),
        searchParams: Promise.resolve({}),
      }),
    ).rejects.toThrow("NEXT_REDIRECT");
    expect(serverRequest).not.toHaveBeenCalled();
  });

  it("列表里找不到路径里的标识（别的账本的、已经不存在的）时抛出带说明的错误，交给错误边界", async () => {
    mockRequests();

    await expect(
      MergeCategoryPage({
        params: Promise.resolve({
          categoryId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3cff",
        }),
        searchParams: Promise.resolve({}),
      }),
    ).rejects.toThrow("找不到分类");
  });
});
