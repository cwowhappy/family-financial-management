"use client";

import { Typography } from "antd";
import { useCurrencies } from "@/features/currency/api";
import { formatAmount } from "@/lib/format-amount";
import type { TransactionResponse } from "@/lib/api/types.gen";
import {
  transferSign,
  type AmountSign,
} from "@/features/transactions/transfer-direction";

/**
 * 流水里金额的显示（设计 4.2 节；决策 09）：正数带收入的样式（绿色）、负数
 * 用默认的颜色——红色在这里留给余额为负这类警示，WEB-U10 只要求收入带样式；
 * `neutral`（转账的两头都在所选账户里，汇兑损益行的金额也算这档）不带正负
 * 号。符号由调用方给（列表里用 `transferSign` 按所选账户算；损益行传
 * `neutral`，金额不加收支的正负号前缀，WEB-U60）；不给时照没选账户的口径
 * 定——收入是正数、其余是负数（详情页的用法，F-002 的行为不变）。
 *
 * 小数位由调用方按交易币种传（F-005 更正 4，缺省 2、既有调用不变）。这里调
 * 一次 `useCurrencies` 是让本组件参与币种清单的取数——清单到手时写进模块级
 * 的字典，同树里 `formatWithCurrency`、`decimalsOf` 的读数就是清单的值；
 * 多个组件同时调按 queryKey 合并、不多发请求。
 */
export function TransactionAmount({
  transaction,
  sign,
  decimals,
}: {
  transaction: TransactionResponse;
  sign?: AmountSign;
  decimals?: number;
}) {
  useCurrencies();
  const resolved = sign ?? transferSign(transaction, []);
  // sign: "never" 去掉可能出现的符号，正负号自己加，显示口径只在这里定一次
  const magnitude = formatAmount(transaction.amount, {
    sign: "never",
    decimals,
  });
  if (resolved === "positive") {
    return <Typography.Text type="success">{magnitude}</Typography.Text>;
  }
  if (resolved === "neutral") {
    return <Typography.Text>{magnitude}</Typography.Text>;
  }
  return <Typography.Text>-{magnitude}</Typography.Text>;
}
