import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";

/**
 * 应用外壳测试用的造数工厂（评审修复抽出）：`aUser`、`aLedger` 原先在首页、
 * 账户管理、添加账户、编辑账户、流水列表、记一笔、转账、流水详情的页面测试
 * 里各有一份逐字相同的实现，收到这里共用。应用外壳的属性就是
 * “当前用户 + 当前账本”（`AppShell`、`NoLedger` 都吃这两个），页面测试里
 * 的登录替身和 `CurrentLedgerProvider` 用的也是这两个。
 * 它们只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

/** 造一个用户，缺省是不用先改密码的 alice。 */
export function aUser(overrides: Partial<UserResponse> = {}): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
    ...overrides,
  };
}

/** 造一个当前的个人账本，缺省的标识和各页面测试里的 LEDGER_ID 一致。 */
export function aLedger(
  overrides: Partial<LedgerResponse> = {},
): LedgerResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    name: "我的账本",
    type: "PERSONAL",
    status: "ACTIVE",
    icon: "wallet",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    familyId: null,
    createdAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一个当前的家庭账本（切换器、回退提示和首页的测试用，照 `aLedger` 的写法）。 */
export function aFamilyLedger(
  overrides: Partial<LedgerResponse> = {},
): LedgerResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    name: "张家",
    type: "FAMILY",
    status: "ACTIVE",
    icon: "team",
    baseCurrency: "CNY",
    enabledCurrencies: ["CNY"],
    familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c50",
    createdAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}
