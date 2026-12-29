import { expect, test, type Locator, type Page } from "@playwright/test";
import {
  createAccountThroughApi,
  loginThroughApi,
  loginThroughUi,
  logoutThroughApi,
  randomPassword,
  registrationInviteCode,
  registerThroughApi,
  registerThroughUi,
  uniqueUsername,
} from "./support";

/**
 * 记第一笔账、日常记账和转账的端到端用例（E2E-11 到 E2E-14）。
 *
 * 注册缺省每分钟 5 次的限流（跑端到端的环境调到 40，失败的也计数）。
 * 这个文件每条用例自己注册一个账号，共 4 次，互不共用，也不在用例里
 * 为了取数据反复注册。注册次数的预算（口径见 playwright.config.ts、
 * global-setup.ts、auth.spec.ts 和 .github/workflows/ci.yml）：
 * - 本机一整套 13 次（auth.spec.ts 的 4 次 + 这里的 4 次 +
 *   categories-and-search.spec.ts 的 1 次 + family.spec.ts 的 2 次 +
 *   multi-currency.spec.ts 的 2 次；globalSetup 的 1 次算在 auth 的
 *   4 次里），本机不重试；
 * - 持续集成设了 E2E_BASE_URL，globalSetup 注册两个账号（共用、接口用
 *   各 1 次），另有 e2e_reset 的 1 次：PR 只跑 @smoke 是 12 次，带重试
 *   最坏 21 次；合并后的全量是 15 次，带重试最坏 37 次，都在 40 以内
 *   （重试只加倍会注册的用例：E2E-02 加 1、E2E-03 加 2、本文件加 4；
 *   三个串行分组三条用例先后各失败一次时最多整组重跑三遍——
 *   categories-and-search.spec.ts 每遍加 1、最多加 3，family.spec.ts
 *   每遍加 2、最多加 6，multi-currency.spec.ts 每遍加 2、最多加 6；
 *   PR 里这三个分组各只跑一条 @smoke，重试各加 1、2、2）。
 *
 * E2E-11 照操作流程 F-01 从注册页走起；E2E-12 到 E2E-14 经接口注册并
 * 造数（registerThroughApi、createAccountThroughApi），页面上再登录
 * 同一个账号。断言用户能看到的结果（文字、余额、行数）。
 */

/** 经接口造数用的地址：和 playwright.config.ts 的 baseURL 一致。 */
const apiBaseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

/**
 * 经接口注册一个新账号并建好给定的资金账户，返回页面上登录要用的账号。
 * 请求上下文用完即释放。
 */
async function registerAndCreateAccounts(
  accounts: Array<{ name: string; openingBalance: string }>,
): Promise<{ username: string; password: string }> {
  const username = uniqueUsername("e2e");
  const password = randomPassword();
  await registerThroughApi(apiBaseURL, { username, password });
  const context = await loginThroughApi(apiBaseURL, username, password);
  try {
    for (const account of accounts) {
      await createAccountThroughApi(context, account);
    }
  } finally {
    // 会话用完就注销（照 auth.spec.ts 的口径）；注销失败不掩盖造数的
    // 结果，上下文无论如何都要释放
    try {
      await logoutThroughApi(context);
    } catch {
      // 注销失败就让它过去，用例的结果不取决于这个会话的注销
    } finally {
      await context.dispose();
    }
  }
  return { username, password };
}

/**
 * 首页账户列表的一行。行容器是 antd Listy 给每行的 div（类
 * ant-listy-item），行里是“名称、类型的中文名、余额”；类型的中文名可能
 * 和别的账户名相同（E2E-13 的两个账户都是储蓄卡，两行都有“储蓄卡”的
 * 字样），所以名称绑在主要文字的精确匹配上——类型名是次要文字（带
 * ant-typography-secondary），不会命中，余额的断言就落在这一个行里。
 */
function accountRow(page: Page, name: string): Locator {
  return page.locator(".ant-listy-item").filter({
    has: page.locator(
      `.ant-typography:not(.ant-typography-secondary):text-is("${name}")`,
    ),
  });
}

