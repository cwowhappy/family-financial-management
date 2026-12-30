import { expect, test, type Page } from "@playwright/test";
import {
  loginThroughApi,
  loginThroughUi,
  randomPassword,
  registerThroughApi,
  uniqueUsername,
} from "./support";

/**
 * 账号安全的端到端用例（E2E-24）：绑定手机号 → 退出登录 → 等过发码的
 * 60 秒窗口 → 忘记密码重置 → 新密码登录成功、旧密码停在登录页。
 *
 * 注册缺省每分钟 5 次的限流（跑端到端的环境调到 45，失败的也计数）。这个
 * 文件是一条用例的串行分组：beforeAll 只经接口注册 1 次（registerThroughApi
 * 会把注册时自动登录的会话注销掉，页面上的登录在用例里做）；失败后整组
 * 一起重试，beforeAll 在新的 worker 里再跑一遍。注册次数的预算：本机这个
 * 文件 1 次、带重试最坏 2 次；整套环境的总账（PR 冒烟 12 次、最坏 21 次
 * 不变——本文件不标 @smoke，PR 只跑 @smoke 不受影响；合并后的全量 16 次、
 * 最坏 39 次）见 .github/workflows/ci.yml 的注释和 auth.spec.ts、
 * accounts.spec.ts 的文件头。
 *
 * 登录的次数（跑端到端的环境调到 80，失败的也计数）：本文件一轮 5 次——
 * 页面上登录 2 次（① 和 ⑤ 的新密码）、取码的接口登录 2 次（① 和 ④ 各经
 * loginThroughApi 拿一个带会话 Cookie 的上下文，取码接口要登录态）、旧密码
 * 的 1 次失败尝试（⑤）；带重试整组重跑时最坏 10 次。
 *
 * 本条用例里有一次 61 秒的显式等待（同一个手机号 60 秒内只能发一次，绑定
 * 和找回共用这个窗口；整套环境没有可以拨的时钟），只影响全量那一次的时长，
 * 不增注册和登录的次数。
 *
 * 手机号用 139 开头拼随机尾数的假号（安全与隐私规范第 12 章第 1 条：测试
 * 不用真实手机号；替身不发真短信）。断言用户能看到的结果（文字、地址栏）。
 */

/** 经接口造数用的地址：和 playwright.config.ts 的 baseURL 一致。 */
const apiBaseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

/**
 * 绑定和找回用的假手机号：139 开头（假号段）拼 8 位尾数。尾数取毫秒
 * 时间戳对 1e8 取模——每轮运行都不同；撞上别的账号绑过的号（手机号的盲
 * 索引唯一）要求两次运行的时刻对 1e8 取模相同（最小间隔 1e8 毫秒，约
 * 27.8 小时）且那个号还绑在同一个库里，实际不会发生。
 */
function fakePhone(): string {
  return `139${String(Date.now() % 100000000).padStart(8, "0")}`;
}

/**
 * 取这个手机号最近发出的一条验证码（`GET /api/v1/test/sms/latest-code`，
 * 设计 2.4 节）：替身网关装配时才有的测试接口，要登录态——用
 * loginThroughApi 拿一个带会话 Cookie 的请求上下文去取，用完即释放。
 * 查询参数按用例表用 +86 的形式（encodeURIComponent 编码加号，服务端
 * 解码后按 E.164 规范化），对 11 位的形式也认。
 */
async function latestSmsCode(
  username: string,
  password: string,
  phone: string,
): Promise<string> {
  const context = await loginThroughApi(apiBaseURL, username, password);
  try {
    const response = await context.get(
      `/api/v1/test/sms/latest-code?phone=${encodeURIComponent(`+86${phone}`)}`,
    );
    if (!response.ok()) {
      const body = await response.text();
      throw new Error(`取验证码没有成功：${response.status()} ${body}`);
    }
    return ((await response.json()) as { code: string }).code;
  } finally {
    await context.dispose();
  }
}

/** 在用户菜单里退出登录，回到登录页（菜单项渲染在 portal 里）。 */
async function logoutThroughMenu(page: Page, nickname: string): Promise<void> {
  await page.getByRole("button", { name: nickname, exact: true }).click();
  await page.getByRole("menuitem", { name: "退出登录" }).click();
  await expect(page).toHaveURL(/\/login/);
}

