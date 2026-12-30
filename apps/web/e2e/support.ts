import {
  request,
  type APIRequestContext,
  type Locator,
  type Page,
} from "@playwright/test";
import { randomUUID } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";

/**
 * 端到端测试的公共辅助（测试规范 4.3）：注册和登录优先走页面上的表单，
 * 断言用户能看到的结果。注册和登录有限流（设计 5.2）：登录每分钟 20 次，
 * 注册缺省每分钟 5 次，跑端到端的环境把它调到每分钟 45 次
 * （APP_SECURITY_RATE_LIMIT_REGISTER_PER_MINUTE）。账号的来源有两种：
 * F-001 的账号只在 globalSetup 里注册（见 global-setup.ts：共用账号每次
 * 运行注册，接口用的账号只在经反向代理的整套环境上注册）；F-002 的四条
 * 账户用例（accounts.spec.ts）各自注册各自的账号。每个文件运行前先算好
 * 注册次数的预算（见各文件的头注释）。
 */

/** 注册的邀请码：整套环境用 E2E_REGISTRATION_INVITE_CODE 提供，本机用部署的默认值。 */
export function registrationInviteCode(): string {
  return process.env.E2E_REGISTRATION_INVITE_CODE ?? "local-dev-invite-code";
}

/**
 * 用户名的规则（FS-ACC-01）：字母开头，只含字母、数字和下划线，最多
 * 32 个字符。前缀加毫秒时间戳再加 4 位随机的十六进制：并行的注册用例
 * （E2E-02 和 E2E-03，前缀相同）可能在同一毫秒里调用，光时间戳会重名。
 * 最长的前缀 `e2e_shared` 拼完是 27 个字符，留有余量。
 */
export function uniqueUsername(prefix: string): string {
  return `${prefix}${Date.now()}${randomUUID().slice(0, 4)}`;
}

/** 满足口令规则（8 到 64 个字符，不在弱口令清单里）的随机密码，不写进任何仓库里的文件。 */
export function randomPassword(): string {
  return `E2e-${randomUUID().replace(/-/g, "").slice(0, 10)}1!`;
}

/**
 * 在注册页填表提交（确认密码由前端比对，填同一个值；昵称选填，表格的
 * 步骤里有填的就在调用处传）。注册成功后自动登录，进入首页。
 */
