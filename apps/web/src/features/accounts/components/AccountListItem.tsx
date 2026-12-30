"use client";

import { Flex, Typography } from "antd";
import type { ReactNode } from "react";
import {
  ACCOUNT_ICONS,
  type AccountIconKey,
  defaultIconFor,
} from "@/features/accounts/account-icons";
import { ACCOUNT_TYPE_NAMES } from "@/features/accounts/account-type-names";
import { decimalsOf, useCurrencies } from "@/features/currency/api";
import type { AccountResponse } from "@/lib/api/types.gen";
import { formatAmount } from "@/lib/format-amount";

/**
 * 图标只认预置集的键；接口只校验长度、不校验在不在集合里，查不到时按
 * 类型回退到默认的图标，不渲染出空白（设计 4.3）。
 */
function iconOf(account: AccountResponse): ReactNode {
  const preset = ACCOUNT_ICONS[account.icon as AccountIconKey];
  return preset ?? ACCOUNT_ICONS[defaultIconFor(account.type)];
}

/** 接口只在现金账户上给余额、只在信用卡上给信用额度；缺了显示占位符。 */
function amountOf(value: string | null): string {
  return formatAmount(value ?? "—");
}

/**
 * 现金账户的余额（WEB-U02、WEB-U65，用例 v0.6）：为负时标红。折算的本位币
 * 金额（“≈ 3,700.01”，小数位按本位币）和折算日期（“按 {baseBalanceAsOf}
 * 的汇率”，GR-16 的口径）都只给外币账户——需求第 45 条和设计 4.7 都把折算
 * 金额限定在“外币账户”，接口对本位币账户也返回 `baseBalance`（等于余额、
 * 日期是当天），显示出来只是和余额重复的新内容（需求第 51 条：只启用人民币
 * 的账本首页和现在完全一样）；`baseBalance` 为空（没有汇率数据）同样不显示
 * 任何折算内容。
 */
function cashAmountOf(
  account: AccountResponse,
  baseCurrency: string,
): ReactNode {
  const amount = (account.balance ?? "").startsWith("-") ? (
    <Typography.Text type="danger">{amountOf(account.balance)}</Typography.Text>
  ) : (
    amountOf(account.balance)
  );
  return (
    <Flex wrap="wrap" gap={8} align="center" justify="flex-end">
      {amount}
      {account.currency !== baseCurrency && account.baseBalance !== null && (
        <Typography.Text type="secondary">
          ≈{" "}
          {formatAmount(account.baseBalance, {
            decimals: decimalsOf(baseCurrency),
          })}
        </Typography.Text>
      )}
      {account.currency !== baseCurrency &&
        account.baseBalance !== null &&
        account.baseBalanceAsOf !== null && (
          <Typography.Text type="secondary">
            按 {account.baseBalanceAsOf} 的汇率
          </Typography.Text>
        )}
    </Flex>
  );
}

/** 信用卡的额度（WEB-U02、WEB-U03）：欠款、已用、可用；可用为负提示已超限。 */
function creditAmountOf(account: AccountResponse): ReactNode {
  const overLimit = (account.availableCredit ?? "").startsWith("-");
  return (
    <Flex wrap="wrap" gap={8} align="center" justify="flex-end">
      <span>欠款 {amountOf(account.outstanding)}</span>
      <span>已用 {amountOf(account.usedCredit)}</span>
      <span>可用 {amountOf(account.availableCredit)}</span>
      {overLimit && <Typography.Text type="warning">已超限</Typography.Text>}
    </Flex>
  );
}

/**
 * 账户列表的一行（设计 4.2、4.7）：图标、名称、类型、余额（信用卡是欠款、
 * 已用、可用）；外币账户的余额旁有折算的本位币金额（WEB-U65）。首页的列表、
 * 账户管理的正常列表和已归档一栏共用；`actions` 是这一行的动作（账户管理里
 * 的编辑、归档等），首页不传。`baseCurrency` 由父组件传（更正 2：组件不读
 * 账本的上下文）；小数位读币种清单（更正 4），这里调一次 `useCurrencies`
 * 让清单参与取数（同树的调用按 queryKey 合并）。
 */
export function AccountListItem({
  account,
  baseCurrency,
  actions,
}: {
  account: AccountResponse;
  /** 账本的本位币：折算金额的小数位和“是不是外币账户”的判定用。 */
  baseCurrency: string;
  actions?: ReactNode;
}) {
  useCurrencies();
  return (
    <Flex
      align="center"
      justify="space-between"
      gap={16}
      role="listitem"
      aria-label={account.name}
    >
      <Flex align="center" gap={8}>
        {iconOf(account)}
        <Flex vertical>
          <Typography.Text>{account.name}</Typography.Text>
          <Typography.Text type="secondary">
            {ACCOUNT_TYPE_NAMES[account.type]}
          </Typography.Text>
        </Flex>
      </Flex>
      <Flex align="center" gap={16}>
        {account.category === "CREDIT"
          ? creditAmountOf(account)
          : cashAmountOf(account, baseCurrency)}
        {actions && (
          <Flex align="center" gap={8}>
            {actions}
          </Flex>
        )}
      </Flex>
    </Flex>
  );
}
