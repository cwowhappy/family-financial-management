import { expect, test } from "@playwright/test";
import {
  loginThroughApi,
  loginThroughUi,
  logoutThroughApi,
  randomPassword,
  readApiAccount,
  readSharedAccount,
  registrationInviteCode,
  registerThroughUi,
  uniqueUsername,
  type SharedAccount,
} from "./support";

/**
 * 注册登录与个人账本的端到端用例（E2E-02 到 E2E-08、E2E-10）。
 *
 * 注册有每分钟 5 次的限流（设计 5.2），失败的也计数。这个文件的注册次数：
 * 本机共 4 次——E2E-02 一次、E2E-03 两次（失败的邀请码也计一次）、共用账号
 * 由 globalSetup 注册一次；经反向代理的整套环境上 globalSetup 还会注册接口
 * 用的账号（E2E-09、E2E-10 用），共 5 次；`accounts.spec.ts` 的四条用例
 * （E2E-11 到 E2E-14）各再注册一次，`categories-and-search.spec.ts` 的
 * 三条共用一次，`family.spec.ts` 的三条共用两次，`multi-currency.spec.ts`
 * 的三条共用两次，`account-security.spec.ts` 的一条串行分组共用一次。
 * 整套环境的预算（PR 冒烟 12 次、带重试最坏 21 次；合并后
 * 的全量 16 次、最坏 39 次；限流已调到 45）
 * 见 `.github/workflows/ci.yml` 的注释和 `accounts.spec.ts` 的文件头。
 * 同一账号连续 5 次登录失败会锁定 15 分钟，所以这里没有反复登录失败的用例。
 */

test.describe("注册", () => {
  test("注册后自动登录进入首页 @smoke", async ({ page }) => {
    // 没有登录打开首页，被送到登录页（设计 4.4）
    await page.goto("/");
    await expect(page).toHaveURL(/\/login/);
    await page.getByRole("link", { name: "注册" }).click();

    const username = uniqueUsername("e2e");
    const password = randomPassword();
    // 表格的步骤里有“填昵称”，昵称是选填的，传一个
    await registerThroughUi(
      page,
      username,
      password,
      registrationInviteCode(),
      "端到端的昵称",
    );

    // 进入首页：个人账本的默认名称是“我的账本”，本位币是 CNY。
    // 页头也显示账本名称，断言限定在主内容区
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByRole("main").getByText("我的账本")).toBeVisible();
    await expect(page.getByRole("main").getByText("CNY")).toBeVisible();

    // 不在浏览器里存东西（安全与隐私规范第 5 章第 5 条）：两个 storage 都是空的
    const storageCounts = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageCounts.local).toBe(0);
    expect(storageCounts.session).toBe(0);
  });

  test("邀请码填错后可以重新输入 @smoke", async ({ page }) => {
    await page.goto("/register");
    const username = uniqueUsername("e2e");
    const password = randomPassword();
    await page.getByLabel("注册邀请码").fill("不存在的邀请码");
    await page.getByLabel("用户名").fill(username);
    await page.getByLabel("密码", { exact: true }).fill(password);
    await page.getByLabel("确认密码").fill(password);
    await page.getByRole("button", { name: /注\s*册/ }).click();

    // 接口返回的说明显示在表单上方，已填的内容还在（用户名和密码都是）
    await expect(page.getByText("注册邀请码不正确")).toBeVisible();
    await expect(page.getByLabel("用户名")).toHaveValue(username);
    await expect(page.getByLabel("密码", { exact: true })).toHaveValue(
      password,
    );

    // 改成对的邀请码再提交，进入首页（断言限定在主内容区，页头也显示账本名称）
    await registerThroughUi(page, username, password, registrationInviteCode());
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByRole("main").getByText("我的账本")).toBeVisible();
  });
});

