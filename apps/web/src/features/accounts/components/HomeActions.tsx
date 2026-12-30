"use client";

import { Flex } from "antd";
import { AppLinkButton } from "@/components/AppLinkButton";

/**
 * 首页的四个记账入口（设计 4.2）：用共享的 `AppLinkButton`（样式是 antd 的
 * `Button`，普通的点击走客户端导航——antd 6.7.5 的 `Button` 带 `href` 渲染的
 * 是原生的 `<a>`，客户端导航和预取由 `AppLinkButton` 补上）。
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
        <AppLinkButton key={entry.href} href={entry.href}>
          {entry.label}
        </AppLinkButton>
      ))}
    </Flex>
  );
}
