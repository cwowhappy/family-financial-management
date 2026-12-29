import {
  expect,
  test,
  type Browser,
  type BrowserContext,
  type Locator,
  type Page,
} from "@playwright/test";
import {
  loginThroughApi,
  loginThroughUi,
  logoutThroughApi,
  randomPassword,
  registerThroughApi,
  uniqueUsername,
} from "./support";

/**
 * 多币种的端到端用例（E2E-21 到 E2E-23）。
 *
 * 注册缺省每分钟 5 次的限流（跑端到端的环境调到 40，失败的也计数）。这个
 * 文件的三条用例共用两个人：甲创建家庭“张家”（管理员），乙受邀请加入
 * （成员）。标成串行之后一个 worker 里按次序跑，beforeAll 只经接口注册
 * 2 次；失败后整组一起重试，beforeAll 在新的 worker 里再跑一遍，三条用例
 * 先后各失败一次时分组最多跑四遍，这一组最坏是 2 + 3 × 2 = 8 次（Task 14
 * 用一次故意失败的运行数过）。注册次数的预算：本机这个文件 2 次、带重试
 * 最坏 8 次；整套环境的总账（PR 冒烟 12 次、最坏 21；合并后的全量 15 次、
 * 最坏 37）见 .github/workflows/ci.yml 的注释和 auth.spec.ts、
 * accounts.spec.ts 的文件头。
 *
 * 登录的次数（跑端到端的环境调到 60）：beforeAll 经接口 2 次，页面上
 * E2E-21、E2E-22 各 1 次、E2E-23 甲乙各 1 次，一轮 6 次，带重试最坏四遍
 * 24 次。查看和接受邀请共用每分钟 10 次的限流：这个文件一轮只调 1 次
 * accept（不调 check，少一次是一次）。
 *
 * 环境用 fixed 汇率的替身（测试规范 4.3：自动化的测试不访问真实的外部
 * 服务；跑端到端的环境在 .env.ci 设 APP_EXCHANGE_PROVIDER=fixed）。固定表
 * 对人民币是 7.20（CNY→USD = 0.138889），对任何日期同一个值，三条用例的
 * 断言数值全部可算。
 *
 * 三条用例前后相接（E2E-22 接着 E2E-21 启用的美元，E2E-23 接着前两条的
 * 设置），每条给甲（E2E-23 还有乙）各开一个浏览器上下文、经登录页登录，
 * 用例结束把上下文关掉。舞台是 beforeAll 建的家庭账本“张家”——创建家庭、
 * 接受邀请之后当前账本都是它，E2E-21 的开头用页头断言钉住。断言用户能
 * 看到的结果（文字、金额、行数）。
 */

/** 经接口造数用的地址：和 playwright.config.ts 的 baseURL 一致。 */
const apiBaseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

/** 甲（管理员）和乙（受邀成员）的账号；昵称照 Person 的写法。 */
interface Person {
  username: string;
  password: string;
  nickname: string;
}

// 串行的含义和注册预算的算法见文件头：一条失败，整组在新 worker 里重跑。
test.describe.configure({ mode: "serial" });

