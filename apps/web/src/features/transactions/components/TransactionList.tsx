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
 * 一行（TXN-I06）：分类的位置显示“转出账户 → 转入账户”。空列表给出
 * “记一笔”的入口，成功后由记一笔页带回 `next` 指的这个列表。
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
  return (
    <Card title="流水">
      {list.items.length === 0 ? (
        <Empty description="还没有流水">
          <Link href={recordEntryHref(accountId)}>
            <Button type="primary">记一笔</Button>
          </Link>
        </Empty>
      ) : (
        <Flex vertical gap={16}>
          <Typography.Text type="secondary">共 {list.total} 笔</Typography.Text>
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
          <TransactionPagination
            page={list.page}
            pageSize={list.pageSize}
            total={list.total}
            accountId={accountId}
          />
        </Flex>
      )}
    </Card>
  );
}
