"use client";

import { useState } from "react";

/**
 * 记一笔和转账的幂等键（决策 06、接口设计第 6 章）：每次进入表单生成一个
 * UUID，提交失败留在表单时不变，再提交带的还是同一个键；成功后页面跳走，
 * 不需要重置。
 */
export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

/**
 * 提示条上的固定说明（F-002 遗留第 13 条）：409（`IDEMPOTENCY_KEY_REUSED`）
 * 只在同一个键已经成功记下一笔之后才会出现，所以“已经记下了”是准确的——
 * 这句话防止用户在不知情的情况下记出两笔。
 */
export const IDEMPOTENCY_REUSE_NOTE =
  "上一次提交其实已经记下了（可能没有看到成功的提示）；要再记一笔就直接提交，不想重复就先离开这个页面核对。";

/**
 * 表单用的幂等键（挂载时生成一次）和换键的动作：提交撞上 409 时换一个
 * 新键，用户不用离开表单就能直接重交——重交带的是新键，不会再撞。
 */
export function useIdempotencyKey(): [string, () => void] {
  const [key, setKey] = useState(newIdempotencyKey);
  return [key, () => setKey(newIdempotencyKey())];
}
