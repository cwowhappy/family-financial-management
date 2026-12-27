"use client";

import { Button, Flex, Typography } from "antd";
import { useRouter } from "next/navigation";

/**
 * 流水列表的分页（设计 4.2）：客户端组件，用 `router.push` 换 `?page=`，
 * 服务端页面按新的页码重新取数；带账户筛选时翻页不能把它丢掉。
 * 没有上一页、下一页时不显示对应的按钮。
 */
export function TransactionPagination({
  page,
  pageSize,
  total,
  accountId,
}: {
  page: number;
  pageSize: number;
  total: number;
  accountId?: string;
}) {
  const router = useRouter();
  const totalPages = Math.max(Math.ceil(total / pageSize), 1);

  const goTo = (target: number) => {
    const query = new URLSearchParams({ page: String(target) });
    if (accountId) {
      query.set("accountId", accountId);
    }
    router.push(`/transactions?${query.toString()}`);
  };

  return (
    <Flex align="center" justify="flex-end" gap={16}>
      {page > 1 && <Button onClick={() => goTo(page - 1)}>上一页</Button>}
      <Typography.Text>
        第 {page} 页，共 {totalPages} 页
      </Typography.Text>
      {page < totalPages && (
        <Button onClick={() => goTo(page + 1)}>下一页</Button>
      )}
    </Flex>
  );
}
