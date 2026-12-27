"use client";

import { Button, Card, Descriptions, Empty, Flex } from "antd";
import Link from "next/link";
import { AccountList } from "@/features/accounts/components/AccountList";
import { AccountTotals } from "@/features/accounts/components/AccountTotals";
import { HomeActions } from "@/features/accounts/components/HomeActions";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import type { AccountListResponse, AccountResponse } from "@/lib/api/types.gen";

/** 账本类型的中文；这个 feature 只有个人账本，没有的值原样显示代码。 */
const LEDGER_TYPE_NAMES: Record<string, string> = {
  PERSONAL: "个人账本",
};

/** 币种的中文；这个 feature 本位币只有人民币，没有的值原样显示代码。 */
const CURRENCY_NAMES: Record<string, string> = {
  CNY: "人民币",
};

/** 本位币的显示：有中文名的显示成“人民币（CNY）”，没有的只显示代码。 */
function currencyLabel(code: string): string {
  const name = CURRENCY_NAMES[code];
  return name ? `${name}（${code}）` : code;
}

/** 现金账户里有余额为负的（WEB-U02）：余额是接口给的十进制字符串，负数以 - 开头。 */
function hasNegativeCashBalance(items: AccountResponse[]): boolean {
  return items.some(
    (account) =>
      account.category === "CASH" && (account.balance ?? "").startsWith("-"),
  );
}

/**
 * 首页的账本概览（设计 4.2）：当前账本的名称、类型、本位币；账户的数据由
 * 服务端页面取好、经属性进来（客户端组件不取数），有账户时显示两项合计和
 * 列表，没有时显示先添加资金账户的提示；四个记账入口照旧显示。
 */
export function LedgerOverview({
  accounts,
}: {
  accounts: AccountListResponse;
}) {
  const ledger = useCurrentLedger();

  return (
    <Card title={ledger.name}>
      <Flex vertical gap={16}>
        <Descriptions
          column={1}
          items={[
            {
              key: "type",
              label: "类型",
              children: LEDGER_TYPE_NAMES[ledger.type] ?? ledger.type,
            },
            {
              key: "baseCurrency",
              label: "本位币",
              children: currencyLabel(ledger.baseCurrency),
            },
          ]}
        />
        {accounts.items.length === 0 ? (
          <Empty description="还没有资金账户，请先添加资金账户">
            <Link href="/accounts/new">
              <Button type="primary">添加资金账户</Button>
            </Link>
          </Empty>
        ) : (
          <>
            <AccountTotals
              totals={accounts.totals}
              hasNegativeCashBalance={hasNegativeCashBalance(accounts.items)}
            />
            <AccountList items={accounts.items} />
          </>
        )}
        <HomeActions />
      </Flex>
    </Card>
  );
}
