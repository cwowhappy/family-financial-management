"use client";

import { App } from "antd";
import { useEffect, useRef } from "react";
import { selectCurrentLedger } from "@/features/ledger/api";

/**
 * 回退到个人账本时的提示（设计 4.6，WEB-U33）：不渲染可见的内容，盯着
 * 布局交来的 `fellBackToPersonal`——它从假变成真时（被移除的成员还停在
 * 应用里，外壳和布局都不会重新挂载，全靠这个组件盯着属性的变化）弹一次
 * 提示，并把记住的账本改回个人账本（下次加载账本列表时它又是假）。这一步
 * 失败不重试、不提示：下次加载时属性还是真，会再提示一次。用户直接刷新
 * 页面时第一次渲染就是真，同样提示一次。
 */
export function LedgerFallbackNotice({
  fellBackToPersonal,
  personalLedgerId,
  currentLedgerIsPersonal,
}: {
  fellBackToPersonal: boolean;
  personalLedgerId: string | undefined;
  currentLedgerIsPersonal: boolean;
}) {
  const { message } = App.useApp();
  // 上一次渲染时的值，初始按假算：第一次渲染就是真时也走“变真”的分支
  const previous = useRef(false);

  useEffect(() => {
    const wasFallback = previous.current;
    previous.current = fellBackToPersonal;
    if (
      !wasFallback &&
      fellBackToPersonal &&
      currentLedgerIsPersonal &&
      personalLedgerId
    ) {
      message.info("家庭账本已无法访问，已切换到个人账本");
      void selectCurrentLedger(personalLedgerId).catch(() => undefined);
    }
  }, [fellBackToPersonal, personalLedgerId, currentLedgerIsPersonal, message]);

  return null;
}
