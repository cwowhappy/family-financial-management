import { redirect } from "next/navigation";
import type { ReactNode } from "react";
import { PublicLayout } from "@/components/PublicLayout";
import { AppShell } from "@/features/app-shell/components/AppShell";
import { NoLedger } from "@/features/app-shell/components/NoLedger";
import { getCurrentLedgers } from "@/features/ledger/server-api";
import { ApiError } from "@/lib/api-client";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";

/** 取账本被要求先改密码时的兜底去处（设计 4.4）。 */
const CHANGE_PASSWORD_PATH = "/change-password";

/**
 * 登录后的外壳（设计 4.2、4.4）：先要求已登录。必须先改密码的用户只可能在
 * 改密码页上（`requireUser` 把其它路径都转走了），这时不带外壳，用公开页面
 * 的居中卡片；其余按当前账本包进应用外壳，并把账本的列表（只取 id、name、
 * type 三样，设计 4.5）和回退标志 `fellBackToPersonal`（设计 4.6）一起交给
 * 外壳。
 */
export default async function AppRouteLayout({
  children,
}: {
  children: ReactNode;
}) {
  const user = await requireUser();
  if (user.mustChangePassword) {
    // 页脚的接口服务状态不显示：健康检查接口对这个状态的用户是 403
    // （安全设计的白名单），显示“连接不上”是错的（设计 4.2）
    return <PublicLayout showFooter={false}>{children}</PublicLayout>;
  }
  let ledgers: LedgerListResponse;
  try {
    // `getCurrentLedgers` 按请求缓存（照 `getCurrentUser`）：页面里的
    // `currentLedgerId()` 也取账本列表时，一次请求只发一个
    ledgers = await getCurrentLedgers();
  } catch (error) {
    if (
      error instanceof ApiError &&
      error.code === "ACC_PASSWORD_CHANGE_REQUIRED"
    ) {
      redirect(CHANGE_PASSWORD_PATH);
    }
    // 其它的错误不吞掉，交给 Next 的错误边界
    throw error;
  }
  const currentLedger = ledgers.items.find(
    (ledger) => ledger.id === ledgers.currentLedgerId,
  );
  if (!currentLedger) {
    // 注册时会建好个人账本，取不到它是异常状态（设计 4.3），给说明和退出的入口
    return <NoLedger user={user} />;
  }
  return (
    <AppShell
      user={user}
      ledger={currentLedger}
      ledgers={ledgers.items.map(({ id, name, type }) => ({ id, name, type }))}
      fellBackToPersonal={ledgers.fellBackToPersonal}
    >
      {children}
    </AppShell>
  );
}
