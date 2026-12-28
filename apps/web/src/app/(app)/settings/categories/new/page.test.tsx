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
import NewCategoryPage from "./page";

// 表单里的 useRouter 要换成替身（这里不测跳转）
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}));

// 服务端取数换成替身：断言取分类没带 includeHidden
const serverRequest = vi.hoisted(() => vi.fn());
vi.mock("@/lib/server-request", () => ({ serverRequest }));

// 登录态换成替身：页面自己要求已登录
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** 两份一级的支出分类就够表单渲染用。 */
function theCategories(): CategoryListResponse {
  return {
    items: [
      aCategory({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72", name: "餐饮" }),
      aCategory({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75", name: "咖啡" }),
    ],
  };
}

/** 渲染新增分类页：表单要读当前账本的上下文，照首页的测试包一层。 */
async function renderPage(searchParams: Record<string, string> = {}) {
  const ui = await NewCategoryPage({
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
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
    if (path === `/ledgers/${LEDGER_ID}/categories`) {
      return theCategories();
    }
    throw new Error(`新增分类页不该请求：${path}`);
  });
}

describe("新增分类页", () => {
  beforeEach(() => {
    serverRequest.mockReset();
    requireUser.mockReset();
  });

  it("WEB-U10：先要求登录，取分类不带 includeHidden（父分类的选项只要状态正常的），表单渲染、类型默认支出", async () => {
    mockRequests();
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(serverRequest).toHaveBeenCalledWith(
      `/ledgers/${LEDGER_ID}/categories`,
    );
    // 一共取两次：当前账本、分类（没有多取的）
    expect(serverRequest).toHaveBeenCalledTimes(2);
    expect(
      (screen.getByRole("radio", { name: "支出" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(
      screen.queryByRole("checkbox", { name: "被动收入" }),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
  });

  it("WEB-U10：地址栏带 type=INCOME 时类型预选收入，被动收入跟着出现", async () => {
    mockRequests();
    await renderPage({ type: "INCOME" });

    expect(
      (screen.getByRole("radio", { name: "收入" }) as HTMLInputElement).checked,
    ).toBe(true);
    expect(
      screen.getByRole("checkbox", { name: "被动收入" }),
    ).toBeInTheDocument();
  });

  it("WEB-U29：没登录时转到登录页，不取分类", async () => {
    requireUser.mockImplementation(async () => {
      // 照 lib/auth.ts 的行为：redirect() 靠抛出特殊的错误终止渲染
      throw new Error(
        "NEXT_REDIRECT:/login?next=%2Fsettings%2Fcategories%2Fnew",
      );
    });

    await expect(
      NewCategoryPage({
        params: Promise.resolve({}),
        searchParams: Promise.resolve({}),
      }),
    ).rejects.toThrow("NEXT_REDIRECT");
    expect(serverRequest).not.toHaveBeenCalled();
  });
});
