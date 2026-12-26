import type { FullConfig } from "@playwright/test";
import {
  randomPassword,
  registerThroughApi,
  uniqueUsername,
  writeSharedAccount,
  type SharedAccount,
} from "./support";

/**
 * 每次运行开始时用接口注册一个共用账号：E2E-04 和 E2E-06 都用它登录。
 * 注册有每分钟 5 次的限流（设计 5.2），共用账号只注册这一次，账号信息
 * 写进被 git 忽略的文件由用例读出，用例里不再各注册各的。
 */
export default async function globalSetup(config: FullConfig): Promise<void> {
  const baseURL = config.projects[0]?.use.baseURL ?? "http://127.0.0.1:3000";
  const account: SharedAccount = {
    username: uniqueUsername("e2e_shared"),
    password: randomPassword(),
    // 用户菜单的触发器显示昵称，用固定的昵称在页面上取这个按钮
    nickname: "端到端测试",
  };
  await registerThroughApi(baseURL, account);
  writeSharedAccount(account);
}
