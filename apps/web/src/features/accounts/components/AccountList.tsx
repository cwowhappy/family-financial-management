"use client";

import { Listy } from "antd";
import type { AccountResponse } from "@/lib/api/types.gen";
import { AccountListItem } from "./AccountListItem";

/**
 * 首页的账户列表（设计 4.2、4.7）：一行一个账户（共用的 `AccountListItem`，
 * 不带动作）。`items` 已经是接口排好的顺序（sortOrder 升序、创建时间升序），
 * 不再排。`baseCurrency` 由概览（账本由服务端页面传进来）转给行组件，折算
 * 金额的显示用（WEB-U65）。列表就几个账户，用 `Listy` 不开虚拟滚动。
 */
export function AccountList({
  items,
  baseCurrency,
}: {
  items: AccountResponse[];
  baseCurrency: string;
}) {
  return (
    // 行的根带 listitem（见 AccountListItem），容器带 list 的语义
    // （Listy 把多余的属性透传到根节点）
    <Listy
      role="list"
      items={items}
      rowKey="id"
      virtual={false}
      itemRender={(account) => (
        <AccountListItem account={account} baseCurrency={baseCurrency} />
      )}
    />
  );
}