test.describe("记第一笔账（E2E-11，操作流程 F-01 第 4 到 6 步）", () => {
  test("注册后添加资金账户、记第一笔支出，首页的余额更新 @smoke", async ({
    page,
  }) => {
    const username = uniqueUsername("e2e");
    const password = randomPassword();
    await page.goto("/register");
    await registerThroughUi(page, username, password, registrationInviteCode());

    // 空账本的首页：提示先添加资金账户，从提示的链接去添加页
    await expect(
      page.getByText("还没有资金账户，请先添加资金账户"),
    ).toBeVisible();
    await page.getByRole("link", { name: "添加资金账户" }).click();

    // 名称“现金”、期初余额 1000（类型用页面的默认值），保存后到账户管理
    await page.getByLabel("名称").fill("现金");
    await page.getByLabel("期初余额").fill("1000");
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL(/\/accounts$/);
    await expect(page).toHaveTitle("账户管理");

    // 回首页，点“记一笔”：支出 30、分类“餐饮”，账户默认选“现金”
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page.getByLabel("金额").fill("30");
    await page.getByLabel("分类").click();
    await page.getByRole("option", { name: "餐饮" }).click();
    await page.getByRole("button", { name: "保存" }).click();

    // 回到首页：合计是 970.00，现金那一行的余额也是 970.00
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("现金账户余额合计 970.00")).toBeVisible();
    await expect(page.getByText("信用账户欠款合计 0.00")).toBeVisible();
    await expect(accountRow(page, "现金")).toContainText("970.00");
  });
});

test.describe("日常记账（E2E-12，操作流程 F-03）", () => {
  test("记收入、改金额、删除之后余额跟着变", async ({ page }) => {
    const { username, password } = await registerAndCreateAccounts([
      { name: "现金", openingBalance: "1000" },
    ]);
    await page.goto("/login");
    await loginThroughUi(page, username, password);

    // 记一笔收入 500（分类“工资收入”），账户默认选“现金”。类型的单选
    // 按钮的原生 input 是 0 尺寸、透明的，点不到，点包着它的 label
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page
      .locator("label.ant-radio-button-wrapper", { hasText: "收入" })
      .click();
    await page.getByLabel("金额").fill("500");
    await page.getByLabel("分类").click();
    await page.getByRole("option", { name: "工资收入" }).click();
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("现金账户余额合计 1,500.00")).toBeVisible();

    // 流水列表里点这一笔进详情，先只改备注保存一次：接口从数据库读出的
    // 金额带着列的小数位（这里是 "500.0000"），不改金额直接保存也要能过
    // 表单自己的“小数最多两位”的校验（真实浏览器里发现的缺陷）
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page.getByText("共 1 笔")).toBeVisible();
    const entryRow = page.getByRole("link").filter({ hasText: "工资收入" });
    await entryRow.click();
    await expect(page).toHaveURL(/\/transactions\/[^/?]+(\?.*)?$/);
    await page.getByLabel("备注").fill("改过备注");
    await page.getByRole("button", { name: "保存" }).click();

    // 回到流水：这一行的备注变了，金额还是原来的 500.00
    await expect(page).toHaveURL(/\/transactions$/);
    const savedRow = page.getByRole("link").filter({ hasText: "工资收入" });
    await expect(savedRow).toContainText("改过备注");
    await expect(savedRow).toContainText("500.00");

    // 再进详情，把金额改成 800。地址先变、页面内容后换，按“金额”定位要
    // 精确匹配：流水页的筛选栏（F-003）里也有带“金额”的输入框，子串匹配
    // 会落在旧页面上
    await savedRow.click();
    await expect(page).toHaveURL(/\/transactions\/[^/?]+(\?.*)?$/);
    await page.getByLabel("金额", { exact: true }).fill("800");
    await page.getByRole("button", { name: "保存" }).click();

    // 流水里这一行是 800.00，首页的合计是 1,800.00
    await expect(page).toHaveURL(/\/transactions$/);
    await expect(
      page.getByRole("link").filter({ hasText: "工资收入" }),
    ).toContainText("800.00");
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await expect(page.getByText("现金账户余额合计 1,800.00")).toBeVisible();

    // 再进详情点“删除”，确认后列表里没有这一笔，余额回到 1000.00
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await page.getByRole("link").filter({ hasText: "工资收入" }).click();
    await expect(page).toHaveURL(/\/transactions\/[^/?]+(\?.*)?$/);
    await page.getByRole("button", { name: "删除" }).click();
    await page.getByRole("button", { name: "确认删除" }).click();
    await expect(page).toHaveURL(/\/transactions$/);
    // 流水页默认只显示本月（F-003），这个月没有流水时的空态
    await expect(page.getByText("本月还没有流水")).toBeVisible();
    await expect(
      page.getByRole("link").filter({ hasText: "工资收入" }),
    ).toHaveCount(0);
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await expect(page.getByText("现金账户余额合计 1,000.00")).toBeVisible();
  });
});

