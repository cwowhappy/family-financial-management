import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { getCurrentUser, requireUser } from "./auth";

// redirect() 在 Next.js 里靠抛出特殊的错误终止渲染，替身也要抛出，
// 否则调用方会在“重定向”之后继续往下执行，测不出东西
const redirect = vi.hoisted(() =>
  vi.fn((url: string): never => {
    throw new Error(`NEXT_REDIRECT:${url}`);
  }),
);
// 读当前路径用的请求头（src/proxy.ts 对每个页面请求设置 x-pathname）
const headers = vi.hoisted(() => vi.fn());
// 服务端取数直接换成替身，不隔着调用链去 mock fetch
const serverRequest = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ redirect }));
vi.mock("next/headers", () => ({ headers }));
vi.mock("@/lib/server-request", () => ({ serverRequest }));

/** 替身返回的请求头对象。 */
function pathnameHeader(path: string | null): void {
  headers.mockResolvedValue({
    get: (name: string) => (name === "x-pathname" ? path : null),
  });
}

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

describe("登录态（WEB-U14）", () => {
  beforeEach(() => {
    pathnameHeader("/");
  });

  afterEach(() => {
    vi.resetAllMocks();
  });

  it("401 时重定向到登录页并带上当前的路径", async () => {
    serverRequest.mockRejectedValue(new ApiError("UNAUTHORIZED", "请先登录"));

    await expect(requireUser()).rejects.toThrow(
      "NEXT_REDIRECT:/login?next=%2F",
    );
    expect(redirect).toHaveBeenCalledWith("/login?next=%2F");
    expect(serverRequest).toHaveBeenCalledWith("/users/me");
  });

  it("x-pathname 带查询串时，转登录的 next 是路径加查询串（F-004 WEB-U29：没登录打开 /join?code=… 登录后要把邀请码带回去）", async () => {
    serverRequest.mockRejectedValue(new ApiError("UNAUTHORIZED", "请先登录"));
    pathnameHeader("/join?code=ABCDEFGH");

    await expect(requireUser()).rejects.toThrow(
      "NEXT_REDIRECT:/login?next=%2Fjoin%3Fcode%3DABCDEFGH",
    );
    expect(redirect).toHaveBeenCalledWith(
      "/login?next=%2Fjoin%3Fcode%3DABCDEFGH",
    );
  });

  it("401 时 getCurrentUser 返回 null，不重定向", async () => {
    serverRequest.mockRejectedValue(new ApiError("UNAUTHORIZED", "请先登录"));

    await expect(getCurrentUser()).resolves.toBeNull();
    expect(redirect).not.toHaveBeenCalled();
  });

  it("接口返回 ACC_PASSWORD_CHANGE_REQUIRED 时转到改密码页", async () => {
    serverRequest.mockRejectedValue(
      new ApiError("ACC_PASSWORD_CHANGE_REQUIRED", "请先修改密码"),
    );

    await expect(getCurrentUser()).rejects.toThrow(
      "NEXT_REDIRECT:/change-password?next=%2F",
    );
    expect(redirect).toHaveBeenCalledWith("/change-password?next=%2F");
  });

  it("用户必须先改密码、而当前不是改密码页时，重定向到改密码页", async () => {
    serverRequest.mockResolvedValue(aUser({ mustChangePassword: true }));

    await expect(requireUser()).rejects.toThrow(
      "NEXT_REDIRECT:/change-password?next=%2F",
    );
    expect(redirect).toHaveBeenCalledWith("/change-password?next=%2F");
  });

  it("在改密码页上不重定向", async () => {
    const alice = aUser({ mustChangePassword: true });
    serverRequest.mockResolvedValue(alice);
    pathnameHeader("/change-password");

    await expect(requireUser()).resolves.toEqual(alice);
    expect(redirect).not.toHaveBeenCalled();
  });

  it("改密码页带着查询串时也不重定向（x-pathname 带查询串之后，守卫只看路径）", async () => {
    const alice = aUser({ mustChangePassword: true });
    serverRequest.mockResolvedValue(alice);
    // 登录表单和改密码的兜底都把用户送到 /change-password?next=… 上：
    // 整串和 /change-password 精确比较会把这页当成别的页，每次都再转到
    // next 更长的改密码页，循环下去改不了密码
    pathnameHeader("/change-password?next=%2F");

    await expect(requireUser()).resolves.toEqual(alice);
    expect(redirect).not.toHaveBeenCalled();
  });

  it("已登录的正常用户直接返回", async () => {
    const alice = aUser();
    serverRequest.mockResolvedValue(alice);

    await expect(requireUser()).resolves.toEqual(alice);
    expect(redirect).not.toHaveBeenCalled();
  });

  it("读不到当前路径的请求头时按首页处理", async () => {
    serverRequest.mockResolvedValue(aUser({ mustChangePassword: true }));
    pathnameHeader(null);

    await expect(requireUser()).rejects.toThrow(
      "NEXT_REDIRECT:/change-password?next=%2F",
    );
  });
});
