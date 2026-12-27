import { Typography } from "antd";
import { formatAmount } from "@/lib/format-amount";
import type { TransactionResponse } from "@/lib/api/types.gen";

/**
 * 流水里金额的显示（设计 4.2）：收入是正数、带收入的样式（绿色）；
 * 支出和转账按转出视角显示负数（接口给的金额本来就是正数，前面加 `-`），
 * 用默认的颜色——红色在这里留给余额为负这类警示，WEB-U10 只要求收入带样式。
 */
export function TransactionAmount({
  transaction,
}: {
  transaction: TransactionResponse;
}) {
  // sign: "never" 去掉可能出现的符号，负号自己加，显示口径只在这里定一次
  const magnitude = formatAmount(transaction.amount, { sign: "never" });
  if (transaction.type === "INCOME") {
    return <Typography.Text type="success">{magnitude}</Typography.Text>;
  }
  return <Typography.Text>-{magnitude}</Typography.Text>;
}
