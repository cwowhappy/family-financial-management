"use client";

import { useRouter } from "next/navigation";
import { useRef, useState } from "react";
import { selectCurrentLedger } from "@/features/ledger/api";
import { ApiError } from "@/lib/api-client";

/**
 * 主动退出和解散成功后的收尾（设计 4.3）：先把当前账本切回个人账本、再
 * `router.refresh()`——刷新之前切走，页头就不会因这次自己的操作弹“家庭账本
 * 已无法访问”的提示。切账本失败不拦着刷新：成员关系已经结束，服务端取账本
 * 列表时会回退到个人账本（`fellBackToPersonal`），外壳的回退提示兜底。
 * 退出（`useFamilyAction`）和解散（`DissolveFamilyForm` 的表单提交）共用。
 */
export async function switchToPersonalLedgerThenRefresh(
  personalLedgerId: string,
  router: ReturnType<typeof useRouter>,
): Promise<void> {
  if (personalLedgerId !== "") {
    try {
      await selectCurrentLedger(personalLedgerId);
    } catch {
      // 切换失败不拦着刷新：服务端会回退到个人账本，回退的提示兜底
    }
  }
  router.refresh();
}

/**
 * 家庭页里“做完就走人”的动作（主动退出）的骨架：成功后先切回个人账本再
 * 刷新（上面的共用收尾）；失败时把接口的说明记下来，由调用方显示在动作
 * 旁边；进行中再调一次 `run` 直接忽略。解散是表单提交，走 `useFormSubmit`
 * 加上面的共用收尾，不用这个 hook。
 */
export function useFamilyAction(personalLedgerId: string): {
  /** 动作进行中：按钮的 loading 和 disabled 用 */
  pending: boolean;
  /** 动作失败时接口给的说明 */
  actionError: string | null;
  /** 执行动作：成功后先切回个人账本再刷新；失败时记下说明 */
  run: (action: () => Promise<unknown>) => Promise<void>;
} {
  const router = useRouter();
  const [pending, setPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  // “进行中”的标记：同一事件循环里的第二次调用靠它挡下（照 useFormSubmit）
  const inFlight = useRef(false);

  const run = async (action: () => Promise<unknown>): Promise<void> => {
    if (inFlight.current) {
      return;
    }
    inFlight.current = true;
    setPending(true);
    setActionError(null);
    try {
      await action();
      await switchToPersonalLedgerThenRefresh(personalLedgerId, router);
    } catch (error) {
      setActionError(
        error instanceof ApiError ? error.message : "请求没有成功",
      );
    } finally {
      inFlight.current = false;
      setPending(false);
    }
  };

  return { pending, actionError, run };
}
