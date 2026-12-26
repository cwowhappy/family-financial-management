"use client";

import { Flex } from "antd";
import Link from "next/link";
import type { ReactNode } from "react";
import type { LedgerResponse, UserResponse } from "@/lib/api/types.gen";
import { CurrentLedgerProvider } from "./current-ledger";
import { UserMenu } from "./UserMenu";

/** 产品名，和根布局 metadata 的 title 一致。 */
const PRODUCT_NAME = "家庭财务管理系统";

/** 导航（设计 4.2）：这个 feature 只有“首页”和“设置”，其余随 feature 加进来。 */
const NAV_ITEMS = [
  { href: "/", label: "首页" },
  { href: "/settings/account", label: "设置" },
];

/**
 * 登录后的应用外壳（设计 4.2）：页头是产品名、导航、当前账本和用户菜单，
 * 当前账本经上下文交给页面里的客户端组件。
 *
 * 最外层用 antd 的组件：主题的 CSS 变量定义在 antd 组件的根元素上
 * （`.css-var-*`，不是 :root），页头的颜色才取得到 `--ant-*` 的值。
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
    <Flex vertical style={{ minHeight: "100vh" }}>
      <Flex
        component="header"
        justify="space-between"
        align="center"
        style={{
          padding: "0 24px",
          minHeight: 64,
          backgroundColor: "var(--ant-color-bg-container)",
          borderBottom: "1px solid var(--ant-color-border-secondary)",
        }}
      >
        <Flex align="center" gap={32}>
          <Link
            href="/"
            style={{ fontSize: 16, fontWeight: 600, color: "inherit" }}
          >
            {PRODUCT_NAME}
          </Link>
          <Flex component="nav" align="center" gap={16}>
            {NAV_ITEMS.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                style={{ color: "inherit" }}
              >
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
      <Flex component="main" vertical style={{ padding: 24 }}>
        <CurrentLedgerProvider ledger={ledger}>
          {children}
        </CurrentLedgerProvider>
      </Flex>
    </Flex>
  );
}
