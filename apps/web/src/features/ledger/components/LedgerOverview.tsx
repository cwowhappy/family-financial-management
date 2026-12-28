"use client";

import { Button, Card, Descriptions, Empty, Flex } from "antd";
import Link from "next/link";
import { AccountList } from "@/features/accounts/components/AccountList";
import { AccountTotals } from "@/features/accounts/components/AccountTotals";
import { HomeActions } from "@/features/accounts/components/HomeActions";
import type {
  AccountListResponse,
  AccountResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";

/** 账本类型的中文；F-004 起有个人账本和家庭账本，没有的值原样显示代码。 */
const LEDGER_TYPE_NAMES: Record<string, string> = {
  PERSONAL: "个人账本",
  FAMILY: "家庭账本",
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

/** 类型那一行的显示：家庭账本后面带“全体成员可见”（设计 4.8，WEB-U42）。 */
function ledgerTypeLabel(type: string): string {
  const name = LEDGER_TYPE_NAMES[type] ?? type;
  return type === "FAMILY" ? `${name}（全体成员可见）` : name;
}

/** 现金账户里有余额为负的（WEB-U02）：余额是接口给的十进制字符串，负数以 - 开头。 */
function hasNegativeCashBalance(items: AccountResponse[]): boolean {
  return items.some(
    (account) =>
      account.category === "CASH" && (account.balance ?? "").startsWith("-"),
  );
}

/**
 * 首页的账本概览（设计 4.2、4.8）：当前账本的名称、类型、本位币；当前账本
 * 那一项由服务端页面取好、经属性进来（页面按 `type` 决定后面的任务要不要
 * “成员”一类的条件）。账户的数据也由服务端页面取好、经属性进来（客户端
 * 组件不取数，带 `includeArchived` 取全，为了分清“从来没有过账户”和
 * “账户都在、只是都归档了”），状态正常的显示两项合计和列表，没有时显示
 * 先添加资金账户的提示；四个记账入口照旧显示。
 */
export function LedgerOverview({
  accounts,
  ledger,
}: {
  accounts: AccountListResponse;
  ledger: LedgerResponse;
}) {
  // 接口已经按 sortOrder、创建时间排好，前端只按状态分成两组，不再排
  // （照 AccountManageList 的判断）；合计、列表和余额为负的判断都只用
  // 状态正常的账户——合计仍是接口给的 `totals`（接口的口径含已归档，
  // 需求第 16 条），前端不重算
  const active = accounts.items.filter(
    (account) => account.status === "ACTIVE",
  );
  const archived = accounts.items.filter(
    (account) => account.status === "ARCHIVED",
  );

  return (
    <Card title={ledger.name}>
      <Flex vertical gap={16}>
        <Descriptions
          column={1}
          items={[
            {
              key: "type",
              label: "类型",
              children: ledgerTypeLabel(ledger.type),
            },
            {
              key: "baseCurrency",
              label: "本位币",
              children: currencyLabel(ledger.baseCurrency),
            },
          ]}
        />
        {active.length === 0 ? (
          // 账户都归档了和从来没有过账户不是一回事，文案分开；两种空态都
          // 保留添加的入口，都不显示合计
          <Empty
            description={
              archived.length > 0
                ? "没有状态正常的资金账户"
                : "还没有资金账户，请先添加资金账户"
            }
          >
            <Link href="/accounts/new">
              <Button type="primary">添加资金账户</Button>
            </Link>
          </Empty>
        ) : (
          <>
            <AccountTotals
              totals={accounts.totals}
              hasNegativeCashBalance={hasNegativeCashBalance(active)}
            />
            <AccountList items={active} />
          </>
        )}
        <HomeActions />
      </Flex>
    </Card>
  );
}