test.describe("转账（E2E-13，操作流程 F-04）", () => {
  test("两个现金账户之间转账，两个余额同时更新", async ({ page }) => {
    const { username, password } = await registerAndCreateAccounts([
      { name: "现金", openingBalance: "1000" },
      { name: "储蓄卡", openingBalance: "200" },
    ]);
    await page.goto("/login");
    await loginThroughUi(page, username, password);

    // 首页点“转账”：转出现金、转入储蓄卡、金额 300。这一页有两个下拉，
    // 选完转出账户后它的选项列表还留在页面里，按字段把选项限定在打开的
    // 那个列表里（下拉的列表 id 是输入框的 id 加 _list）
    await page.getByRole("link", { name: "转账", exact: true }).click();
    await page.getByLabel("转出账户").click();
    await page
      .locator("#fromAccountId_list")
      .getByRole("option", { name: "现金" })
      .click();
    await page.getByLabel("转入账户").click();
    await page
      .locator("#toAccountId_list")
      .getByRole("option", { name: "储蓄卡" })
      .click();
    await page.getByLabel("金额").fill("300");
    await page.getByRole("button", { name: "保存" }).click();

    // 回首页：现金那一行是 700.00、储蓄卡那一行是 500.00，合计仍是 1,200.00
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("现金账户余额合计 1,200.00")).toBeVisible();
    await expect(accountRow(page, "现金")).toContainText("700.00");
    await expect(accountRow(page, "储蓄卡")).toContainText("500.00");

    // 全部流水里有一条转账：现金 → 储蓄卡 -300.00
    await page.getByRole("link", { name: "全部流水" }).click();
    await expect(page.getByText("共 1 笔")).toBeVisible();
    await expect(
      page.getByRole("link").filter({ hasText: "现金 → 储蓄卡" }),
    ).toContainText("-300.00");
  });
});

test.describe("本金的标记（E2E-14）", () => {
  test("用带本金往来标记的分类记收入，流水里这一笔带“本金”", async ({
    page,
  }) => {
    const { username, password } = await registerAndCreateAccounts([
      { name: "现金", openingBalance: "0" },
    ]);
    await page.goto("/login");
    await loginThroughUi(page, username, password);

    // 记一笔收入 200，分类“收回借款”（带本金往来标记）；类型切换照
    // E2E-12 的写法点 label
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page
      .locator("label.ant-radio-button-wrapper", { hasText: "收入" })
      .click();
    await page.getByLabel("金额").fill("200");
    await page.getByLabel("分类").click();
    await page.getByRole("option", { name: "收回借款" }).click();
    await page.getByRole("button", { name: "保存" }).click();

    // 首页点“全部流水”：这一行带“本金”的标记
    await page.getByRole("link", { name: "全部流水" }).click();
    const entryRow = page.getByRole("link").filter({ hasText: "收回借款" });
    await expect(entryRow).toContainText("本金");
    await expect(entryRow).toContainText("200.00");
  });
});
