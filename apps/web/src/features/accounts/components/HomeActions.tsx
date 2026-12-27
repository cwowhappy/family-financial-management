"use client";

import { Button, Flex } from "antd";
import Link from "next/link";

/**
 * 首页的四个记账入口（设计 4.2）：页面到 Task 12 到 14 才有，现在链接过去
 * 是 404，这是预期的。入口用 antd 的 `Button`，导航用 `next/link` 的
 * `Link`（客户端导航和预取）包住它——antd 6.7.5 的 `Button` 也支持 `href`
 * 属性，但那渲染的是原生的 `<a>`，不走 `next/link`。
 */
const ENTRIES = [
  { href: "/transactions/new", label: "记一笔" },
  { href: "/transfers/new", label: "转账" },
  { href: "/accounts", label: "管理账户" },
  { href: "/transactions", label: "全部流水" },
];

/** 首页的记账入口：记一笔、转账、管理账户、全部流水。 */
export function HomeActions() {
  return (
    <Flex wrap="wrap" gap={8}>
      {ENTRIES.map((entry) => (
        <Link key={entry.href} href={entry.href}>
          <Button>{entry.label}</Button>
        </Link>
      ))}
    </Flex>
  );
}
