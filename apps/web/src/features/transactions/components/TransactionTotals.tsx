import { Flex, Typography } from "antd";
import { formatAmount } from "@/lib/format-amount";

/**
 * 流水列表的收支合计（设计 4.2 节，WEB-U25）：接口按同样的条件算的全部结果
 * 的合计（不是当前页），转账不计；显示格式照 `formatAmount`（金额、千分位），
 * 币种的标注等有多币种之后（F-005）再加。这一行只在有结果的时候渲染。
 * 纯展示、没有状态和交互，照全局约束保持服务端组件（antd 的 `Flex`、
 * `Typography` 自带 `"use client"`，服务端组件渲染它们没有边界问题）。
 */
export function TransactionTotals({
  incomeTotal,
  expenseTotal,
}: {
  incomeTotal: string;
  expenseTotal: string;
}) {
  return (
    <Flex gap={16} wrap="wrap">
      <Typography.Text>收入合计 {formatAmount(incomeTotal)}</Typography.Text>
      <Typography.Text>支出合计 {formatAmount(expenseTotal)}</Typography.Text>
    </Flex>
  );
}
