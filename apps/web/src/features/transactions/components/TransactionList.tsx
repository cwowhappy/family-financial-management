"use client";

import { Button, Card, Empty, Flex, Listy, Tag, Typography } from "antd";
import Link from "next/link";
import type {
  TransactionListResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { toHref, type TransactionSearch } from "../search-params";
import { transferSign } from "../transfer-direction";
import { TransactionAmount } from "./TransactionAmount";
import { TransactionPagination } from "./TransactionPagination";

/**
 * 流水列表（设计 4.2）：纯展示——接口已经按交易日期倒序、记账时间倒序排好，
 * 前端不再排；每行是一个链接到 `/transactions/{id}` 的整行。转账在列表里是
 * 一行（TXN-I06）：分类的位置显示“转出账户 → 转入账户”。家庭账本里每行在
 * 账户之后多显示成员的姓名（WEB-U39），个人账本里姓名为空、不显示。
 *
 * 每行的金额符号由 `transferSign` 按所选账户（`accountIds`）定（决策 09）。
 * 空态有两种（WEB-U27）：没有条件时是“本月还没有流水”（默认日期不算条件，
 * `hasUserFilter` 为假），有条件时是“没有找到符合条件的结果”。页码越界在
 * 服务端页面里重定向，“这一页没有流水”不会再出现。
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

/** 列表的一行：日期、类型、分类（转账是两个账户）、账户、备注在左，金额和本金标记在右。 */
function TransactionRow({
  transaction,
  accountIds,
}: {
  transaction: TransactionResponse;
  accountIds: readonly string[];
}) {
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
        ) : (
          <Typography.Text type="secondary">
            {transaction.categoryName}
          </Typography.Text>
        )}
        {/* 转账时这一列是转出账户的名称（接口的 accountName 就是转出方） */}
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
        <TransactionAmount
          transaction={transaction}
          sign={transferSign(transaction, accountIds)}
        />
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
        <Link href={recordEntryHref()}>
          <Button type="primary">记一笔</Button>
        </Link>
        <Link href="/transactions?range=all">
          <Button>查看全部</Button>
        </Link>
      </Flex>
    </Empty>
  );
}

/** `total` 是 0、带了条件时的空态（WEB-U27）。 */
function NoMatchingTransactions() {
  return (
    <Empty description="没有找到符合条件的结果">
      <Link href="/transactions">
        <Button>清除筛选</Button>
      </Link>
    </Empty>
  );
}

/** 流水列表：响应、所选账户、有没有条件和翻页用的条件都由服务端页面传进来。 */
export function TransactionList({
  list,
  accountIds,
  hasUserFilter,
  search,
}: {
  list: TransactionListResponse;
  accountIds: readonly string[];
  hasUserFilter: boolean;
  search: TransactionSearch;
}) {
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
