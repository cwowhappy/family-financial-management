import type { FullConfig } from "@playwright/test";
import {
  randomPassword,
  registerThroughApi,
  uniqueUsername,
  writeApiAccount,
  writeSharedAccount,
  type ApiAccount,
  type SharedAccount,
} from "./support";

/**
 * 每次运行开始时用接口注册测试要用的账号，账号信息写进被 git 忽略的文件
 * 由用例读出，用例里不再各注册各的。注册有每分钟 5 次的限流（设计 5.2）；
 * 跑端到端的环境调到 40，见 `.github/workflows/ci.yml` 的注释。
 *
 * - 共用账号（E2E-04 和 E2E-06 登录用）：每次运行都注册。
 * - 接口用的账号（E2E-09 和 E2E-10 经接口登录用）：只在经反向代理的整套
 *   环境（设了 E2E_BASE_URL，这两条用例才不跳过）上注册。它们不在共用
 *   账号的串行组里，用同一个账号经接口登录会在服务端留下活会话，E2E-06
 *   的“恰好一个结束会话按钮”就会数错。本机不多注册这一次，注册次数
 *   保持 4 次（见 auth.spec.ts 文件头的预算）。
 *
 * 两个账号注册后都把自动登录的悬空会话注销掉（registerThroughApi 里做）。
 */
export default async function globalSetup(config: FullConfig): Promise<void> {
  const baseURL = config.projects[0]?.use.baseURL ?? "http://127.0.0.1:3000";
  const sharedAccount: SharedAccount = {
    username: uniqueUsername("e2e_shared"),
    password: randomPassword(),
    // 用户菜单的触发器显示昵称，用固定的昵称在页面上取这个按钮
    nickname: "端到端测试",
  };
  await registerThroughApi(baseURL, sharedAccount);
  writeSharedAccount(sharedAccount);

  if (process.env.E2E_BASE_URL) {
    const apiAccount: ApiAccount = {
      username: uniqueUsername("e2e_api"),
      password: randomPassword(),
    };
    await registerThroughApi(baseURL, apiAccount);
    writeApiAccount(apiAccount);
  }
}
