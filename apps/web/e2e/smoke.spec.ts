import { expect, test } from "@playwright/test";
import { loginThroughApi, logoutThroughApi, readApiAccount } from "./support";

/**
 * 冒烟测试：环境能起来，页面能打开，健康检查通过（测试规范第 5 章）。
 * 跑在整套环境上，所以接口服务要已经在运行。
 * 标了 @smoke：PR 里持续集成只跑带这个标记的用例，合并进 main 之后跑全部的。
 */
test.describe("登录页 @smoke", () => {
  test("登录页能打开，页脚显示接口服务正常", async ({ page }) => {
    // 控制台没有内容安全策略的违规（“Refused to …”一类的错误），也没有未捕获的异常
    const consoleErrors: string[] = [];
    page.on("console", (message) => {
      if (message.type() === "error") {
        consoleErrors.push(message.text());
      }
    });
    const pageErrors: string[] = [];
    page.on("pageerror", (error) => {
      pageErrors.push(error.message);
    });

    await page.goto("/login");
    await expect(page).toHaveTitle(/登录/);
    // 版本号随接口服务的版本变，这里不写死
    await expect(page.getByText(/接口服务：正常/)).toBeVisible();

    expect(
      consoleErrors,
      `控制台的错误消息：\n${consoleErrors.join("\n")}`,
    ).toEqual([]);
    expect(
      pageErrors,
      `页面里未捕获的异常：\n${pageErrors.join("\n")}`,
    ).toEqual([]);
  });

  test("从外部访问健康检查的接口返回 ok", async ({ request }) => {
    const response = await request.get("/api/v1/health");

    expect(response.ok()).toBeTruthy();
    expect(await response.json()).toMatchObject({
      status: "ok",
      service: "api",
    });
  });

  test("经反向代理的响应头正确", async () => {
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

    // /api/ 的响应由反向代理写安全响应头（内容安全策略只给 /api/* 加）
    const apiResponse = await context.get("/api/v1/users/me");
    expect(apiResponse.ok()).toBeTruthy();
    expect(apiResponse.headers()["cache-control"]).toBe("no-store");
    expect(apiResponse.headers()["x-content-type-options"]).toBe("nosniff");
    expect(apiResponse.headers()["x-frame-options"]).toBe("DENY");
    expect(apiResponse.headers()["content-security-policy"]).toBe(
      "default-src 'none'; frame-ancestors 'none'",
    );

    // 页面的响应由反向代理写安全响应头
    const pageResponse = await context.get("/login");
    expect(pageResponse.ok()).toBeTruthy();
    expect(pageResponse.headers()["x-content-type-options"]).toBe("nosniff");
    expect(pageResponse.headers()["referrer-policy"]).toBe(
      "strict-origin-when-cross-origin",
    );
    expect(pageResponse.headers()["x-frame-options"]).toBe("DENY");
    // HTTP 的环境里没有 HSTS
    expect(pageResponse.headers()["strict-transport-security"]).toBeUndefined();

    // 注销失败时也要释放请求上下文
    try {
      await logoutThroughApi(context);
    } finally {
      await context.dispose();
    }
  });
});
