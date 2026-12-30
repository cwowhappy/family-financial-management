import { Alert } from "antd";
import type { Metadata } from "next";
import styles from "@/components/form.module.css";
import { ChangePasswordForm } from "@/features/account-settings/components/ChangePasswordForm";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "修改密码",
};

/**
 * 改密码页（设计 4.1、4.3）：处在“必须先改密码”状态时布局把它包进公开页面
 * 的居中卡片，页面自己不再包一层；顶上说明为什么要先改密码（WEB-U13），
 * 成功后回到 `next` 指的页面。普通用户也能在这里改密码，入口在账号安全页
 * （设计 4.2 有意只放一条指向这里的入口、不再内嵌表单），只是顶上没有这条
 * 说明——“密码被重置过”对他们是假话。
 */
export default async function ChangePasswordPage({
  searchParams,
}: PageProps<"/change-password">) {
  const { next } = await searchParams;
  const user = await requireUser();
  return (
    <>
      {user.mustChangePassword && (
        <Alert
          type="warning"
          showIcon
          title="这个账号的密码被重置过，要先改密码才能继续使用。"
          className={styles.hint}
        />
      )}
      <ChangePasswordForm next={typeof next === "string" ? next : ""} />
    </>
  );
}
