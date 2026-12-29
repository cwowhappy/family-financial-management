"use client";

import { Flex } from "antd";
import Link from "next/link";
import type { ReactNode } from "react";
import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";
import { CurrentLedgerProvider } from "./current-ledger";
import { LedgerFallbackNotice } from "./LedgerFallbackNotice";
import { LedgerSwitcher, type LedgerItem } from "./LedgerSwitcher";
import { ShellLedgerSync } from "./ShellLedgerSync";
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
  { href: "/settings/ledger", label: "账本设置" },
  { href: "/family", label: "家庭" },
  { href: "/settings/account", label: "设置" },
];

/**
 * 登录后的应用外壳（设计 4.2）：页头是产品名、导航、当前账本和用户菜单，
 * 当前账本经上下文交给页面里的客户端组件。
 *
 * 页头还接收布局交来的账本列表和回退标志：账本列表两项（个人账本和家庭
 * 账本）时显示切换器（设计 4.5），一项时和原来一样只显示名称；回退标志
 * 从假变成真时由 `LedgerFallbackNotice` 弹提示（设计 4.6，WEB-U33）。
 *
 * 最外层用 antd 的组件：主题的 CSS 变量定义在 antd 组件的根元素上
 * （`.css-var-*`，不是 :root），挂在它和它后代上的
 * AppShell.module.css 才取得到 `--ant-*` 的值（设计 4.5）。
 */
export function AppShell({
  user,
  ledger,
  ledgers,
  fellBackToPersonal,
  children,
}: {
  user: UserResponse;
  ledger: LedgerResponse;
  ledgers: LedgerItem[];
  fellBackToPersonal: boolean;
  children: ReactNode;
}) {
  const personalLedgerId = ledgers.find((item) => item.type === "PERSONAL")?.id;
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
          {/* 账本只有一项时只显示名称（WEB-U31）；个人账本和家庭账本两项时
              换成切换器（设计 4.5，WEB-U30）。key 是当前的账本：它在别处
              （另一个标签、另一台设备）被切换后，本页刷新时重挂载切换器，
              下拉显示的选中项回到权威的当前账本 */}
          {ledgers.length > 1 ? (
            <LedgerSwitcher
              key={ledger.id}
              ledgers={ledgers}
              currentLedgerId={ledger.id}
            />
          ) : (
            <span>{ledger.name}</span>
          )}
          <UserMenu user={user} />
        </Flex>
      </Flex>
      <Flex component="main" vertical className={styles.content}>
        <CurrentLedgerProvider ledger={ledger}>
          {children}
          {/* 每次导航之后核一次账本列表（WEB-U46）：布局段跨导航复用，站内
              导航后页面段是新的、页头还是旧的；和上下文比不一致就刷新一次，
              让页头跟上（设计 4.6）。 */}
          <ShellLedgerSync />
        </CurrentLedgerProvider>
      </Flex>
      {/* 不渲染可见内容：只在回退发生时弹提示（设计 4.6） */}
      <LedgerFallbackNotice
        fellBackToPersonal={fellBackToPersonal}
        personalLedgerId={personalLedgerId}
        currentLedgerIsPersonal={ledger.type === "PERSONAL"}
      />
    </Flex>
  );
}
