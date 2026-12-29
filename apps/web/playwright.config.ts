import { defineConfig, devices } from "@playwright/test";

/**
 * 端到端测试跑在整套环境上（测试规范 4.3）。
 *
 * - 给了 E2E_BASE_URL：测试已经跑起来的环境，例如 Docker Compose 起的整套服务。
 * - 没给：自己把生产构建跑起来再测，用于本机开发。
 */
const baseURL = process.env.E2E_BASE_URL ?? "http://127.0.0.1:3000";

export default defineConfig({
  testDir: "./e2e",
  // 每次运行开始时用接口注册一个共用的账号（注册缺省每分钟 5 次，
  // 跑端到端的环境调到 40）
  globalSetup: "./e2e/global-setup.ts",
  fullyParallel: true,
  // 持续集成里失败一次先重试，排除环境刚启动时的抖动
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI
    ? [["github"], ["html", { open: "never" }]]
    : [["list"]],
  use: {
    baseURL,
    trace: "retain-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: process.env.E2E_BASE_URL
    ? undefined
    : {
        command: "pnpm build && pnpm start",
        url: baseURL,
        reuseExistingServer: !process.env.CI,
        timeout: 180_000,
      },
});
