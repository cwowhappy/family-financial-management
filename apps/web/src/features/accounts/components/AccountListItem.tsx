"use client";

import { Flex, Typography } from "antd";
import type { ReactNode } from "react";
import {
  ACCOUNT_ICONS,
  type AccountIconKey,
  defaultIconFor,
} from "@/features/accounts/account-icons";
import { ACCOUNT_TYPE_NAMES } from "@/features/accounts/account-type-names";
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

/** 现金账户的余额（WEB-U02）：为负时标红。 */
function cashAmountOf(account: AccountResponse): ReactNode {
  const amount = amountOf(account.balance);
  if ((account.balance ?? "").startsWith("-")) {
    return <Typography.Text type="danger">{amount}</Typography.Text>;
  }
  return amount;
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
 * 账户列表的一行（设计 4.2）：图标、名称、类型、余额（信用卡是欠款、
 * 已用、可用）。首页的列表、账户管理的正常列表和已归档一栏共用；
 * `actions` 是这一行的动作（账户管理里的编辑、归档等），首页不传。
 */
export function AccountListItem({
  account,
  actions,
}: {
  account: AccountResponse;
  actions?: ReactNode;
}) {
  return (
    <Flex align="center" justify="space-between" gap={16}>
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
          : cashAmountOf(account)}
        {actions && (
          <Flex align="center" gap={8}>
            {actions}
          </Flex>
        )}
      </Flex>
    </Flex>
  );
}
