import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { UserResponse } from "@/lib/api/types.gen";
import JoinPage from "./page";

// 加入表单换成有内容的替身：页面交给它什么，看替身收到的属性
// （表单本身的行为由 JoinFamilyForm.test.tsx 锁着，这里只测接线）
const joinFormProps = vi.hoisted(() => vi.fn());
vi.mock("@/features/family/components/JoinFamilyForm", () => ({
  JoinFamilyForm: (props: { code: string; nickname: string }) => {
    joinFormProps(props);
    return <p>加入表单（code={props.code}）</p>;
  },
}));

// 登录态换成替身：页面自己要求已登录（这个分组不做登录的跳转，保护在页面里）
const requireUser = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));

/** 造一个用户。 */
function aUser(overrides: Partial<UserResponse> = {}): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
    ...overrides,
  };
}

/** 渲染加入页。 */
async function renderPage(searchParams: Record<string, string>) {
  const ui = await JoinPage({
    // PageProps 的 params 这个页面用不到，按生成的类型补一个空的
    params: Promise.resolve({}),
    searchParams: Promise.resolve(searchParams),
  });
  render(ui);
}

describe("加入页（WEB-U29、设计 4.4）", () => {
  beforeEach(() => {
    requireUser.mockReset();
    joinFormProps.mockClear();
  });

  it("已登录：先调用登录保护，再把读到的 code 和当前用户的昵称交给表单", async () => {
    // 昵称用一个和夹具缺省值不同的值：页面若硬编码了昵称，这里会红
    requireUser.mockResolvedValue(aUser({ nickname: "鲍勃" }));
    await renderPage({ code: "abcd-efgh" });

    expect(requireUser).toHaveBeenCalledTimes(1);
    // code 原样交给表单：规范化（去空白、大写、去连字符）在表单里做
    expect(joinFormProps).toHaveBeenCalledWith({
      code: "abcd-efgh",
      nickname: "鲍勃",
    });
    expect(screen.getByText("加入表单（code=abcd-efgh）")).toBeInTheDocument();
  });

  it("地址里没有 code：交给表单的是空串，表单提示“邀请码不能为空”（WEB-U27 的入口）", async () => {
    requireUser.mockResolvedValue(aUser());
    await renderPage({});

    expect(joinFormProps).toHaveBeenCalledWith({
      code: "",
      nickname: "爱丽丝",
    });
  });

  it("没登录：requireUser 把人转走去登录页，不渲染表单（目标 /login?next=%2Fjoin%3Fcode%3D… 由 lib/auth 和 proxy 的用例锁着）", async () => {
    // redirect() 在 Next.js 里靠抛出特殊的错误终止渲染（和 auth.test.ts 一样）
    requireUser.mockImplementation(() => {
      throw new Error("NEXT_REDIRECT:/login?next=%2Fjoin%3Fcode%3DABCDEFGH");
    });

    await expect(
      JoinPage({
        params: Promise.resolve({}),
        searchParams: Promise.resolve({ code: "ABCDEFGH" }),
      }),
    ).rejects.toThrow("NEXT_REDIRECT");
    expect(joinFormProps).not.toHaveBeenCalled();
  });
});
