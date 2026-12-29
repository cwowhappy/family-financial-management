import {
  expect,
  test,
  type Browser,
  type BrowserContext,
  type Locator,
  type Page,
} from "@playwright/test";
import {
  loginThroughUi,
  randomPassword,
  registerThroughApi,
  uniqueUsername,
} from "./support";

/**
 * 家庭与成员的端到端用例（E2E-18 到 E2E-20）。
 *
 * 注册缺省每分钟 5 次的限流（跑端到端的环境调到 40，失败的也计数）。这个
 * 文件的三条用例共用两个人：甲创建家庭，乙三次受邀请加入。标成串行之后
 * 一个 worker 里按次序跑，beforeAll 只经接口注册 2 次；失败后整组一起重试，
 * beforeAll 在新的 worker 里再跑一遍（Task 17 用一次故意失败的运行数过），
 * 三条用例先后各失败一次时分组最多跑四遍，这一组最坏是 2 + 3 × 2 = 8 次
 * （PR 里只跑 E2E-18 一条，重试加 2）。
 * 注册次数的预算：本机这个文件 2 次、带重试最坏 8 次；整套环境的总账
 * （PR 冒烟 12 次、最坏 21；合并后的全量 15 次、最坏 37）见
 * .github/workflows/ci.yml 的注释和 auth.spec.ts、accounts.spec.ts 的文件头。
 *
 * 三条用例前后相接（E2E-19 接着 E2E-18 里乙退出后的家庭，E2E-20 接着
 * E2E-19 里乙被移除后的家庭），每条给甲、乙各开一个浏览器上下文（甲经
 * 登录页登录；乙先在没登录的上下文里打开邀请链接，验证回跳带着 code），
 * 用例结束把上下文关掉。断言用户能看到的结果（文字、行数、地址栏）。
 *
 * 查看和接受邀请共用每分钟 10 次的限流（决策 13，失败的也计数）：每条用例
 * 调 1 次 check、1 次 accept，一轮分组共 6 次；分组带重试整组重跑时，两遍
 * 分组的 12 次落进同一个 60 秒的窗口就超过默认的 10 次（Task 17 量注册次数
 * 的运行里，重跑那一遍的 E2E-20 就被这个限流挡过一次），跑端到端的环境把
 * 它调到 30（APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE）。登录的限流（默认
 * 每分钟 20 次）在同一类场景下也没余量——全套一轮约 28 次登录（F-005 的
 * Task 14 实测，带重试最坏约 50 次）——跑端到端的环境调到 60
 * （APP_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE，数字的来源见 ci.yml 的注释）。
 * 两处的设置见 .github/workflows/ci.yml 和 deploy/compose.yaml 的注释。
 */

/** 经接口造数用的地址：和 playwright.config.ts 的 baseURL 一致。 */
const apiBaseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

/** 甲（管理员）和乙（受邀成员）的账号；昵称出现在成员列表和转让的下拉里。 */
interface Person {
  username: string;
  password: string;
  nickname: string;
}

// 串行的含义和注册预算的算法见文件头：一条失败，整组在新 worker 里重跑。
test.describe.configure({ mode: "serial" });

