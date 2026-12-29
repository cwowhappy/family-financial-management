import { expect, test, type Locator, type Page } from "@playwright/test";
import {
  createAccountThroughApi,
  loginThroughApi,
  loginThroughUi,
  logoutThroughApi,
  randomPassword,
  registerThroughApi,
  uniqueUsername,
} from "./support";

/**
 * 分类管理、流水查找和流水筛选的端到端用例（E2E-15 到 E2E-17）。
 *
 * 注册缺省每分钟 5 次的限流（跑端到端的环境调到 40，失败的也计数）。这个
 * 文件的三条用例共用一次注册：标成串行（test.describe.configure）之后，
 * 一个 worker 里按次序跑，beforeAll 只注册一次；失败后整组一起重试，
 * beforeAll 在新的 worker 里再跑一遍，三条用例先后各失败一次时分组最多跑
 * 四遍，这一组最坏是 1 + 3 × 1 = 4 次（PR 里只跑 E2E-15 一条，重试加 1）。
 * 注册次数的预算：本机这个文件 1 次、带重试最坏 4 次；整套环境的总账
 * （PR 冒烟 12 次、最坏 21；合并后的全量 15 次、最坏 37）见
 * .github/workflows/ci.yml 的注释和 auth.spec.ts、accounts.spec.ts 的
 * 文件头。
 *
 * 三条用例经页面登录同一个账号（beforeAll 里经接口注册并建好两个资金
 * 账户：现金 1000、储蓄卡 200；E2E-16 只用到现金）。它们共用一个账本，
 * 所以 E2E-16 在结尾把自己记的流水删掉（用例表之外的一步清理）：不删的
 * 话 E2E-17 的合计（收入 500.00、支出 200.00）会把它算进去。造数用的
 * 会话用完就注销（照 accounts.spec.ts 的口径）。断言用户能看到的结果
 * （文字、金额、行数）；金额在页面上带千分位。
 */

/** 经接口造数用的地址：和 playwright.config.ts 的 baseURL 一致。 */
const apiBaseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

/**
 * 分类管理页里按名称精确定位的一行（Listy 的行容器类是 ant-listy-item，
 * 名称在一行的 span 里）。行里还有“预置”的标记和按钮的文字，按名称的
 * 精确匹配只命中一行。下级的名称前面带缩进（一级一个全角空格），文本
 * 匹配会把空白归一化，所以这里写裸的名称就够定位用；缩进本身另用原始
 * 的文本内容断言（E2E-15）。
 */
function categoryRow(page: Page, name: string): Locator {
  return page.locator(".ant-listy-item").filter({
    has: page.locator(`span:text-is("${name}")`),
  });
}

// 串行的含义和注册预算的算法见文件头：一条失败，整组在新 worker 里重跑。
test.describe.configure({ mode: "serial" });