// 串行的含义和注册预算的算法见文件头：一条失败，整组在新 worker 里重跑。
test.describe.serial("账号安全（E2E-24）", () => {
  let username: string;
  let password: string;

  test.beforeAll(async () => {
    // 前缀拼上时间戳和 4 位随机数不超过 32 个字符（FS-ACC-01）
    username = uniqueUsername("e2e_acc");
    password = randomPassword();
    await registerThroughApi(apiBaseURL, {
      username,
      password,
      nickname: "端到端",
    });
  });

  test("绑定手机号后等过发码窗口，忘记密码重置，新密码能登录、旧密码不能", async ({
    page,
  }) => {
    const newPassword = randomPassword();
    const phone = fakePhone();

    // ① 登录进首页，打开账号安全页：手机号一项“未绑定”，展开三步表单
    await page.goto("/login");
    await loginThroughUi(page, username, password);
    await page.goto("/settings/account");
    await expect(page).toHaveURL(/\/settings\/account/);
    // 卡片不暴露 role（antd 的 Card 在可访问树里只是一段文本），“未绑定”
    // 在手机号、微信两处都有：整页只有这两处（新账号的两项都没绑），绑定后
    // 手机号那处变“已绑定”、微信那处照旧——用计数钉住卡片的状态转换。
    // 两处汉字按钮都渲染成中间带空格的样子，用正则取；锚定避免误中“绑定微信”
    // （微信一项的按钮）
    await expect(page.getByText("手机号", { exact: true })).toBeVisible();
    await expect(page.getByText("未绑定", { exact: true })).toHaveCount(2);
    await page.getByRole("button", { name: /^绑\s*定$/ }).click();
    await page.getByLabel("手机号").fill(phone);
    await page.getByRole("button", { name: "发送验证码" }).click();
    // 发出后按钮进入 60 秒倒计时、暂时不能点（需求第 7 条），验证码输入框出现
    await expect(
      page.getByRole("button", { name: /秒后可重新发送/ }),
    ).toBeVisible();
    await page
      .getByLabel("验证码")
      .fill(await latestSmsCode(username, password, phone));
    await page.getByRole("button", { name: /^绑\s*定$/ }).click();
    // 手机号一项变“已绑定”，显示去掉 +86 的号码（绑定成功后刷新路由器换
    // 形态：两处“未绑定”剩微信那一处，新增的“已绑定”就是手机号那一项）
    await expect(page.getByText("已绑定", { exact: true })).toHaveCount(1);
    await expect(page.getByText("未绑定", { exact: true })).toHaveCount(1);
    await expect(page.getByText(phone)).toBeVisible();

    // ② 退出登录（用户菜单里的“退出登录”）
    await logoutThroughMenu(page, "端到端");

    // ③ test.slow() 放大这一条的超时，再显式等待 61 秒：同一个手机号 60 秒
    // 内只能发一次——绑定和找回共用这个窗口；整套环境没有可以拨的时钟，
    // 只能等窗口过去（test.slow() 本身不是等待）。slow() 给的是缺省 30 秒的
    // 三倍、从用例开始一共 90 秒，扣掉等待只剩 29 秒给二十多次页面交互，
    // 慢的机器上不够——这一条显式设成 150 秒（从用例开始算）
    test.slow();
    test.setTimeout(150_000);
    await page.waitForTimeout(61_000);

    // ④ 忘记密码的三步。不点“发送验证码”：重发会撞上第一步刚发的那条码的
    // 60 秒窗口，接口回 422 是正确行为
    await page.goto("/login");
    await page.getByRole("link", { name: "忘记密码" }).click();
    await expect(page).toHaveURL(/\/forgot-password/);
    await page.getByLabel("用户名").fill(username);
    await page.getByRole("button", { name: /^提\s*交$/ }).click();
    // 第一步提交已发出第二条码，看到掩码的号码：139 加四个星再加后四位
    await expect(
      page.getByText(`验证码将发送到 139****${phone.slice(-4)}`),
    ).toBeVisible();
    await page
      .getByLabel("验证码")
      .fill(await latestSmsCode(username, password, phone));
    await page.getByLabel("新密码", { exact: true }).fill(newPassword);
    await page.getByLabel("确认密码").fill(newPassword);
    await page.getByRole("button", { name: /^提\s*交$/ }).click();
    await expect(page.getByText("密码已重置，请用新密码登录")).toBeVisible();

    // ⑤ 用新密码登录进首页；退出后再用旧密码登录一次——不能用
    // loginThroughUi（它等到离开登录页为止，旧密码会停在登录页直到超时），
    // 自己填表、点登录、断言停在登录页且提示用户名或密码错误
    await page.getByRole("link", { name: "去登录" }).click();
    await loginThroughUi(page, username, newPassword);
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await logoutThroughMenu(page, "端到端");
    await page.getByLabel("用户名").fill(username);
    await page.getByLabel("密码", { exact: true }).fill(password);
    await page.getByRole("button", { name: /登\s*录/ }).click();
    await expect(page).toHaveURL((url) => url.pathname === "/login");
    await expect(page.getByText("用户名或密码错误")).toBeVisible();
  });
});
