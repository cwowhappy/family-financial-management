import { expect, test } from "@playwright/test";
import {
  createAccountThroughApi,
  loginThroughApi,
  loginThroughUi,
  randomPassword,
  registrationInviteCode,
  registerThroughApi,
  registerThroughUi,
  uniqueUsername,
} from "./support";

/**
 * 记第一笔账、日常记账和转账的端到端用例（E2E-11 到 E2E-14）。
 *
 * 注册有每分钟 20 次的限流（跑端到端的环境调高了，失败的也计数）。
 * 这个文件每条用例自己注册一个账号，共 4 次；和 F-001 的用例合成一整套
 * 时本机共 8 次（auth.spec.ts 的 4 次 + 这里的 4 次），本机不重试；
 * 持续集成里 `retries: 1`，最坏 12 次，加 e2e_reset 的 1 次仍在 20 以内。
 * 四条用例互不共用账号，不在用例里为了取数据反复注册。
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
    await context.dispose();
  }
  return { username, password };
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
    await expect(page.getByText("970.00", { exact: true })).toBeVisible();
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
    // 按钮的原生 input 是 0 尺寸、透明的，点不到（见报告），点包着它的 label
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

    // 流水列表里点这一笔进详情，把金额改成 800
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page.getByText("共 1 笔")).toBeVisible();
    const entryRow = page.getByRole("link").filter({ hasText: "工资收入" });
    await entryRow.click();
    await page.getByLabel("金额").fill("800");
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
    await page.getByRole("button", { name: "删除" }).click();
    await page.getByRole("button", { name: "确认删除" }).click();
    await expect(page).toHaveURL(/\/transactions$/);
    await expect(page.getByText("还没有流水")).toBeVisible();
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

    // 回首页：现金 700.00、储蓄卡 500.00，合计仍是 1,200.00
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("现金账户余额合计 1,200.00")).toBeVisible();
    await expect(page.getByText("700.00", { exact: true })).toBeVisible();
    await expect(page.getByText("500.00", { exact: true })).toBeVisible();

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
