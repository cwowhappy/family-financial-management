"use client";

import { Flex, Typography } from "antd";
import { formatAmount } from "@/lib/format-amount";

/**
 * 流水列表的收支合计（设计 4.2 节，WEB-U25）：接口按同样的条件算的全部结果
 * 的合计（不是当前页），转账不计；显示格式照 `formatAmount`（金额、千分位）。
 * 合计是本位币的口径（需求第 44 条），账本启用了多个币种时父组件把“（CNY）”
 * 传进来标在标题上（F-005 更正 2：组件是纯展示的属性组件，不读账本的上下文；
 * 只启用人民币时不传，文案和现在完全一样，WEB-U67）。这一行只在有结果的
 * 时候渲染。
 *
 * 纯展示，但要是客户端组件：`Typography.Text` 是挂在 `Typography` 这个对象上的
 * 组件，服务端组件拿到的客户端引用不能取属性（取出来是 `undefined`，渲染时
 * 报“Element type is invalid”）；单元测试和构建都照不到这条边界。
 */
export function TransactionTotals({
  incomeTotal,
  expenseTotal,
  currencyLabel,
}: {
  incomeTotal: string;
  expenseTotal: string;
  /** 本位币的标注（如“（CNY）”），只在账本启用了多个币种时由页面传入。 */
  currencyLabel?: string;
}) {
  const label = currencyLabel ?? "";
  return (
    <Flex gap={16} wrap="wrap">
      <Typography.Text>{`收入合计${label} ${formatAmount(incomeTotal)}`}</Typography.Text>
      <Typography.Text>{`支出合计${label} ${formatAmount(expenseTotal)}`}</Typography.Text>
    </Flex>
  );
}
