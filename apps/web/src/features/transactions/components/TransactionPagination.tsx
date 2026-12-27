"use client";

import { Button, Flex, Typography } from "antd";
import { useRouter } from "next/navigation";
import { toHref, type TransactionSearch } from "../search-params";

/**
 * 流水列表的分页（设计 4.2）：客户端组件，用 `router.push` 换页，服务端页面
 * 按新的页码重新取数；条件原样带上、只换 `page`（`toHref`，WEB-U28），默认
 * 日期不写进地址。没有上一页、下一页时不显示对应的按钮。
 */
export function TransactionPagination({
  page,
  pageSize,
  total,
  search,
}: {
  page: number;
  pageSize: number;
  total: number;
  search: TransactionSearch;
}) {
  const router = useRouter();
  const totalPages = Math.max(Math.ceil(total / pageSize), 1);

  const goTo = (target: number) => {
    router.push(toHref({ ...search, page: target }));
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
