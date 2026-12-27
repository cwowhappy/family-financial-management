import { Alert, Flex, Typography } from "antd";
import type { AccountTotals as AccountTotalsData } from "@/lib/api/types.gen";
import { formatAmount } from "@/lib/format-amount";

/**
 * 首页的两项合计（设计 4.2、WEB-U02）：数字用接口给的 `totals`
 * （账本里全部账户、含已归档的合计），前端不重算。现金账户里有
 * 余额为负的时，在合计下方提示。
 */
export function AccountTotals({
  totals,
  hasNegativeCashBalance,
}: {
  totals: AccountTotalsData;
  hasNegativeCashBalance: boolean;
}) {
  return (
    <Flex vertical gap={8}>
      <Typography.Text>
        现金账户余额合计 {formatAmount(totals.cashBalance)}
      </Typography.Text>
      <Typography.Text>
        信用账户欠款合计 {formatAmount(totals.creditOutstanding)}
      </Typography.Text>
      {hasNegativeCashBalance && (
        <Alert type="warning" showIcon title="有账户的余额为负" />
      )}
    </Flex>
  );
}
