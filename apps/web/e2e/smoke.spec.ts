import { expect, test } from "@playwright/test";

/**
 * 冒烟测试：环境能起来，页面能打开，健康检查通过（测试规范第 5 章）。
 * 跑在整套环境上，所以接口服务要已经在运行。
 * 标了 @smoke：PR 里持续集成只跑带这个标记的用例，合并进 main 之后跑全部的。
 */
test.describe("首页 @smoke", () => {
  test("页面能打开，显示系统的名字", async ({ page }) => {
    await page.goto("/");

    await expect(page).toHaveTitle(/家庭财务管理系统/);
    await expect(
      page.getByRole("heading", { level: 1, name: "家庭财务管理系统" }),
    ).toBeVisible();
  });

  test("从外部访问健康检查的接口：返回 ok", async ({ request }) => {
    const response = await request.get("/api/v1/health");

    expect(response.ok()).toBeTruthy();
    expect(await response.json()).toMatchObject({
      status: "ok",
      service: "api",
    });
  });

  test("页面上能看到接口服务正常", async ({ page }) => {
    await page.goto("/");

    // 版本号随接口服务的版本变，这里不写死
    await expect(page.getByText(/^接口服务：正常/)).toBeVisible();
  });
});
