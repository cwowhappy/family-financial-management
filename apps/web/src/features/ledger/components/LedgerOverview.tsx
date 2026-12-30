"use client";

import { Card, Descriptions, Empty, Flex } from "antd";
import { AppLinkButton } from "@/components/AppLinkButton";
import { AccountList } from "@/features/accounts/components/AccountList";
import { AccountTotals } from "@/features/accounts/components/AccountTotals";
import { HomeActions } from "@/features/accounts/components/HomeActions";
import type {
  AccountListResponse,
  AccountResponse,
  CurrencyResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";

/** 账本类型的中文；F-004 起有个人账本和家庭账本，没有的值原样显示代码。 */
const LEDGER_TYPE_NAMES: Record<string, string> = {
  PERSONAL: "个人账本",
  FAMILY: "家庭账本",
};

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
 * 首页的账本概览（设计 4.2、4.7、4.8）：当前账本的名称、类型、本位币；当前
 * 账本那一项由服务端页面取好、经属性进来（页面按 `type` 决定后面的任务要不要
 * “成员”一类的条件）。账户的数据也由服务端页面取好、经属性进来（客户端
 * 组件不取数，带 `includeArchived` 取全，为了分清“从来没有过账户”和
 * “账户都在、只是都归档了”），状态正常的显示两项合计和列表，没有时显示
 * 先添加资金账户的提示；四个记账入口照旧显示。
 *
 * 币种的名称来自服务端页面取好、经属性进来的币种清单（F-005 更正 3：本组件
 * 虽是客户端组件，首页是服务端渲染的，客户端的模块级字典在服务端那一遍恒为
 * 空——清单由页面多取一份 `GET /currencies` 传进来，从它建 `code → name` 的
 * 映射，不在组件里写死；清单里没有的币种原样显示代码）。账本启用了多个币种
 * 时，两项合计的标题带本位币（更正 2：`currencyLabel` 由这里传给纯展示的
 * `AccountTotals`，只启用人民币时不传，文案和现在完全一样，WEB-U67）。
 */
export function LedgerOverview({
  accounts,
  ledger,
  currencies,
}: {
  accounts: AccountListResponse;
  ledger: LedgerResponse;
  /** 币种清单（服务端页面从 `GET /currencies` 取来）：币种的名称从这里建映射。 */
  currencies: CurrencyResponse[];
}) {
  const currencyNames = new Map(currencies.map((c) => [c.code, c.name]));
  /** 本位币的显示：清单里有中文名的显示成“人民币（CNY）”，没有的只显示代码。 */
  const currencyLabel = (code: string): string => {
    const name = currencyNames.get(code);
    return name ? `${name}（${code}）` : code;
  };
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
            <AppLinkButton href="/accounts/new" type="primary">
              添加资金账户
            </AppLinkButton>
          </Empty>
        ) : (
          <>
            <AccountTotals
              totals={accounts.totals}
              hasNegativeCashBalance={hasNegativeCashBalance(active)}
              currencyLabel={
                ledger.enabledCurrencies.length > 1
                  ? `（${ledger.baseCurrency}）`
                  : undefined
              }
            />
            <AccountList items={active} baseCurrency={ledger.baseCurrency} />
          </>
        )}
        <HomeActions />
      </Flex>
    </Card>
  );
}
