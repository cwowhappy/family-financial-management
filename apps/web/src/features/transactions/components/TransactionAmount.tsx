import { Typography } from "antd";
import { formatAmount } from "@/lib/format-amount";
import type { TransactionResponse } from "@/lib/api/types.gen";
import {
  transferSign,
  type AmountSign,
} from "@/features/transactions/transfer-direction";

/**
 * 流水里金额的显示（设计 4.2 节；决策 09）：正数带收入的样式（绿色）、负数
 * 用默认的颜色——红色在这里留给余额为负这类警示，WEB-U10 只要求收入带样式；
 * `neutral`（转账的两头都在所选账户里）不带正负号。符号由调用方给
 * （列表里用 `transferSign` 按所选账户算）；不给时照没选账户的口径定——
 * 收入是正数、其余是负数（详情页的用法，F-002 的行为不变）。
 */
export function TransactionAmount({
  transaction,
  sign,
}: {
  transaction: TransactionResponse;
  sign?: AmountSign;
}) {
  const resolved = sign ?? transferSign(transaction, []);
  // sign: "never" 去掉可能出现的符号，正负号自己加，显示口径只在这里定一次
  const magnitude = formatAmount(transaction.amount, { sign: "never" });
  if (resolved === "positive") {
    return <Typography.Text type="success">{magnitude}</Typography.Text>;
  }
  if (resolved === "neutral") {
    return <Typography.Text>{magnitude}</Typography.Text>;
  }
  return <Typography.Text>-{magnitude}</Typography.Text>;
}
