"use client";

import { Card, Descriptions, Empty } from "antd";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";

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

/** 首页的账本概览（设计 4.3）：当前账本的名称、类型、本位币，还没有资金账户的提示。 */
export function LedgerOverview() {
  const ledger = useCurrentLedger();

  return (
    <Card title={ledger.name}>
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
      {/* 这个 feature 没有添加资金账户的接口，提示里不放入口（设计 4.3） */}
      <Empty description="还没有资金账户，请先添加资金账户" />
    </Card>
  );
}
