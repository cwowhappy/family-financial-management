import { Alert } from "antd";
import type { Metadata } from "next";
import { ChangePasswordForm } from "@/features/account-settings/components/ChangePasswordForm";

export const metadata: Metadata = {
  title: "修改密码",
};

/**
 * 改密码页（设计 4.1、4.3）：密码被重置过的用户在这里改密码。处在
 * “必须先改密码”状态时布局把它包进公开页面的居中卡片，页面自己不再包一层；
 * 成功后回到 `next` 指的页面（WEB-U13）。
 */
export default async function ChangePasswordPage({
  searchParams,
}: PageProps<"/change-password">) {
  const { next } = await searchParams;
  return (
    <>
      <Alert
        type="warning"
        showIcon
        title="这个账号的密码被重置过，要先改密码才能继续使用。"
        style={{ marginBottom: 16 }}
      />
      <ChangePasswordForm next={typeof next === "string" ? next : ""} />
    </>
  );
}