test.describe("分类管理与流水查找（E2E-15 到 E2E-17）", () => {
  /** beforeAll 经接口注册的账号，三条用例各自经页面登录它。 */
  let credentials: { username: string; password: string };

  test.beforeAll(async () => {
    const username = uniqueUsername("e2e");
    const password = randomPassword();
    await registerThroughApi(apiBaseURL, { username, password });
    const context = await loginThroughApi(apiBaseURL, username, password);
    try {
      for (const account of [
        { name: "现金", openingBalance: "1000" },
        { name: "储蓄卡", openingBalance: "200" },
      ]) {
        await createAccountThroughApi(context, account);
      }
    } finally {
      // 会话用完就注销（照 accounts.spec.ts 的口径）；注销失败不掩盖造数的
      // 结果，上下文无论如何都要释放
      try {
        await logoutThroughApi(context);
      } catch {
        // 注销失败就让它过去，用例的结果不取决于这个会话的注销
      } finally {
        await context.dispose();
      }
    }
    credentials = { username, password };
  });

  test("新增下级分类、隐藏和取消隐藏（E2E-15）@smoke", async ({ page }) => {
    await page.goto("/login");
    await loginThroughUi(page, credentials.username, credentials.password);

    // 导航进“分类与标签”
    await page.getByRole("link", { name: "分类与标签" }).click();
    await expect(page).toHaveURL(/\/settings\/categories$/);
    await expect(page).toHaveTitle("分类与标签");

    // 新增分类：名称早茶，父分类选餐饮（类型用页面的默认值支出），保存
    await page.getByRole("link", { name: "新增分类" }).click();
    await page.getByLabel("名称").fill("早茶");
    await page.getByLabel("父分类").click();
    await page
      .locator("#parentId_list")
      .getByRole("option", { name: "餐饮", exact: true })
      .click();
    await page.getByRole("button", { name: "保存" }).click();

    // 回到管理页：早茶缩进一级、排在餐饮的下面（缩进是名称前面的全角空格）
    await expect(page).toHaveURL(/\/settings\/categories$/);
    const canyinRow = categoryRow(page, "餐饮");
    const zaochaRow = categoryRow(page, "早茶");
    await expect(canyinRow).toBeVisible();
    await expect(zaochaRow).toBeVisible();
    const canyinBox = await canyinRow.boundingBox();
    const zaochaBox = await zaochaRow.boundingBox();
    expect(
      canyinBox && zaochaBox && zaochaBox.y > canyinBox.y,
      "早茶的那一行要排在餐饮的下面",
    ).toBe(true);
    const zaochaName = await zaochaRow.getByText(/早茶/).textContent();
    expect(
      zaochaName?.startsWith("\u3000"),
      "早茶的名称要带着一级的缩进（全角空格）",
    ).toBe(true);

    // 隐藏预置分类宠物：先弹确认
    const chongwuRow = categoryRow(page, "宠物");
    await chongwuRow.getByRole("button", { name: "隐藏", exact: true }).click();
    await page.getByRole("button", { name: "确认隐藏" }).click();

    // 宠物从正常的列表消失，出现在“已隐藏（1）”一栏里
    await expect(
      page.getByRole("button", { name: "已隐藏（1）" }),
    ).toBeVisible();
    await expect(chongwuRow).not.toBeVisible();

    // 点开已隐藏一栏，取消隐藏（也先弹确认）
    await page.getByRole("button", { name: "已隐藏（1）" }).click();
    const hiddenRow = categoryRow(page, "宠物");
    await expect(hiddenRow).toBeVisible();
    await hiddenRow.getByRole("button", { name: "取消隐藏" }).click();
    await page.getByRole("button", { name: "确认取消隐藏" }).click();

    // 已隐藏一栏清空后整个收起来，宠物回到正常的列表
    await expect(page.getByRole("button", { name: /已隐藏/ })).toHaveCount(0);
    await expect(categoryRow(page, "宠物")).toBeVisible();
  });

  test("记错的一笔按关键词找到、改掉（E2E-16，操作流程 F-03 第 7 步）", async ({
    page,
  }) => {
    await page.goto("/login");
    await loginThroughUi(page, credentials.username, credentials.password);

    // 记一笔支出 30（分类餐饮，备注“记错了”），账户用默认的现金
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page.getByLabel("金额").fill("30");
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryId_list")
      .getByRole("option", { name: "餐饮", exact: true })
      .click();
    await page.getByLabel("备注").fill("记错了");
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 进流水，按关键词“记错”查询：地址带着条件和补出来的本月，
    // 列表里只有这一笔
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page).toHaveTitle("流水");
    await page.getByLabel("关键词").fill("记错");
    await page.getByRole("button", { name: "查询" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" &&
        url.searchParams.get("q") === "记错" &&
        url.searchParams.has("from") &&
        url.searchParams.has("to"),
      ),
    );
    await expect(page.getByText("共 1 笔")).toBeVisible();
    const entryRow = page.getByRole("link").filter({ hasText: "记错了" });
    await expect(entryRow).toContainText("30.00");

    // 从带条件的列表点进详情（行链接里带着 next）：备注显示在详情的字段里。
    // 地址先变、页面内容后换，下面按“金额”定位要精确匹配——列表页的筛选栏里
    // 也有带“金额”的输入框，子串匹配会落在旧页面上
    await entryRow.click();
    await expect(page).toHaveURL(/\/transactions\/[^/]+\?next=/);
    await expect(page.getByText("记错了")).toBeVisible();

    // 把金额改成 25 保存：应用自己回到带条件的列表，条件还在，这一笔是 25.00
    await page.getByLabel("金额", { exact: true }).fill("25");
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" &&
        url.searchParams.get("q") === "记错" &&
        url.searchParams.has("from") &&
        url.searchParams.has("to"),
      ),
    );
    await expect(
      page.getByRole("link").filter({ hasText: "记错了" }),
    ).toContainText("25.00");

    // 重置（用例表之外的一步：不清掉关键词的话就成了两个条件的组合查询）
    // 之后按分类“餐饮”查询：这一笔也在
    await page.getByRole("button", { name: "重置" }).click();
    await expect(page).toHaveURL(
      (url) => url.pathname === "/transactions" && url.search === "",
    );
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryIds_list")
      .getByRole("option", { name: "餐饮", exact: true })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "查询" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" &&
        url.searchParams.has("category") &&
        !url.searchParams.has("q"),
      ),
    );
    await expect(page.getByText("共 1 笔")).toBeVisible();
    const filteredRow = page.getByRole("link").filter({ hasText: "记错了" });
    await expect(filteredRow).toContainText("25.00");

    // 清理（用例表之外的一步，见文件头）：把这笔流水删掉，账本回到只有
    // 造数账户的状态，E2E-17 的合计才是它自己记的流水。删除之后应用回到
    // 带条件的列表，显示“没有找到符合条件的结果”
    await filteredRow.click();
    await expect(page).toHaveURL(/\/transactions\/[^/]+\?next=/);
    await page.getByRole("button", { name: "删除" }).click();
    await page.getByRole("button", { name: "确认删除" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" && url.searchParams.has("category"),
      ),
    );
    await expect(page.getByText("没有找到符合条件的结果")).toBeVisible();
  });

  test("流水的默认本月、合计、转账的正负和按类型筛选（E2E-17）", async ({
    page,
  }) => {
    await page.goto("/login");
    await loginThroughUi(page, credentials.username, credentials.password);

    // 记收入 500（工资收入，现金）：类型的切换点包着单选按钮的 label
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page
      .locator("label.ant-radio-button-wrapper", { hasText: "收入" })
      .click();
    await page.getByLabel("金额").fill("500");
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryId_list")
      .getByRole("option", { name: "工资收入", exact: true })
      .click();
    await page.getByLabel("资金账户").click();
    await page
      .locator("#accountId_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 记支出 200（餐饮，现金）：类型用页面的默认值支出
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await page.getByLabel("金额").fill("200");
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryId_list")
      .getByRole("option", { name: "餐饮", exact: true })
      .click();
    await page.getByLabel("资金账户").click();
    await page
      .locator("#accountId_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 转账 现金 → 储蓄卡 300（照 E2E-13 的写法：两个下拉的选项按字段限定）
    await page.getByRole("link", { name: "转账", exact: true }).click();
    await page.getByLabel("转出账户").click();
    await page
      .locator("#fromAccountId_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByLabel("转入账户").click();
    await page
      .locator("#toAccountId_list")
      .getByRole("option", { name: "储蓄卡", exact: true })
      .click();
    await page.getByLabel("金额").fill("300");
    await page.getByRole("button", { name: "保存" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 流水默认显示本月：合计收入 500.00、支出 200.00（转账不计）；
    // 没选账户时转账那一行是负数
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page).toHaveTitle("流水");
    await expect(page.getByText("收入合计 500.00")).toBeVisible();
    await expect(page.getByText("支出合计 200.00")).toBeVisible();
    await expect(page.getByText("共 3 笔")).toBeVisible();
    const transferRow = page
      .getByRole("link")
      .filter({ hasText: "现金 → 储蓄卡" });
    await expect(transferRow).toContainText("-300.00");

    // 账户选“储蓄卡”查询：只有转账这一笔，转入方是正数（不带加号）
    await page.getByLabel("资金账户").click();
    await page
      .locator("#accountIds_list")
      .getByRole("option", { name: "储蓄卡", exact: true })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "查询" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" && url.searchParams.has("accountId"),
      ),
    );
    await expect(page.getByText("共 1 笔")).toBeVisible();
    await expect(transferRow).toContainText("300.00");
    await expect(transferRow).not.toContainText("-300.00");
    await expect(transferRow).not.toContainText("+");
    await expect(
      page.getByRole("link").filter({ hasText: "工资收入" }),
    ).toHaveCount(0);

    // 重置后类型选“收入”查询：只有收入那一笔
    await page.getByRole("button", { name: "重置" }).click();
    await expect(page).toHaveURL(
      (url) => url.pathname === "/transactions" && url.search === "",
    );
    await page.getByLabel("交易类型").click();
    await page
      .locator("#types_list")
      .getByRole("option", { name: "收入", exact: true })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "查询" }).click();
    await expect(page).toHaveURL((url) =>
      Boolean(
        url.pathname === "/transactions" &&
        url.searchParams.get("type") === "INCOME",
      ),
    );
    await expect(page.getByText("共 1 笔")).toBeVisible();
    const incomeRow = page.getByRole("link").filter({ hasText: "工资收入" });
    await expect(incomeRow).toContainText("500.00");
    await expect(
      page.getByRole("link").filter({ hasText: "餐饮" }),
    ).toHaveCount(0);
    await expect(transferRow).toHaveCount(0);
  });
});
