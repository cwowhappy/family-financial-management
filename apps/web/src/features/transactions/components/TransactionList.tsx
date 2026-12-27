"use client";

import { Button, Card, Empty, Flex, Listy, Tag, Typography } from "antd";
import Link from "next/link";
import type {
  TransactionListResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { TransactionAmount } from "./TransactionAmount";
import { TransactionPagination } from "./TransactionPagination";

/**
 * 流水列表（设计 4.2）：纯展示——接口已经按交易日期倒序、记账时间倒序排好，
 * 前端不再排；每行是一个链接到 `/transactions/{id}` 的整行。转账在列表里是
 * 一行（TXN-I06）：分类的位置显示“转出账户 → 转入账户”。
 *
 * 这个文件必须是客户端组件：它渲染 antd 的 `Listy`，而 `itemRender` 是函数
 * 属性，函数不能从服务端组件跨过 `"use client"` 的边界交给客户端组件
 * （不然页面渲染时抛错；照 `AccountList.tsx` 等三处的先例）。页面传进来的
 * `list`、`accountId` 是纯 JSON，可以序列化。vitest 里没有这条边界、
 * `next build` 也不预渲染动态路由，都照不到它，不要把 `"use client"` 去掉。
 */

/** 空列表“记一笔”的入口：`next` 指回本列表，带账户筛选时把这个账户也带上（记一笔页会预选它）。 */
function recordEntryHref(accountId?: string): string {
  const query = new URLSearchParams({ next: "/transactions" });
  if (accountId) {
    query.set("accountId", accountId);
  }
  return `/transactions/new?${query.toString()}`;
}

/** 列表的一行：日期、类型、分类（转账是两个账户）、账户、备注在左，金额和本金标记在右。 */
function TransactionRow({ transaction }: { transaction: TransactionResponse }) {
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
        {transaction.note && (
          <Typography.Text type="secondary">{transaction.note}</Typography.Text>
        )}
      </Flex>
      <Flex align="center" gap={8}>
        <TransactionAmount transaction={transaction} />
        {transaction.isPrincipalFlow && <Tag>本金</Tag>}
      </Flex>
    </Flex>
  );
}

/** 流水列表：响应、账户筛选（给空列表的入口用）都由服务端页面传进来。 */
export function TransactionList({
  list,
  accountId,
}: {
  list: TransactionListResponse;
  accountId?: string;
}) {
  // “还没有流水”只属于账本里一笔都没有（total 是 0）：越界的页码（比如
  // ?page=999）返回的 items 也是空的，但那是“这一页没有”，提示要分开，
  // 并且照常显示分页，让人能点回有数据的页
  if (list.total === 0) {
    return (
      <Card title="流水">
        <Empty description="还没有流水">
          <Link href={recordEntryHref(accountId)}>
            <Button type="primary">记一笔</Button>
          </Link>
        </Empty>
      </Card>
    );
  }
  return (
    <Card title="流水">
      <Flex vertical gap={16}>
        <Typography.Text type="secondary">共 {list.total} 笔</Typography.Text>
        {list.items.length === 0 ? (
          <Empty description="这一页没有流水" />
        ) : (
          <Listy
            items={list.items}
            rowKey="id"
            virtual={false}
            itemRender={(transaction) => (
              <Link href={`/transactions/${transaction.id}`}>
                <TransactionRow transaction={transaction} />
              </Link>
            )}
          />
        )}
        <TransactionPagination
          page={list.page}
          pageSize={list.pageSize}
          total={list.total}
          accountId={accountId}
        />
      </Flex>
    </Card>
  );
}