test.describe("家庭与成员（E2E-18 到 E2E-20）", () => {
  let admin: Person;
  let member: Person;

  test.beforeAll(async () => {
    // 前缀拼上时间戳和 4 位随机数不超过 32 个字符（FS-ACC-01）
    admin = {
      username: uniqueUsername("e2e_family_a_"),
      password: randomPassword(),
      nickname: "端到端家庭甲",
    };
    member = {
      username: uniqueUsername("e2e_family_b_"),
      password: randomPassword(),
      nickname: "端到端家庭乙",
    };
    await registerThroughApi(apiBaseURL, admin);
    await registerThroughApi(apiBaseURL, member);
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
   * 没登录的上下文打开邀请链接：转到登录页（next 带着邀请码），登录之后
   * 回到加入页、邀请码还在地址里（不用重输）。返回上下文和加入页的页面。
   */
  async function openInvitationAndLogin(
    browser: Browser,
    inviteUrl: string,
    person: Person,
  ): Promise<{ context: BrowserContext; page: Page }> {
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto(inviteUrl);
    await expect(page).toHaveURL(/\/login\?next=%2Fjoin%3Fcode%3D[A-Z0-9]{8}$/);
    await loginThroughUi(page, person.username, person.password);
    await expect(page).toHaveURL(/\/join\?code=[A-Z0-9]{8}$/);
    return { context, page };
  }

  /**
   * 在家庭页点“生成邀请”，等邀请链接水合成完整地址再读出来（服务端渲染
   * 的 HTML 里是相对地址）。返回邀请链接。
   */
  async function issueInvitationAndReadLink(page: Page): Promise<string> {
    await page.getByRole("button", { name: "生成邀请" }).click();
    const link = page.getByText(/\/join\?code=/);
    await expect(link).toHaveText(/^http:\/\/\S+\/join\?code=[A-Z0-9]{8}$/);
    return (await link.textContent())!;
  }

  /** 受邀请的人绑定档案 小张 加入，回到首页并看到“已加入 张家”。 */
  async function joinByExistingProfile(page: Page): Promise<void> {
    // 加入页：家庭名称和有效期至（核对是客户端挂载后的请求，等它完成）
    await expect(page.getByText("张家", { exact: true })).toBeVisible();
    await expect(page.getByText(/有效期至：/)).toBeVisible();
    await page.getByLabel("档案", { exact: true }).click();
    await page
      .locator("#profileId_list")
      .getByRole("option", { name: "小张" })
      .click();
    await page.getByRole("button", { name: /加\s*入/ }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("已加入 张家")).toBeVisible();
    await expect(
      page.locator("header").getByText("张家（家庭）"),
    ).toBeVisible();
  }

  /**
   * 家庭页“成员”卡里某个人的一行。“成员档案”卡的行也带绑定的成员昵称，
   * 两份列表都是 Listy 的行，用卡片的标题把“成员”和“成员档案”分开。
   */
  function memberListRow(page: Page, person: Person): Locator {
    const memberCard = page.locator(".ant-card").filter({
      has: page.locator(".ant-card-head-title").filter({ hasText: /^成员$/ }),
    });
    return memberCard
      .locator(".ant-listy-item")
      .filter({ hasText: person.nickname });
  }

  test("创建家庭、登记档案、生成邀请，成员加入后退出（E2E-18）@smoke", async ({
    browser,
  }) => {
    const adminSession = await loginInNewContext(browser, admin);
    const adminPage = adminSession.page;

    // 甲：导航点“家庭”，填“张家”创建
    await adminPage.getByRole("link", { name: "家庭", exact: true }).click();
    await expect(adminPage).toHaveTitle("家庭");
    await adminPage.getByLabel("家庭名称").fill("张家");
    await adminPage.getByRole("button", { name: /创\s*建/ }).click();

    // 页头是切换器：两项（个人账本、张家），当前是“张家”；家庭页显示“成员 1 / 10”
    const adminHeader = adminPage.locator("header");
    await expect(adminHeader.getByText("张家（家庭）")).toBeVisible();
    await adminHeader.getByRole("combobox").click();
    await expect(
      adminPage.getByRole("option", { name: "我的账本" }),
    ).toBeVisible();
    await expect(
      adminPage.getByRole("option", { name: "张家（家庭）" }),
    ).toBeVisible();
    await adminPage.keyboard.press("Escape");
    await expect(adminPage.getByText("成员 1 / 10")).toBeVisible();

    // 在“成员档案”里新增 小张（关系选“子女”）
    await adminPage.getByRole("button", { name: "新增档案" }).click();
    await adminPage.getByLabel("姓名").fill("小张");
    await adminPage.getByLabel("与本人关系").click();
    await adminPage
      .locator("#relationship_list")
      .getByRole("option", { name: "子女", exact: true })
      .click();
    await adminPage.getByRole("button", { name: /保\s*存/ }).click();
    await expect(adminPage.getByText("小张", { exact: true })).toBeVisible();

    // 点“生成邀请”，读出邀请链接（二维码扫不了，从页面上把链接读出来）；
    // 邀请码显示成 4 位一组
    const inviteUrl = await issueInvitationAndReadLink(adminPage);
    await expect(
      adminPage.getByText(/^[A-Z0-9]{4}-[A-Z0-9]{4}$/),
    ).toBeVisible();

    // 乙：在没登录的上下文里打开链接，被转到登录页，登录后回到加入页
    const guest = await openInvitationAndLogin(browser, inviteUrl, member);
    const guestPage = guest.page;
    await joinByExistingProfile(guestPage);

    // 乙在“账户”里添加 现金（加入后当前账本是家庭账本，账户建在家庭账本里）
    await guestPage.getByRole("link", { name: "账户", exact: true }).click();
    await expect(guestPage).toHaveTitle("账户管理");
    await guestPage.getByRole("button", { name: "添加账户" }).click();
    await guestPage.getByLabel("名称").fill("现金");
    await guestPage.getByLabel("期初余额").fill("1000");
    await guestPage.getByRole("button", { name: /保\s*存/ }).click();
    await expect(guestPage).toHaveURL(/\/accounts$/);
    await expect(
      guestPage.locator(".ant-listy-item").filter({ hasText: "现金" }),
    ).toBeVisible();

    // 甲：回“家庭”看成员——多了一行 小张（昵称是乙的）
    await adminPage.goto("/family");
    await expect(memberListRow(adminPage, member)).toContainText("小张");
    await expect(adminPage.getByText("成员 2 / 10")).toBeVisible();

    // 乙：回“家庭”点“退出家庭”并确认
    await guestPage.goto("/family");
    await guestPage.getByRole("button", { name: "退出家庭" }).click();
    await guestPage.getByRole("button", { name: "确认退出" }).click();

    // 乙退出后页头的切换器消失，页头只有个人账本的名称
    const guestHeader = guestPage.locator("header");
    await expect(guestHeader.getByRole("combobox")).toHaveCount(0);
    await expect(guestHeader.getByText("我的账本")).toBeVisible();
    await expect(guestPage.getByText("创建家庭")).toBeVisible();

    await guest.context.close();
    await adminSession.context.close();
  });

  test("成员再次加入、按成员筛选，移除后回退到个人账本（E2E-19）", async ({
    browser,
  }) => {
    const adminSession = await loginInNewContext(browser, admin);
    const adminPage = adminSession.page;

    // 甲：家庭页点“生成邀请”——上次的邀请已经用过，页面上是“生成邀请”
    // 而不是“重新生成”
    await adminPage.goto("/family");
    await expect(
      adminPage.getByRole("button", { name: "生成邀请" }),
    ).toBeVisible();
    await expect(
      adminPage.getByRole("button", { name: "重新生成" }),
    ).toHaveCount(0);
    const inviteUrl = await issueInvitationAndReadLink(adminPage);

    // 乙：打开链接（没登录的上下文，走一遍回跳），绑定 小张 加入
    const guest = await openInvitationAndLogin(browser, inviteUrl, member);
    const guestPage = guest.page;
    await joinByExistingProfile(guestPage);

    // 乙在“记一笔”里记支出 30（成员不改——下拉预选着乙绑定的 小张）
    await guestPage.getByRole("link", { name: "记一笔", exact: true }).click();
    await guestPage.getByLabel("金额").fill("30");
    await guestPage.getByLabel("分类").click();
    await guestPage
      .locator("#categoryId_list")
      .getByRole("option", { name: "餐饮", exact: true })
      .click();
    await guestPage.getByLabel("资金账户").click();
    await guestPage
      .locator("#accountId_list")
      .getByRole("option", { name: "现金", exact: true })
      .click();
    const memberSelect = guestPage
      .locator(".ant-select")
      .filter({ has: guestPage.locator("#memberProfileId") });
    await expect(memberSelect).toContainText("小张");
    await guestPage.getByRole("button", { name: /保\s*存/ }).click();
    await expect(guestPage).toHaveURL((url) => url.pathname === "/");

    // 甲：在“流水”里按成员“小张”筛选——地址带 member=，列表里只有这一笔、
    // 行上显示“小张”
    await adminPage.getByRole("link", { name: "流水", exact: true }).click();
    await expect(adminPage).toHaveTitle("流水");
    await adminPage.getByLabel("成员").click();
    await adminPage
      .locator("#memberProfileIds_list")
      .getByRole("option", { name: "小张" })
      .click();
    await adminPage.keyboard.press("Escape");
    await adminPage.getByRole("button", { name: /查\s*询/ }).click();
    await expect(adminPage).toHaveURL(
      (url) =>
        url.pathname === "/transactions" && url.searchParams.has("member"),
    );
    await expect(adminPage.getByText("共 1 笔")).toBeVisible();
    const entryRow = adminPage.getByRole("link").filter({ hasText: "小张" });
    await expect(entryRow).toContainText("30.00");

    // 甲：回家庭页移除 乙 并确认
    await adminPage.goto("/family");
    await memberListRow(adminPage, member)
      .getByRole("button", { name: /移\s*除/ })
      .click();
    await adminPage.getByRole("button", { name: "确认移除" }).click();

    // 乙：点导航“流水”——提示一次“家庭账本已无法访问，已切换到个人账本”，
    // 页面是个人账本的流水（没有这一笔），页头的切换器消失
    await guestPage.getByRole("link", { name: "流水", exact: true }).click();
    const fallbackNotice =
      guestPage.getByText("家庭账本已无法访问，已切换到个人账本");
    await expect(fallbackNotice).toBeVisible();
    const guestHeader = guestPage.locator("header");
    await expect(guestHeader.getByRole("combobox")).toHaveCount(0);
    await expect(guestHeader.getByText("我的账本")).toBeVisible();
    await expect(guestPage.getByText("本月还没有流水")).toBeVisible();
    await expect(
      guestPage.getByRole("link").filter({ hasText: "小张" }),
    ).toHaveCount(0);

    // 等提示自动关掉（提示出现的同时把记住的账本改回了个人账本），再刷新
    // 才不会撞上还没完成的切换
    await expect(fallbackNotice).toBeHidden();

    // 乙：刷新之后不再提示
    await guestPage.reload();
    await expect(guestPage).toHaveTitle("流水");
    await expect(fallbackNotice).toBeHidden();

    await guest.context.close();
    await adminSession.context.close();
  });

  test("成员第三次加入、转让管理员、退出和解散（E2E-20）", async ({
    browser,
  }) => {
    const adminSession = await loginInNewContext(browser, admin);
    const adminPage = adminSession.page;

    // 甲：家庭页点“生成邀请”（乙被移除时邀请已失效，页面上是“生成邀请”）
    await adminPage.goto("/family");
    const inviteUrl = await issueInvitationAndReadLink(adminPage);

    // 乙：打开链接，选“新建档案”填“李四”，点“加入”
    const guest = await openInvitationAndLogin(browser, inviteUrl, member);
    const guestPage = guest.page;
    await expect(guestPage.getByText("张家", { exact: true })).toBeVisible();
    await guestPage.getByRole("radio", { name: "新建档案" }).check();
    // 新建档案的姓名预填的是乙的昵称（FS-ACC-04），用例填 李四
    await guestPage.getByLabel("姓名").fill("李四");
    await guestPage.getByRole("button", { name: /加\s*入/ }).click();
    await expect(guestPage).toHaveURL((url) => url.pathname === "/");
    await expect(guestPage.getByText("已加入 张家")).toBeVisible();

    // 甲：家庭页把管理员转给 乙 并确认
    await adminPage.goto("/family");
    await adminPage.getByLabel("新管理员").click();
    await adminPage
      .locator("#membershipId_list")
      .getByRole("option", { name: member.nickname })
      .click();
    await adminPage.getByRole("button", { name: "确认转让" }).click();

    // 转让后甲的家庭页显示“我是成员”，“退出家庭”出现
    await expect(adminPage.getByText("我是成员")).toBeVisible();

    // 甲：点“退出家庭”并确认——页头的切换器消失
    await adminPage.getByRole("button", { name: "退出家庭" }).click();
    await adminPage.getByRole("button", { name: "确认退出" }).click();
    const adminHeader = adminPage.locator("header");
    await expect(adminHeader.getByRole("combobox")).toHaveCount(0);
    await expect(adminHeader.getByText("我的账本")).toBeVisible();

    // 乙：家庭页显示“我是管理员”，点“解散家庭”，输入“张家”后确认
    await guestPage.goto("/family");
    await expect(guestPage.getByText("我是管理员")).toBeVisible();
    await guestPage.getByLabel("家庭名称").fill("张家");
    await guestPage.getByRole("button", { name: "确认解散" }).click();

    // 解散后乙的页头的切换器也消失
    const guestHeader = guestPage.locator("header");
    await expect(guestHeader.getByRole("combobox")).toHaveCount(0);
    await expect(guestHeader.getByText("我的账本")).toBeVisible();

    // 两人各自看首页：都是各自的个人账本
    await adminPage.goto("/");
    await expect(adminPage.getByText("个人账本")).toBeVisible();
    await expect(adminPage.locator("header").getByRole("combobox")).toHaveCount(
      0,
    );
    await guestPage.goto("/");
    await expect(guestPage.getByText("个人账本")).toBeVisible();
    await expect(guestPage.locator("header").getByRole("combobox")).toHaveCount(
      0,
    );

    // 乙再打开“家庭”：是“创建家庭”和“凭邀请码加入”
    await guestPage.goto("/family");
    await expect(guestPage.getByText("创建家庭")).toBeVisible();
    await expect(guestPage.getByText("凭邀请码加入")).toBeVisible();

    await guest.context.close();
    await adminSession.context.close();
  });
});
