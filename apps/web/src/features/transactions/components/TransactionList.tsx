"use client";

import type { ReactNode } from "react";
import { Button, Card, Empty, Flex, Listy, Tag, Typography } from "antd";
import Link from "next/link";
import { AppLinkButton } from "@/components/AppLinkButton";
import type {
  TransactionListResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { decimalsOf, useCurrencies } from "@/features/currency/api";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { formatAmount, formatWithCurrency } from "@/lib/format-amount";
import { toHref, type TransactionSearch } from "../search-params";
import { transferSign } from "../transfer-direction";
import { TransactionAmount } from "./TransactionAmount";
import { TransactionPagination } from "./TransactionPagination";

/**
 * 流水列表（设计 4.2、4.5）：纯展示——接口已经按交易日期倒序、记账时间倒序
 * 排好，前端不再排；每行是一个链接到 `/transactions/{id}` 的整行。转账在列表
 * 里是一行（TXN-I06）：分类的位置显示“转出账户 → 转入账户”。家庭账本里每行
 * 在账户之后多显示成员的姓名（WEB-U39），个人账本里姓名为空、不显示。
 *
 * 每行的金额符号由 `transferSign` 按所选账户（`accountIds`）定（决策 09）；
 * 汇兑损益行不加收支的正负号（它不进余额，WEB-U60）。多币种的三种行
 * （F-005 设计 4.5、WEB-U60）：外币行在金额后面两行显示原币金额（带币种）
 * 和折算的本位币金额；跨币种转账行显示转入金额（带币种）；损益行在分类的
 * 位置显示类型标签“汇兑收益/汇兑损失”（账户照 `accountId` 解析——接口的
 * `accountName` 就是转入账户）。只启用人民币的账本三种行都不会出现，显示
 * 和现在一样（WEB-U67）。
 *
 * 小数位读币种清单（F-005 更正 4）：本位币的折算金额按 `baseCurrency`、
 * 原币按交易币种（`useCurrencies` 在数据到手时写进模块级的字典，没到手时
 * `decimalsOf` 回落 2，两位币种不受影响）。`baseCurrency` 由服务端页面从
 * `currentLedger()` 传进来，组件不读账本的上下文（更正 2 的口径）。
 *
 * 这个文件必须是客户端组件：它渲染 antd 的 `Listy`，而 `itemRender` 是函数
 * 属性，函数不能从服务端组件跨过 `"use client"` 的边界交给客户端组件
 * （不然页面渲染时抛错；照 `AccountList.tsx` 等三处的先例）。页面传进来的
 * `list`、`accountIds`、`search` 是纯 JSON，可以序列化。vitest 里没有这条
 * 边界、`next build` 也不预渲染动态路由，都照不到它，不要把 `"use client"`
 * 去掉。
 */

/** 空列表“记一笔”的入口：`next` 指回本列表。 */
function recordEntryHref(): string {
  const query = new URLSearchParams({ next: "/transactions" });
  return `/transactions/new?${query.toString()}`;
}

/**
 * 指向详情的链接（需求第 43 条，评审 H）：列表带了条件时把列表的地址编码进
 * `next`，保存、删除之后回到带条件的列表；地址就是 `/transactions`（没有任何
 * 条件、第 1 页）时保持原样、不带 `next`。
 */
function detailHref(id: string, listHref: string): string {
  return listHref === "/transactions"
    ? `/transactions/${id}`
    : `/transactions/${id}?next=${encodeURIComponent(listHref)}`;
}

/** 汇兑损益行的类型标签（WEB-U60）：收入的差额是收益、其余是损失。 */
function gainLossLabel(type: TransactionResponse["type"]): string {
  return type === "INCOME" ? "汇兑收益" : "汇兑损失";
}

/** 金额后面多币种的补充行（F-005 设计 4.5）：外币行两行、跨币种转账一行，其余没有。 */
function extraAmountLines(
  transaction: TransactionResponse,
  baseCurrency: string,
): ReactNode {
  // 汇兑损益行（本位币记的差额）不在这里显示，它只有金额本体一行
  if (transaction.source === "FX_GAIN_LOSS") {
    return null;
  }
  if (transaction.type === "TRANSFER") {
    // 跨币种的转账行显示转入金额（带币种）；同币种的转账不变（WEB-U60）
    if (
      transaction.toCurrency !== null &&
      transaction.toCurrency !== transaction.currency
    ) {
      return (
        <Typography.Text type="secondary">
          {formatWithCurrency(
            transaction.toAmount ?? "—",
            transaction.toCurrency,
          )}
        </Typography.Text>
      );
    }
    return null;
  }
  // 外币行（交易币种不是本位币，或带实扣金额）在金额后面两行：原币（带
  // 币种）和折算的本位币金额（不带后缀，需求第 42、43 条）
  const isForeignRow =
    transaction.currency !== baseCurrency || transaction.settledAmount !== null;
  if (!isForeignRow) {
    return null;
  }
  return (
    <>
      <Typography.Text type="secondary">
        {formatWithCurrency(transaction.amount, transaction.currency)}
      </Typography.Text>
      <Typography.Text type="secondary">
        {formatAmount(transaction.baseAmount, {
          decimals: decimalsOf(baseCurrency),
        })}
      </Typography.Text>
    </>
  );
}

/** 列表的一行：日期、类型、分类（转账是两个账户）、账户、备注在左，金额和本金标记在右。 */
function TransactionRow({
  transaction,
  accountIds,
  baseCurrency,
}: {
  transaction: TransactionResponse;
  accountIds: readonly string[];
  baseCurrency: string;
}) {
  // 汇兑损益行的金额不加收支的正负号、不用收支的颜色（WEB-U60）
  const isGainLoss = transaction.source === "FX_GAIN_LOSS";
  return (
    <Flex align="center" justify="space-between" gap={16}>
      <Flex align="center" gap={16} wrap="wrap">
        <Typography.Text>{transaction.transactionDate}</Typography.Text>
        <Typography.Text>
          {TRANSACTION_TYPE_NAMES[transaction.type]}
        </Typography.Text>
        {transaction.type === "TRANSFER" ? (
          // 转账没有分类（TXN-I06：categoryName 是 null），显示两个账户
          <Typography.Text type="secondary">
            {`${transaction.accountName} → ${transaction.toAccountName}`}
          </Typography.Text>
        ) : isGainLoss ? (
          // 损益行的分类位置显示类型标签（系统代建的分类名也是这两个词，
          // 用 Tag 标出来更醒目；WEB-U60）
          <Tag>{gainLossLabel(transaction.type)}</Tag>
        ) : (
          <Typography.Text type="secondary">
            {transaction.categoryName}
          </Typography.Text>
        )}
        {/* 转账时这一列是转出账户的名称（接口的 accountName 就是转出方）；
            损益行的 accountName 是转入账户（它挂在转入账户名下，需求第 34 条） */}
        <Typography.Text type="secondary">
          {transaction.accountName}
        </Typography.Text>
        {/* 家庭账本的流水带成员档案：账户之后是成员的姓名（WEB-U39）；个人账本为空、不显示 */}
        {transaction.memberProfileName && (
          <Typography.Text type="secondary">
            {transaction.memberProfileName}
          </Typography.Text>
        )}
        {transaction.note && (
          <Typography.Text type="secondary">{transaction.note}</Typography.Text>
        )}
      </Flex>
      <Flex align="center" gap={8}>
        <Flex vertical align="flex-end" gap={2}>
          <TransactionAmount
            transaction={transaction}
            sign={
              isGainLoss ? "neutral" : transferSign(transaction, accountIds)
            }
            decimals={decimalsOf(transaction.currency)}
          />
          {extraAmountLines(transaction, baseCurrency)}
        </Flex>
        {transaction.isPrincipalFlow && <Tag>本金</Tag>}
      </Flex>
    </Flex>
  );
}

/** `total` 是 0、也没有默认日期之外的条件时的空态（WEB-U27）。 */
function NoTransactionsThisMonth() {
  return (
    <Empty description="本月还没有流水">
      <Flex gap={8} justify="center">
        <AppLinkButton href={recordEntryHref()} type="primary">
          记一笔
        </AppLinkButton>
        <AppLinkButton href="/transactions?range=all">查看全部</AppLinkButton>
      </Flex>
    </Empty>
  );
}

/** `total` 是 0、带了条件时的空态（WEB-U27）。 */
function NoMatchingTransactions() {
  return (
    <Empty description="没有找到符合条件的结果">
      <AppLinkButton href="/transactions">清除筛选</AppLinkButton>
    </Empty>
  );
}

/** 流水列表：响应、所选账户、有没有条件和翻页用的条件都由服务端页面传进来。 */
export function TransactionList({
  list,
  accountIds,
  hasUserFilter,
  search,
  baseCurrency,
}: {
  list: TransactionListResponse;
  accountIds: readonly string[];
  hasUserFilter: boolean;
  search: TransactionSearch;
  /** 账本的本位币（页面从 `currentLedger()` 传）：折算金额的小数位和判定外币行用。 */
  baseCurrency: string;
}) {
  // 小数位读币种清单（更正 4）：客户端组件各自调一次，按 queryKey 合并
  useCurrencies();
  if (list.total === 0) {
    return (
      <Card title="流水">
        {hasUserFilter ? (
          <NoMatchingTransactions />
        ) : (
          <NoTransactionsThisMonth />
        )}
      </Card>
    );
  }
  const listHref = toHref(search);
  return (
    <Card title="流水">
      <Flex vertical gap={16}>
        <Typography.Text type="secondary">共 {list.total} 笔</Typography.Text>
        <Listy
          items={list.items}
          rowKey="id"
          virtual={false}
          itemRender={(transaction) => (
            <Link href={detailHref(transaction.id, listHref)}>
              <TransactionRow
                transaction={transaction}
                accountIds={accountIds}
                baseCurrency={baseCurrency}
              />
            </Link>
          )}
        />
        <TransactionPagination
          page={list.page}
          pageSize={list.pageSize}
          total={list.total}
          search={search}
        />
      </Flex>
    </Card>
  );
}
