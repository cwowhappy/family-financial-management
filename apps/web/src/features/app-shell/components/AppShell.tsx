"use client";

import { Flex } from "antd";
import Link from "next/link";
import type { ReactNode } from "react";
import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";
import { CurrentLedgerProvider } from "./current-ledger";
import { UserMenu } from "./UserMenu";
import styles from "./AppShell.module.css";

/** 产品名，和根布局 metadata 的 title 一致。 */
const PRODUCT_NAME = "家庭财务管理系统";

/** 导航（设计 4.1）：F-002 起有首页、流水、账户和设置，其余随 feature 加进来。 */
const NAV_ITEMS = [
  { href: "/", label: "首页" },
  { href: "/transactions", label: "流水" },
  { href: "/accounts", label: "账户" },
  { href: "/settings/categories", label: "分类与标签" },
  { href: "/settings/account", label: "设置" },
];

/**
 * 登录后的应用外壳（设计 4.2）：页头是产品名、导航、当前账本和用户菜单，
 * 当前账本经上下文交给页面里的客户端组件。
 *
 * 最外层用 antd 的组件：主题的 CSS 变量定义在 antd 组件的根元素上
 * （`.css-var-*`，不是 :root），挂在它和它后代上的
 * AppShell.module.css 才取得到 `--ant-*` 的值（设计 4.5）。
 */
export function AppShell({
  user,
  ledger,
  children,
}: {
  user: UserResponse;
  ledger: LedgerResponse;
  children: ReactNode;
}) {
  return (
    <Flex vertical className={styles.shell}>
      <Flex
        component="header"
        justify="space-between"
        align="center"
        className={styles.header}
      >
        <Flex align="center" gap={32}>
          <Link href="/" className={styles.product}>
            {PRODUCT_NAME}
          </Link>
          <Flex component="nav" align="center" gap={16}>
            {NAV_ITEMS.map((item) => (
              <Link key={item.href} href={item.href} className={styles.navLink}>
                {item.label}
              </Link>
            ))}
          </Flex>
        </Flex>
        <Flex align="center" gap={16}>
          {/* 账本只有一个，切换器只显示名称（设计 4.2）；能切换多个账本时再做成切换器 */}
          <span>{ledger.name}</span>
          <UserMenu user={user} />
        </Flex>
      </Flex>
      <Flex component="main" vertical className={styles.content}>
        <CurrentLedgerProvider ledger={ledger}>
          {children}
        </CurrentLedgerProvider>
      </Flex>
    </Flex>
  );
}
