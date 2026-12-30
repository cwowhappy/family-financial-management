import { Alert, Flex, Typography } from "antd";
import type { AccountTotals as AccountTotalsData } from "@/lib/api/types.gen";
import { formatAmount } from "@/lib/format-amount";

/**
 * 首页的两项合计（设计 4.2、4.7，WEB-U02、WEB-U65）：数字用接口给的
 * `totals`（账本里全部账户、含已归档的合计，本位币的口径），前端不重算。
 * 现金账户里有余额为负的时，在合计下方提示。两项合计的口径含已归档的
 * 账户，合计旁注明一句（F-003 遗留第 16 条）。账本启用了多个币种时父组件把
 * “（CNY）”传进来标在标题上（F-005 更正 2：组件是纯展示的属性组件，不读
 * 账本的上下文；只启用人民币时不传，文案和现在完全一样，WEB-U67）。有折算
 * 不出的账户时（`unconvertedAccountNames` 非空），在合计下方注明它们不在
 * 合计里（需求第 45 条）。
 */
export function AccountTotals({
  totals,
  hasNegativeCashBalance,
  currencyLabel,
}: {
  totals: AccountTotalsData;
  hasNegativeCashBalance: boolean;
  /** 本位币的标注（如“（CNY）”），只在账本启用了多个币种时由父组件传入。 */
  currencyLabel?: string;
}) {
  const label = currencyLabel ?? "";
  return (
    <Flex vertical gap={8}>
      <Typography.Text>
        {`现金账户余额合计${label} ${formatAmount(totals.cashBalance)}`}
      </Typography.Text>
      <Typography.Text>
        {`信用账户欠款合计${label} ${formatAmount(totals.creditOutstanding)}`}
      </Typography.Text>
      {/* 合计的口径含已归档的账户（页面上不单独列它们），注明一句——照
          “未折算”旁注的同款小字（F-003 遗留第 16 条；接口的合计响应里
          没有已归档账户的明细，写不了是哪几个） */}
      <Typography.Text type="secondary">
        两项合计含已归档的账户
      </Typography.Text>
      {totals.unconvertedAccountNames.length > 0 && (
        <Typography.Text type="secondary">
          {`${totals.unconvertedAccountNames.length} 个账户的余额未折算（没有汇率数据），不计入合计：${totals.unconvertedAccountNames.join("、")}`}
        </Typography.Text>
      )}
      {hasNegativeCashBalance && (
        <Alert type="warning" showIcon title="有账户的余额为负" />
      )}
    </Flex>
  );
}
