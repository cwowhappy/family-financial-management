"use client";

import { App, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { selectCurrentLedger } from "@/features/ledger/api";
import { ApiError } from "@/lib/api-client";
import type { LedgerResponse } from "@/lib/api/types.gen";

/** 页头切换器的账本项：布局只交 id、name、type 三样（设计 4.5）。 */
export interface LedgerItem {
  id: string;
  name: string;
  type: LedgerResponse["type"];
}

/** 选项的文字：家庭账本带“家庭”的标记（WEB-U30）。 */
function optionLabel(item: LedgerItem): string {
  return item.type === "FAMILY" ? `${item.name}（家庭）` : item.name;
}

/**
 * 页头的账本切换器（设计 4.5，WEB-U30 到 WEB-U32）：账本列表有两项
 * （个人账本和家庭账本）时替换原来只显示名称的地方。选中另一个调
 * `selectCurrentLedger`，成功后 `router.refresh()` 让页面上的数据整体换成
 * 新账本的；失败时提示，选中项退回原来的账本。切换会刷新整页的数据，
 * 页面上没保存的表单内容会丢（M1 不做提醒）。
 */
export function LedgerSwitcher({
  ledgers,
  currentLedgerId,
}: {
  ledgers: LedgerItem[];
  currentLedgerId: string;
}) {
  const router = useRouter();
  const { message } = App.useApp();
  // 选中项先乐观地跟着点选走，请求进行中的那一段显示新选的账本；失败时退回
  // 布局交来的当前账本（WEB-U32）。乐观值只服务这一次在途的请求：权威的当前
  // 账本在别处被改（另一个标签、另一台设备）时，AppShell 挂载处的
  // key={ledger.id} 会重挂载本组件，本地状态回到新的初始值
  const [selectedId, setSelectedId] = useState(currentLedgerId);
  const [switching, setSwitching] = useState(false);

  const switchTo = async (ledgerId: string) => {
    if (ledgerId === currentLedgerId || switching) {
      return;
    }
    setSelectedId(ledgerId);
    setSwitching(true);
    try {
      await selectCurrentLedger(ledgerId);
      router.refresh();
    } catch (error) {
      message.error(
        error instanceof ApiError
          ? error.message
          : "切换账本没有成功，请稍后再试",
      );
      setSelectedId(currentLedgerId);
    } finally {
      setSwitching(false);
    }
  };

  return (
    <Select
      value={selectedId}
      onChange={(value) => void switchTo(value)}
      options={ledgers.map((item) => ({
        value: item.id,
        label: optionLabel(item),
      }))}
      disabled={switching}
      virtual={false}
    />
  );
}