test.describe("多币种（E2E-21 到 E2E-23）", () => {
  let admin: Person;
  let member: Person;

  test.beforeAll(async () => {
    // 前缀拼上时间戳和 4 位随机数不超过 32 个字符（FS-ACC-01）
    admin = {
      username: uniqueUsername("e2e_fx_a_"),
      password: randomPassword(),
      nickname: "端到端多币种甲",
    };
    member = {
      username: uniqueUsername("e2e_fx_b_"),
      password: randomPassword(),
      nickname: "端到端多币种乙",
    };
    await registerThroughApi(apiBaseURL, admin);
    await registerThroughApi(apiBaseURL, member);

    // 甲登录：创建家庭“张家”（当前账本随之切到家庭账本），再生成一条邀请。
    // 悬空的会话用完就注销（照 accounts.spec.ts 的口径）
    const adminContext = await loginThroughApi(
      apiBaseURL,
      admin.username,
      admin.password,
    );
    let inviteCode: string;
    try {
      const familyResponse = await adminContext.post("/api/v1/families", {
        data: { name: "张家" },
      });
      if (!familyResponse.ok()) {
        const body = await familyResponse.text();
        throw new Error(`创建家庭没有成功：${familyResponse.status()} ${body}`);
      }
      const invitationResponse = await adminContext.post(
        "/api/v1/families/current/invitations",
      );
      if (!invitationResponse.ok()) {
        const body = await invitationResponse.text();
        throw new Error(
          `生成邀请没有成功：${invitationResponse.status()} ${body}`,
        );
      }
      inviteCode = ((await invitationResponse.json()) as { code: string }).code;
    } finally {
      try {
        await logoutThroughApi(adminContext);
      } catch {
        // 注销失败就让它过去，beforeAll 的结果不取决于这个会话的注销
      }
      await adminContext.dispose();
    }

    // 乙登录：接受邀请并新建档案（正文必须带 newProfile，只带 code 是 422），
    // 当前账本随之切到家庭账本——三条用例的舞台就绪
    const memberContext = await loginThroughApi(
      apiBaseURL,
      member.username,
      member.password,
    );
    try {
      const acceptResponse = await memberContext.post(
        "/api/v1/invitations/accept",
        {
          data: { code: inviteCode, newProfile: { name: "小张" } },
        },
      );
      if (!acceptResponse.ok()) {
        const body = await acceptResponse.text();
        throw new Error(`接受邀请没有成功：${acceptResponse.status()} ${body}`);
      }
    } finally {
      try {
        await logoutThroughApi(memberContext);
      } catch {
        // 注销失败就让它过去，beforeAll 的结果不取决于这个会话的注销
      }
      await memberContext.dispose();
    }
  });

  /** 在新的浏览器上下文里经登录页登录（用例结束由调用处把上下文关掉）。 */
  async function loginInNewContext(
    browser: Browser,
    person: Person,
  ): Promise<{ context: BrowserContext; page: Page }> {
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto("/login");
    await loginThroughUi(page, person.username, person.password);
    return { context, page };
  }

  /**
   * 账户页（和首页共用 AccountListItem）里按名称精确定位的一行。行容器是
   * antd Listy 给每行的 div（类 ant-listy-item），名称绑在主要文字的精确
   * 匹配上——类型名是次要文字（E2E-21 的类型“现金”和账户名“现金”相同，
   * 不能命中次要点）；“现金”和“美元现金”互不为子串问题由 text-is 的
   * 精确匹配挡住。
   */
  function accountRow(page: Page, name: string): Locator {
    return page.locator(".ant-listy-item").filter({
      has: page.locator(
        `.ant-typography:not(.ant-typography-secondary):text-is("${name}")`,
      ),
    });
  }

  test("启用美元后记一笔外币消费，实扣的差额记手续费（E2E-21）@smoke", async ({
    browser,
  }) => {
    const session = await loginInNewContext(browser, admin);
    const page = session.page;

    // 舞台钉住：页头的切换器两项、当前是家庭账本“张家”
    const header = page.locator("header");
    await expect(header.getByText("张家（家庭）")).toBeVisible();
    await header.getByRole("combobox").click();
    await expect(page.getByRole("option", { name: "我的账本" })).toBeVisible();
    await expect(
      page.getByRole("option", { name: "张家（家庭）" }),
    ).toBeVisible();
    await page.keyboard.press("Escape");

    // 账户：新建人民币现金账户（币种用缺省的本位币），期初余额 1000.00
    await page.getByRole("link", { name: "账户", exact: true }).click();
    await expect(page).toHaveTitle("账户管理");
    await page.getByRole("link", { name: "添加账户" }).click();
    await page.getByLabel("名称").fill("现金");
    await page.getByLabel("类型").click();
    await page
      .locator("#type_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByLabel("期初余额").fill("1000.00");
    await page.getByRole("button", { name: /保\s*存/ }).click();
    await expect(page).toHaveURL(/\/accounts$/);
    await expect(accountRow(page, "现金")).toContainText("1,000.00");

    // 账本设置：勾上“美元 USD”保存（选项文案是币种名加代码），出现“已保存”；
    // 刷新后预选是人民币和美元
    await page.getByRole("link", { name: "账本设置", exact: true }).click();
    await expect(page).toHaveTitle("账本设置");
    await page.getByLabel("启用的币种").click();
    await page
      .locator("#enabledCurrencies_list")
      .getByRole("option", { name: "美元 USD" })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: /保\s*存/ }).click();
    await expect(page.getByText("已保存")).toBeVisible();
    await page.reload();
    await expect(page.getByText("人民币 CNY", { exact: true })).toBeVisible();
    await expect(page.getByText("美元 USD", { exact: true })).toBeVisible();

    // 记一笔（首页的入口）：支出、账户选“现金”、币种选“美元 USD”——启用
    // 之后下拉里才有它；金额的标题带上（USD）
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await page.getByRole("link", { name: "记一笔", exact: true }).click();
    await expect(page).toHaveTitle("记一笔");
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
    await page.getByLabel("币种").click();
    await page
      .locator("#currency_list")
      .getByRole("option", { name: "美元 USD" })
      .click();
    await page.getByLabel("金额（USD）").fill("100");

    // 汇率按交易日期带出（fixed 表 7.2），下方一行文字给折算金额；实扣预填
    // 折算的值，改成 720.50 后出现手续费的勾选框，勾上保存
    await expect(page.getByLabel("汇率")).toHaveValue("7.2");
    await expect(page.getByText("折算金额 720.00")).toBeVisible();
    const settled = page.getByLabel("实际扣款金额");
    await expect(settled).toHaveValue("720.00");
    await settled.fill("720.50");
    await page.getByLabel("把差额（0.50）记一笔手续费").check();
    await page.getByRole("button", { name: /保\s*存/ }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 流水（默认本月）：外币消费一笔（-100.00，下面两行是 100.00 USD 和
    // 720.50——带实扣的行按实扣算本位币金额）加手续费一笔 -0.50，支出合计
    // 带（CNY）的标注；按分类“手续费”筛选后只剩手续费那一笔
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page).toHaveTitle("流水");
    await expect(page.getByText("共 2 笔")).toBeVisible();
    const spendRow = page.getByRole("link").filter({ hasText: "100.00 USD" });
    await expect(spendRow.getByText("-100.00", { exact: true })).toBeVisible();
    await expect(spendRow).toContainText("720.50");
    const feeRow = page.getByRole("link").filter({ hasText: "手续费" });
    await expect(feeRow.getByText("-0.50", { exact: true })).toBeVisible();
    await expect(page.getByText("支出合计（CNY） 721.00")).toBeVisible();
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryIds_list")
      .getByRole("option", { name: "手续费", exact: true })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: /查\s*询/ }).click();
    await expect(
      page,
      // 筛选的条件写进地址、页码回到第 1 页（WEB-U21）
    ).toHaveURL(
      (url) =>
        url.pathname === "/transactions" && url.searchParams.has("category"),
    );
    await expect(page.getByText("共 1 笔")).toBeVisible();
    await expect(feeRow).toBeVisible();
    await expect(spendRow).toHaveCount(0);

    // 账户：现金的余额是 279.00（1000.00 − 720.50 − 0.50），本位币账户旁
    // 没有“≈”的折算行
    await page.getByRole("link", { name: "账户", exact: true }).click();
    await expect(page).toHaveTitle("账户管理");
    const cashRow = accountRow(page, "现金");
    await expect(cashRow).toContainText("279.00");
    await expect(cashRow.getByText("≈")).toHaveCount(0);

    // 首页：两项合计按本位币显示（标题带（CNY））
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await expect(
      page.getByText("现金账户余额合计（CNY） 279.00"),
    ).toBeVisible();
    await expect(page.getByText("信用账户欠款合计（CNY） 0.00")).toBeVisible();

    await session.context.close();
  });

  test("跨币种转账带出汇率和预览，汇兑损益挂在转入账户（E2E-22）", async ({
    browser,
  }) => {
    const session = await loginInNewContext(browser, admin);
    const page = session.page;
    await expect(
      page.locator("header").getByText("张家（家庭）"),
    ).toBeVisible();

    // 账户：新建美元现金账户（币种选 USD），期初余额 0
    await page.getByRole("link", { name: "账户", exact: true }).click();
    await expect(page).toHaveTitle("账户管理");
    await page.getByRole("link", { name: "添加账户" }).click();
    await page.getByLabel("名称").fill("美元现金");
    await page.getByLabel("类型").click();
    await page
      .locator("#type_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByLabel("币种").click();
    await page
      .locator("#currency_list")
      .getByRole("option", { name: "USD", exact: true })
      .click();
    await page.getByLabel("期初余额").fill("0");
    await page.getByRole("button", { name: /保\s*存/ }).click();
    await expect(page).toHaveURL(/\/accounts$/);
    await expect(accountRow(page, "美元现金")).toContainText("0.00");

    // 转账（首页的入口）：现金 → 美元现金 100；汇率带出 0.138889（CNY→USD
    // 是 1 ÷ 7.20），转入金额 13.89，下方预览两腿 100.00 / 100.01 和收益 0.01
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await page.getByRole("link", { name: "转账", exact: true }).click();
    await expect(page).toHaveTitle("转账");
    await page.getByLabel("转出账户").click();
    await page
      .locator("#fromAccountId_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    await page.getByLabel("转入账户").click();
    await page
      .locator("#toAccountId_list")
      .getByRole("option", { name: "美元现金", exact: true })
      .click();
    await page.getByLabel("金额", { exact: true }).fill("100");
    await expect(page.getByLabel("汇率")).toHaveValue("0.138889");
    await expect(page.getByLabel("转入金额")).toHaveValue("13.89");
    await expect(
      page.getByText("两条腿折算本位币 100.00 / 100.01"),
    ).toBeVisible();
    await expect(page.getByText("预计的汇兑损益：收益 0.01")).toBeVisible();
    await page.getByRole("button", { name: /保\s*存/ }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");

    // 流水：汇兑收益那一笔带类型标签、金额 0.01（损益行不加收支的正负号）、
    // 挂在美元现金名下；详情里有“关联转账”的链接、没有编辑入口；按分类
    // “汇兑收益”筛选后只剩它
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await expect(page).toHaveTitle("流水");
    const gainRow = page.getByRole("link").filter({ hasText: "汇兑收益" });
    await expect(gainRow.getByText("0.01", { exact: true })).toBeVisible();
    await expect(gainRow).toContainText("美元现金");
    await gainRow.click();
    await expect(page).toHaveURL(/\/transactions\/[^/?]+(\?.*)?$/);
    await expect(page.getByText("关联转账")).toBeVisible();
    await expect(page.getByRole("link", { name: "查看转账" })).toBeVisible();
    await expect(page.getByText("编辑流水")).toHaveCount(0);
    await page.getByRole("link", { name: "流水", exact: true }).click();
    await page.getByLabel("分类").click();
    await page
      .locator("#categoryIds_list")
      .getByRole("option", { name: "汇兑收益", exact: true })
      .click();
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: /查\s*询/ }).click();
    await expect(page.getByText("共 1 笔")).toBeVisible();
    await expect(gainRow).toBeVisible();

    // 账户：美元现金的余额是 13.89（汇兑损益不改余额），旁边有折算的
    // ≈ 100.01（13.89 × 7.20 = 100.008）和折算日期；人民币账户旁没有“≈”
    await page.getByRole("link", { name: "账户", exact: true }).click();
    await expect(page).toHaveTitle("账户管理");
    const usdRow = accountRow(page, "美元现金");
    await expect(usdRow).toContainText("13.89");
    await expect(usdRow).toContainText("≈ 100.01");
    // 折算日期是最近一个有汇率数据的日期，不钉具体值
    await expect(usdRow).toContainText(/按 \d{4}-\d{2}-\d{2} 的汇率/);
    await expect(accountRow(page, "现金").getByText("≈")).toHaveCount(0);

    // 首页：美元账户旁有折算的本位币金额，合计按本位币（转账后现金
    // 179.00 + 美元现金折算 100.01）
    await page.getByRole("link", { name: "首页", exact: true }).click();
    await expect(
      page.getByText("现金账户余额合计（CNY） 279.01"),
    ).toBeVisible();
    await expect(accountRow(page, "美元现金")).toContainText("≈ 100.01");

    await session.context.close();
  });

  test("管理员原样保存设置，成员看到只读的设置页（E2E-23）", async ({
    browser,
  }) => {
    const adminSession = await loginInNewContext(browser, admin);
    const adminPage = adminSession.page;

    // 甲：账本设置页——类型、名称、本位币是只读的文本行（页面上没有改
    // 它们的控件），启用的币种已是人民币和美元；原样点“保存”成功
    await adminPage
      .getByRole("link", { name: "账本设置", exact: true })
      .click();
    await expect(adminPage).toHaveTitle("账本设置");
    await expect(
      adminPage.getByText("家庭账本", { exact: true }),
    ).toBeVisible();
    await expect(adminPage.getByText("张家", { exact: true })).toBeVisible();
    await expect(adminPage.getByText("随家庭名称")).toBeVisible();
    await expect(adminPage.getByText("人民币（CNY）")).toBeVisible();
    await expect(adminPage.getByRole("textbox")).toHaveCount(0);
    await expect(
      adminPage.getByText("人民币 CNY", { exact: true }),
    ).toBeVisible();
    await expect(
      adminPage.getByText("美元 USD", { exact: true }),
    ).toBeVisible();
    await adminPage.getByRole("button", { name: /保\s*存/ }).click();
    await expect(adminPage.getByText("已保存")).toBeVisible();
    await expect(
      adminPage.getByText("家庭账本", { exact: true }),
    ).toBeVisible();
    await adminSession.context.close();

    // 乙：加入家庭之后当前账本是“张家”——成员能看到设置：类型、名称
    // （随家庭名称）、本位币和启用的币种都在，多选禁用、没有“保存”按钮
    const memberSession = await loginInNewContext(browser, member);
    const memberPage = memberSession.page;
    await expect(
      memberPage.locator("header").getByText("张家（家庭）"),
    ).toBeVisible();
    await memberPage
      .getByRole("link", { name: "账本设置", exact: true })
      .click();
    await expect(memberPage).toHaveTitle("账本设置");
    await expect(
      memberPage.getByText("家庭账本", { exact: true }),
    ).toBeVisible();
    await expect(memberPage.getByText("张家", { exact: true })).toBeVisible();
    await expect(memberPage.getByText("随家庭名称")).toBeVisible();
    await expect(memberPage.getByText("人民币（CNY）")).toBeVisible();
    await expect(
      memberPage.getByText("美元 USD", { exact: true }),
    ).toBeVisible();
    await expect(memberPage.getByLabel("启用的币种")).toBeDisabled();
    await expect(
      memberPage.getByRole("button", { name: /保\s*存/ }),
    ).toHaveCount(0);
    await memberSession.context.close();
  });
});