test.describe("共用账号的会话", () => {
  // E2E-04 和 E2E-06 用同一个账号，不能并行：E2E-06 结束“另一个会话”时
  // 这个账号应当只有它自己的两个会话，否则会把别的用例踢下线
  test.describe.configure({ mode: "serial" });

  let account: SharedAccount;
  test.beforeAll(() => {
    account = readSharedAccount();
  });

  test("未登录打开设置页，登录后回到设置页；退出后看不到内容", async ({
    page,
  }) => {
    await page.goto("/settings/account");
    // 服务端保护：被送到登录页，带上来之前要去的页面
    await expect(page).toHaveURL(/\/login\?next=%2Fsettings%2Faccount/);

    await loginThroughUi(page, account.username, account.password);
    await expect(page).toHaveURL(/\/settings\/account/);
    await expect(page.getByRole("heading", { name: "账号安全" })).toBeVisible();
    await expect(page.getByText("当前设备")).toBeVisible();

    // 从用户菜单退出（antd 的 Dropdown，菜单项渲染在 portal 里）
    await page.getByRole("button", { name: account.nickname }).click();
    await page.getByRole("menuitem", { name: "退出登录" }).click();
    await expect(page).toHaveURL(/\/login/);

    // 退出后再打开设置页：被送到登录页，看不到任何内容
    await page.goto("/settings/account");
    await expect(page).toHaveURL(/\/login/);
    await expect(
      page.getByRole("heading", { name: "账号安全" }),
    ).not.toBeVisible();
  });

  test("在两个浏览器里登录，结束另一个会话", async ({ browser, page }) => {
    // 第一个浏览器上下文：登录
    await page.goto("/");
    await loginThroughUi(page, account.username, account.password);

    // 第二个浏览器上下文：同一个账号再登录一次
    const secondContext = await browser.newContext();
    const secondPage = await secondContext.newPage();
    await secondPage.goto("/");
    await loginThroughUi(secondPage, account.username, account.password);

    // 第一个上下文里看会话列表：这个账号此刻只有这两个会话
    await page.goto("/settings/account");
    await expect(page.getByRole("heading", { name: "账号安全" })).toBeVisible();
    await expect(page.getByText("当前设备")).toBeVisible();
    const endButtons = page.getByRole("button", { name: "结束会话" });
    await expect(endButtons).toHaveCount(1);
    await endButtons.click();
    // antd 的 Popconfirm 确认框
    await page.getByRole("button", { name: /确\s*定/ }).click();
    await expect(page.getByText("会话已结束")).toBeVisible();
    await expect(page.getByRole("button", { name: "结束会话" })).toHaveCount(0);

    // 第二个上下文再操作时被送到登录页
    await secondPage.goto("/");
    await expect(secondPage).toHaveURL(/\/login/);
    await expect(secondPage.getByText("我的账本")).not.toBeVisible();

    // 第一个上下文仍然登录着
    await expect(page).toHaveURL(/\/settings\/account/);
    await expect(page.getByText("当前设备")).toBeVisible();

    await secondContext.close();
  });
});

