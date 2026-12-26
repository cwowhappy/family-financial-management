import { request, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";

/**
 * 端到端测试的公共辅助（测试规范 4.3）：注册和登录都走页面上的表单，
 * 断言用户能看到的结果。注册和登录有限流（设计 5.2）：同一个地址注册
 * 每分钟 5 次、登录每分钟 20 次，所以共用账号只在 globalSetup 里注册
 * 一次（见 global-setup.ts），各条用例不再各注册各的。
 */

/** 注册的邀请码：整套环境用 E2E_REGISTRATION_INVITE_CODE 提供，本机用部署的默认值。 */
export function registrationInviteCode(): string {
  return process.env.E2E_REGISTRATION_INVITE_CODE ?? "local-dev-invite-code";
}

/** 用户名的规则（FS-ACC-01）：字母开头，只含字母、数字和下划线，最多 32 个字符。前缀加时间戳，每次运行都不重复。 */
export function uniqueUsername(prefix: string): string {
  return `${prefix}${Date.now()}`;
}

/** 满足口令规则（8 到 64 个字符，不在弱口令清单里）的随机密码，不写进任何仓库里的文件。 */
export function randomPassword(): string {
  return `E2e-${randomUUID().replace(/-/g, "").slice(0, 10)}1!`;
}

/**
 * 在注册页填表提交（确认密码由前端比对，填同一个值；昵称选填，这里不填）。
 * 注册成功后自动登录，进入首页。
 */
export async function registerThroughUi(
  page: Page,
  username: string,
  password: string,
  inviteCode: string,
): Promise<void> {
  await page.getByLabel("注册邀请码").fill(inviteCode);
  await page.getByLabel("用户名").fill(username);
  await page.getByLabel("密码", { exact: true }).fill(password);
  await page.getByLabel("确认密码").fill(password);
  // antd 把两个字的按钮渲染成中间带空格的样子，用正则取
  await page.getByRole("button", { name: /注\s*册/ }).click();
  await page.waitForURL((url) => url.pathname === "/");
}

/**
 * 在登录页填表提交。去向由页面自己的逻辑决定：首页、`?next=` 指的页面
 * 或改密码页，所以这里只等到离开登录页为止。
 */
export async function loginThroughUi(
  page: Page,
  username: string,
  password: string,
): Promise<void> {
  await page.getByLabel("用户名").fill(username);
  await page.getByLabel("密码", { exact: true }).fill(password);
  await page.getByRole("button", { name: /登\s*录/ }).click();
  await page.waitForURL((url) => url.pathname !== "/login");
}

/** globalSetup 注册的共用账号（E2E-04 和 E2E-06 用）。 */
export interface SharedAccount {
  username: string;
  password: string;
  nickname: string;
}

/** 共用账号的信息放在被 git 忽略的 test-results 目录里，globalSetup 写、用例读。 */
const SHARED_ACCOUNT_FILE = path.resolve(
  __dirname,
  "..",
  "test-results",
  "shared-account.json",
);

export function writeSharedAccount(account: SharedAccount): void {
  mkdirSync(path.dirname(SHARED_ACCOUNT_FILE), { recursive: true });
  writeFileSync(SHARED_ACCOUNT_FILE, JSON.stringify(account), "utf8");
}

export function readSharedAccount(): SharedAccount {
  return JSON.parse(readFileSync(SHARED_ACCOUNT_FILE, "utf8")) as SharedAccount;
}

/**
 * 用接口注册（不走页面，globalSetup 给共用账号用）。注册成功即自动登录
 * （响应带会话的 Cookie），这个会话没有浏览器持有，注销掉：E2E-06 要求
 * “这个账号只有它自己的两个会话”，悬空的会话会让列表多出一项。
 */
export async function registerThroughApi(
  baseURL: string,
  account: SharedAccount,
): Promise<void> {
  const context = await request.newContext({ baseURL });
  try {
    const response = await context.post("/api/v1/auth/register", {
      data: {
        inviteCode: registrationInviteCode(),
        username: account.username,
        password: account.password,
        nickname: account.nickname,
      },
    });
    if (!response.ok()) {
      const body = await response.text();
      throw new Error(`注册共用账号没有成功：${response.status()} ${body}`);
    }
    // 注册时自动登录的会话还在这个上下文的 Cookie 里，注销它
    const logoutResponse = await context.post("/api/v1/auth/logout");
    if (!logoutResponse.ok()) {
      const body = await logoutResponse.text();
      throw new Error(
        `注销共用账号的注册会话没有成功：${logoutResponse.status()} ${body}`,
      );
    }
  } finally {
    await context.dispose();
  }
}

/** 用接口登录，返回带着会话 Cookie 的请求上下文（E2E-09、E2E-10 用）。 */
export async function loginThroughApi(
  baseURL: string,
  username: string,
  password: string,
): Promise<APIRequestContext> {
  const context = await request.newContext({ baseURL });
  const response = await context.post("/api/v1/auth/login", {
    data: { username, password },
  });
  if (!response.ok()) {
    const body = await response.text();
    await context.dispose();
    throw new Error(`登录没有成功：${response.status()} ${body}`);
  }
  return context;
}
