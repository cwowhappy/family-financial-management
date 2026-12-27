"use client";

import { Flex, Typography } from "antd";
import { formatAmount } from "@/lib/format-amount";

/**
 * 流水列表的收支合计（设计 4.2 节，WEB-U25）：接口按同样的条件算的全部结果
 * 的合计（不是当前页），转账不计；显示格式照 `formatAmount`（金额、千分位），
 * 币种的标注等有多币种之后（F-005）再加。这一行只在有结果的时候渲染。
 *
 * 纯展示，但要是客户端组件：`Typography.Text` 是挂在 `Typography` 这个对象上的
 * 组件，服务端组件拿到的客户端引用不能取属性（取出来是 `undefined`，渲染时
 * 报“Element type is invalid”）；单元测试和构建都照不到这条边界。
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