test.describe("改密码和安全相关的检查", () => {
  test("用临时密码登录后被要求先改密码", async ({ page }) => {
    const tempPassword = process.env.E2E_TEMP_PASSWORD;
    test.skip(
      !tempPassword,
      "没有设置 E2E_TEMP_PASSWORD：要先给接口服务注册账号 e2e_reset 并执行运维命令（reset-password）拿到临时密码，整条用例跳过",
    );
    await page.goto("/login");
    await loginThroughUi(page, "e2e_reset", tempPassword!);

    // 登录后地址是改密码页，顶上有为什么要先改密码的说明
    await expect(page).toHaveURL(/\/change-password/);
    await expect(
      page.getByText("这个账号的密码被重置过，要先改密码才能继续使用。"),
    ).toBeVisible();

    // 改密码之前直接打开设置页，仍被送回改密码页
    await page.goto("/settings/account");
    await expect(page).toHaveURL(/\/change-password/);

    // 回到不带 ?next= 的改密码页，改完密码回到首页
    await page.goto("/change-password");
    const newPassword = randomPassword();
    await page.getByLabel("当前密码").fill(tempPassword!);
    await page.getByLabel("新密码", { exact: true }).fill(newPassword);
    await page.getByLabel("确认密码").fill(newPassword);
    await page.getByRole("button", { name: "修改密码" }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/");
    // 断言限定在主内容区（页头也显示账本名称）
    await expect(page.getByRole("main").getByText("我的账本")).toBeVisible();
  });

  test("页面的脚本带 nonce", async ({ request }) => {
    const response = await request.get("/login");
    expect(response.ok()).toBeTruthy();

    // script-src 带 nonce，没有 unsafe-inline
    const policy = response.headers()["content-security-policy"] ?? "";
    const scriptSrc = policy
      .split(";")
      .map((directive) => directive.trim())
      .find((directive) => directive.startsWith("script-src"));
    expect(scriptSrc, "响应头里要有 script-src 指令").toBeTruthy();
    expect(scriptSrc).toContain("'nonce-");
    expect(scriptSrc).not.toContain("'unsafe-inline'");
    const nonce = scriptSrc!.match(/'nonce-([^']+)'/)?.[1] ?? "";
    expect(nonce).not.toBe("");

    // HTML 里的每个 <script> 都带同一个 nonce
    const html = await response.text();
    const scriptTags = html.match(/<script\b[^>]*>/g) ?? [];
    expect(scriptTags.length, "页面的 HTML 里要有 script 标签").toBeGreaterThan(
      0,
    );
    for (const tag of scriptTags) {
      expect(
        tag.match(/nonce="([^"]+)"/)?.[1],
        `script 标签没有带上正确的 nonce：${tag}`,
      ).toBe(nonce);
    }
  });

  test("没有登录直接访问接口返回 401", async ({ request }) => {
    const response = await request.get("/api/v1/users/me");
    expect(response.status()).toBe(401);

    // 统一的错误结构，没有任何用户数据
    const body = await response.json();
    expect(body).toMatchObject({
      code: expect.any(String),
      message: expect.any(String),
    });
    expect(body.id).toBeUndefined();
    expect(body.username).toBeUndefined();
    expect(body.mustChangePassword).toBeUndefined();
  });

  test("经反向代理进来时记下的是真实的客户端地址", async () => {
    const baseURL = process.env.E2E_BASE_URL;
    test.skip(
      !baseURL,
      "需要经反向代理访问的整套环境（E2E_BASE_URL 没设置时跳过）",
    );
    // 用接口用的账号（globalSetup 在整套环境上注册）：不在共用账号的串行
    // 组里，用完就注销，不给别的用例留活会话
    const account = readApiAccount();
    const context = await loginThroughApi(
      baseURL!,
      account.username,
      account.password,
    );
    const response = await context.get("/api/v1/auth/sessions");
    expect(response.ok()).toBeTruthy();
    const items = (await response.json()).items as Array<{
      isCurrent: boolean;
      ipAddress: string | null;
    }>;
    const current = items.find((session) => session.isCurrent);
    expect(current, "要能找到当前登录的会话").toBeTruthy();

    // 是发起请求的来源地址经反向代理还原后的值，不是反向代理容器自己的地址
    // （X-Forwarded-For 被正确还原）。来源地址随宿主的环境而定：持续集成里宿主访问
    // 发布到环回地址的端口，请求到了编排网络里，来源是网桥的网关（F-001 合并后第一次
    // 全量运行时按环回地址核对，实际记下的是 172.18.0.1）。工作流用
    // E2E_EXPECTED_CLIENT_IP 告诉用例；没有告诉时按环回地址核对
    const expectedClientIp = process.env.E2E_EXPECTED_CLIENT_IP;
    if (expectedClientIp) {
      expect(current!.ipAddress).toBe(expectedClientIp);
    } else {
      expect(current!.ipAddress).toMatch(
        /^(127\.0\.0\.1|::1|::ffff:127\.0\.0\.1)$/,
      );
    }
    // 注销失败时也要释放请求上下文
    try {
      await logoutThroughApi(context);
    } finally {
      await context.dispose();
    }
  });
});
