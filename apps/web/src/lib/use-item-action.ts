"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { ApiError } from "@/lib/api-client";

/** 一项动作的失败说明和它所属的那一项，显示在这一项旁边（WEB-U02）。 */
export interface ItemActionError {
  id: string;
  message: string;
}

/**
 * 列表上一项动作的公共状态（F-002 遗留第 10 条；设计 4.3）：账户管理的
 * 归档/取消归档、分类管理的隐藏/取消隐藏/删除、标签的改名/删除都是同一套
 * 骨架——`pendingId` 加 `actionError` 两个状态、成功后 `router.refresh()`
 * 让服务端页面重新取数、失败时把接口的说明显示在那一项旁边。收拢在这里，
 * 三个列表共用；动作本身由调用方给（`run(那一项的标识, 动作)`），要不要
 * 先确认（`Popconfirm`）也由调用方决定，这里不管。不是 ApiError 的失败
 * （连不上服务等）显示「请求没有成功」，照账户管理现状。
 */
export function useItemAction(): {
  /** 正在执行动作的那一项的标识；这一项的按钮 loading 用 */
  pendingId: string | null;
  /** 动作失败的那一项和接口给的说明 */
  actionError: ItemActionError | null;
  /** 执行那一项的动作（返回值在这里用不上，是接口给的分类或标签）：先记下 pending、清掉上一次的错误；成功后刷新，失败时记下说明 */
  run: (id: string, action: () => Promise<unknown>) => Promise<void>;
} {
  const router = useRouter();
  const [pendingId, setPendingId] = useState<string | null>(null);
  const [actionError, setActionError] = useState<ItemActionError | null>(null);

  const run = async (
    id: string,
    action: () => Promise<unknown>,
  ): Promise<void> => {
    setPendingId(id);
    setActionError(null);
    try {
      await action();
      // 服务端重新取数后，列表反映动作的结果
      router.refresh();
    } catch (error) {
      setActionError({
        id,
        message: error instanceof ApiError ? error.message : "请求没有成功",
      });
    } finally {
      setPendingId(null);
    }
  };

  return { pendingId, actionError, run };
}
