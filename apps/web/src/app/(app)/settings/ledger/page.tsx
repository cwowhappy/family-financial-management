import { Flex } from "antd";
import type { Metadata } from "next";
import { getCurrentFamily } from "@/features/family/server-api";
import { currentLedger } from "@/features/ledger/server-api";
import { LedgerSettingsForm } from "@/features/ledger/settings/LedgerSettingsForm";
import type { CurrencyListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "账本设置",
};

/**
 * 账本设置页（设计 4.1、4.2、4.10）：服务端取当前账本（读账本列表里当前的
 * 那一项，和布局共用按请求的缓存）和币种清单，家庭账本再取当前家庭拿角色
 * （个人账本不取）。页面自己再要求一次登录（页面要能独立于布局成立）；取数
 * 失败交给 Next 的错误边界。表单是客户端组件，设置怎么改、权限怎么看都在
 * 那边（`LedgerSettingsForm`）。
 */
export default async function LedgerSettingsPage() {
  await requireUser();
  const ledger = await currentLedger();
  // 账本的类型要从账本上读，清单和（仅家庭账本的）家庭才能并行取；还没有
  // 家庭时 `getCurrentFamily` 返回 null、不抛
  const [currencies, family] = await Promise.all([
    serverRequest<CurrencyListResponse>("/currencies"),
    ledger.type === "FAMILY" ? getCurrentFamily() : Promise.resolve(null),
  ]);
  return (
    <Flex vertical gap={24}>
      <LedgerSettingsForm
        ledger={ledger}
        currencies={currencies.items}
        role={
          ledger.type === "FAMILY" ? (family?.myRole ?? "READ_ONLY") : undefined
        }
      />
    </Flex>
  );
}
