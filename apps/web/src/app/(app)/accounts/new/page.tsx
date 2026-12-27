import type { Metadata } from "next";
import { AccountForm } from "@/features/accounts/components/AccountForm";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "添加账户",
};

/**
 * 添加账户页（设计 4.1）：不需要取账户的数据——类型、币种、图标的默认值
 * 由表单按当前账本的上下文自己取（新建的账户排在最后，没有排序）。
 * 页面自己再要求一次登录（页面要能独立于布局成立）。
 */
export default async function NewAccountPage() {
  await requireUser();
  return <AccountForm mode="create" />;
}
