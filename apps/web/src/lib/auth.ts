import "server-only";
import { headers } from "next/headers";
import { redirect } from "next/navigation";
import { cache } from "react";
import { ApiError } from "./api-client";
import type { UserResponse } from "./api/types.gen";
import { serverRequest } from "./server-request";

/**
 * 页面的登录保护（决策 11）：受保护的页面是服务端组件，渲染时在服务端判断登录态，
 * 没登录的人看不到任何内容。受保护的布局先调 `requireUser()`。
 *
 * 这个模块依赖 `next/headers` 和 `next/navigation`，只能用在服务端组件里；
 * 开头的 `import "server-only"` 让客户端模块引入它在构建期就报错。
 */

const LOGIN_PATH = "/login";
const CHANGE_PASSWORD_PATH = "/change-password";

/** 请求头里没有 x-pathname（例如没有经过 src/proxy.ts 的请求）时按首页处理。 */
async function currentPath(): Promise<string> {
  const headerList = await headers();
  return headerList.get("x-pathname") ?? "/";
}

/** 带上 `?next=` 的跳转地址，回到当前页面用。 */
async function redirectTo(path: string): Promise<never> {
  const from = await currentPath();
  redirect(`${path}?next=${encodeURIComponent(from)}`);
}

/**
 * 取当前登录的用户。没登录返回 `null`；接口要求先改密码时
 * 直接转到改密码页（决策 11）。
 *
 * `cache()` 把取数限定在同一次请求里只做一次：布局和页面各调一次
 * `requireUser()` 时（`/change-password`、`/settings/account`），
 * 第二次命中这一次请求的缓存，不再发 `/users/me`。
 *
 * `GET /users/me` 对必须先改密码的用户是放行的，正常情况下不会走到 403 这一支，
 * 留着它是作为兜底（设计 4.4）。
 */
export const getCurrentUser = cache(async (): Promise<UserResponse | null> => {
  try {
    return await serverRequest<UserResponse>("/users/me");
  } catch (error) {
    if (error instanceof ApiError) {
      if (error.code === "UNAUTHORIZED") {
        return null;
      }
      if (error.code === "ACC_PASSWORD_CHANGE_REQUIRED") {
        await redirectTo(CHANGE_PASSWORD_PATH);
      }
    }
    throw error;
  }
});

/**
 * 要求已登录：没登录转到登录页；必须先改密码的用户（看用户对象里的
 * `mustChangePassword` 字段，不是 403，见设计 4.4）转到改密码页，
 * 除非他已经在改密码页上。
 */
export async function requireUser(): Promise<UserResponse> {
  const path = await currentPath();
  const user = await getCurrentUser();
  if (user === null) {
    redirect(`${LOGIN_PATH}?next=${encodeURIComponent(path)}`);
  }
  // `x-pathname` 从 F-004 起带上查询串（设计 4.1 的回跳要带邀请码）：
  // 判断“是不是已经在改密码页”只看 `?` 之前的路径部分，拿整串精确比较会把
  // /change-password?next=… 当成别的页，每次都再转到 next 更长的改密码页，
  // 循环下去改不了密码也进不了应用；`next` 仍用完整的 path，查询串要带回去
  const barePath = path.split("?")[0];
  if (user.mustChangePassword && barePath !== CHANGE_PASSWORD_PATH) {
    await redirectTo(CHANGE_PASSWORD_PATH);
  }
  return user;
}
