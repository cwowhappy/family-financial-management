import { render, screen } from "@testing-library/react";
import { ConfigProvider } from "antd";
import { aUser } from "@/features/app-shell/test-fixtures";
import { aFamily } from "@/features/family/test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import FamilyPage from "./page";

// 表单的跳转换成替身（这里不测跳转）
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh, replace: vi.fn() }),
}));

// 登录态和服务端取数换成替身，不隔着调用链去 mock fetch（测试规范第 3 章第 7 条）
const requireUser = vi.hoisted(() => vi.fn());
const getCurrentFamily = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));
vi.mock("@/features/family/server-api", () => ({ getCurrentFamily }));

/** 家庭页是服务端的异步组件：先取回它渲染的结果再渲染。 */
async function renderPage() {
  const ui = await FamilyPage();
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("家庭页", () => {
  beforeEach(() => {
    requireUser.mockReset();
    getCurrentFamily.mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("没有家庭的用户看到“创建家庭”“凭邀请码加入”两张卡片，没有“有家庭”的各块（WEB-U02）", async () => {
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(null);
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    // 先要求已登录，再去取当前家庭（WEB-U43 的入口在这里）
    expect(requireUser.mock.invocationCallOrder[0]).toBeLessThan(
      getCurrentFamily.mock.invocationCallOrder[0] ?? Number.MAX_SAFE_INTEGER,
    );
    expect(screen.getByText("创建家庭")).toBeInTheDocument();
    expect(screen.getByText("凭邀请码加入")).toBeInTheDocument();
    expect(screen.getByLabelText("家庭名称")).toBeInTheDocument();
    expect(screen.getByLabelText("邀请码")).toBeInTheDocument();
    // 没有家庭信息、成员、邀请、成员档案、退出这些块
    expect(screen.queryByText("张家")).not.toBeInTheDocument();
    expect(screen.queryByText(/我是(管理员|成员)/)).not.toBeInTheDocument();
  });

  it("有家庭的用户看到家庭信息，管理员有“编辑”（WEB-U09 的家庭信息块）", async () => {
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(aFamily());
    await renderPage();

    expect(screen.getByText("张家")).toBeInTheDocument();
    expect(screen.getByText("我是管理员")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "编辑" })).toBeInTheDocument();
    expect(screen.queryByLabelText("邀请码")).not.toBeInTheDocument();
  });

  it("没登录时登录检查把人转走，取数不会先于它发出（WEB-U43：转到 /login?next=/family 由 lib/auth 的用例锁着）", async () => {
    // redirect() 在 Next.js 里靠抛出特殊的错误终止渲染（和 layout.test.tsx 一样）
    requireUser.mockImplementation(() => {
      throw new Error("NEXT_REDIRECT:/login?next=%2Ffamily");
    });

    await expect(FamilyPage()).rejects.toThrow("NEXT_REDIRECT");
    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(getCurrentFamily).not.toHaveBeenCalled();
  });
});