export async function registerThroughUi(
  page: Page,
  username: string,
  password: string,
  inviteCode: string,
  nickname?: string,
): Promise<void> {
  await page.getByLabel("注册邀请码").fill(inviteCode);
  await page.getByLabel("用户名").fill(username);
  await page.getByLabel("密码", { exact: true }).fill(password);
  await page.getByLabel("确认密码").fill(password);
  if (nickname !== undefined) {
    await page.getByLabel("昵称（选填）").fill(nickname);
  }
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

/** globalSetup 注册的“接口用”账号（E2E-09 和 E2E-10 用，只在经反向代理的整套环境上注册）。 */
export interface ApiAccount {
  username: string;
  password: string;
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

/** 接口用账号的信息放同一个目录，也是 globalSetup 写、用例读。 */
const API_ACCOUNT_FILE = path.resolve(
  __dirname,
  "..",
  "test-results",
  "api-account.json",
);

export function writeApiAccount(account: ApiAccount): void {
  mkdirSync(path.dirname(API_ACCOUNT_FILE), { recursive: true });
  writeFileSync(API_ACCOUNT_FILE, JSON.stringify(account), "utf8");
}

export function readApiAccount(): ApiAccount {
  return JSON.parse(readFileSync(API_ACCOUNT_FILE, "utf8")) as ApiAccount;
}

/** 带着上下文里的 Cookie 注销这个账号的会话（用例结束后不留活会话干扰别的用例）。 */
export async function logoutThroughApi(
  context: APIRequestContext,
): Promise<void> {
  const response = await context.post("/api/v1/auth/logout");
  if (!response.ok()) {
    const body = await response.text();
    throw new Error(`注销会话没有成功：${response.status()} ${body}`);
  }
}

/**
 * 用接口注册（不走页面，globalSetup 给两个测试账号用）。注册成功即自动登录
 * （响应带会话的 Cookie），这个会话没有浏览器持有，注销掉：E2E-06 要求
 * 共用账号“只有它自己的两个会话”，悬空的会话会让列表多出一项。
 */
export async function registerThroughApi(
  baseURL: string,
  account: { username: string; password: string; nickname?: string },
): Promise<void> {
  const context = await request.newContext({ baseURL });
  try {
    const response = await context.post("/api/v1/auth/register", {
      data: {
        inviteCode: registrationInviteCode(),
        username: account.username,
        password: account.password,
        ...(account.nickname !== undefined
          ? { nickname: account.nickname }
          : {}),
      },
    });
    if (!response.ok()) {
      const body = await response.text();
      throw new Error(`用接口注册账号没有成功：${response.status()} ${body}`);
    }
    // 注册时自动登录的会话还在这个上下文的 Cookie 里，注销它
    await logoutThroughApi(context);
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

/**
 * 经接口建资金账户的请求正文。接口契约的 CreateAccountRequest 只有 name
 * 必填；这里把 openingBalance 也设成必填，因为每次调用都要给期初余额，
 * 不靠接口的缺省值。
 */
export interface AccountToCreate {
  name: string;
  type?: "CASH" | "DEBIT_CARD" | "THIRD_PARTY" | "STORED_VALUE" | "CREDIT_CARD";
  currency?: string;
  icon?: string;
  openingBalance: string;
  openingDate?: string;
}

/**
 * 用带着会话 Cookie 的请求上下文建一个资金账户，返回建好的账户（用例只
 * 用到它的标识）。账本的标识从 GET /ledgers 的当前账本取；请求的正文照
 * 接口契约的 CreateAccountRequest（openingBalance、openingDate 是字符串）。
 */
export async function createAccountThroughApi(
  context: APIRequestContext,
  account: AccountToCreate,
): Promise<{ id: string }> {
  const ledgersResponse = await context.get("/api/v1/ledgers");
  if (!ledgersResponse.ok()) {
    const body = await ledgersResponse.text();
    throw new Error(`取账本列表没有成功：${ledgersResponse.status()} ${body}`);
  }
  const { currentLedgerId } = (await ledgersResponse.json()) as {
    currentLedgerId: string;
  };
  const response = await context.post(
    `/api/v1/ledgers/${currentLedgerId}/accounts`,
    { data: account },
  );
  if (!response.ok()) {
    const body = await response.text();
    throw new Error(`用接口建资金账户没有成功：${response.status()} ${body}`);
  }
  return (await response.json()) as { id: string };
}

/**
 * 端到端的界面定位辅助（F-002 遗留第 14 条、F-003 遗留第 17 条、F-004
 * 遗留第 17 条）：都按角色和可访问名取元素，不贴 antd 的内部结构——
 * 内部的类名升级时会一起碎。
 */

/**
 * 按可访问名选一个下拉的选项：Select 的输入框和 `Form.Item` 的 label 关联
 * 着（label 是可访问名）；点开输入框，读它的 `aria-controls` 拿到选项列表
 * 的 id（打开时才有），在那块列表里按可访问名点选项。`exact` 和
 * `getByRole` 的 `name` 的 exact 一样，传原调用处核对过的值。
 */
export async function selectOption(
  page: Page,
  label: string,
  option: string,
  { exact = false }: { exact?: boolean } = {},
): Promise<void> {
  const list = await openDropdown(page, label);
  await list.getByRole("option", { name: option, exact }).click();
}

/**
 * 多选的变体：逐个点选项（多选点完不收起），最后按 Escape 收起——和
 * 现有用例收起下拉的方式一致。
 */
export async function selectMultiOptions(
  page: Page,
  label: string,
  options: Array<{ name: string; exact?: boolean }>,
): Promise<void> {
  const list = await openDropdown(page, label);
  for (const { name, exact } of options) {
    await list.getByRole("option", { name, exact }).click();
  }
  await page.keyboard.press("Escape");
}

/** 打开按可访问名找到的下拉，返回选项所在的列表。 */
async function openDropdown(page: Page, label: string): Promise<Locator> {
  const combobox = page.getByRole("combobox", { name: label });
  await combobox.click();
  const listId = await combobox.getAttribute("aria-controls");
  if (listId === null) {
    throw new Error(`下拉“${label}”打开后没有 aria-controls，选不了选项`);
  }
  return page.locator(`#${listId}`);
}

/**
 * 点 antd 的按钮形态单选（`RadioGroup` 的 `optionType="button"`）：原生
 * input 是 0 尺寸、`pointer-events: none`，直接 `check()` 过不了可操作性
 * 检查；点包着它的 label（HTML 语义的关联——input 的可访问名就来自它，
 * 不是 antd 的内部结构）。
 */
export function radioOption(page: Page, name: string): Locator {
  return page.getByRole("radio", { name }).locator("xpath=ancestor::label");
}

/**
 * 列表里按名称找的一行：行的根在产品代码里带 `listitem` 的语义和以名称
 * 为可访问名（F-004 遗留第 17 条），按角色和可访问名取，`name` 精确匹配。
 * 行级的断言（余额、动作按钮）都圈在返回的这一行里做。
 */
export function listRow(scope: Locator | Page, name: string): Locator {
  return scope.getByRole("listitem", { name, exact: true });
}
