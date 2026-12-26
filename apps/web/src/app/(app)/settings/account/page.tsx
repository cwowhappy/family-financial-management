import { Flex } from "antd";
import type { Metadata } from "next";
import { AccountSettingsHeading } from "@/features/account-settings/components/AccountSettingsHeading";
import { ChangePasswordSection } from "@/features/account-settings/components/ChangePasswordSection";
import { SessionList } from "@/features/account-settings/components/SessionList";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "账号安全",
};

/**
 * 设置：账号安全（设计 4.1、4.3）：当前的登录会话和修改密码的表单。
 * 登录态由登录后的布局统一判断，页面自己再要求一次（和改密码页一样，
 * 页面要能独立于布局成立）。
 */
export default async function AccountSettingsPage() {
  await requireUser();
  return (
    <Flex vertical gap={24}>
      <AccountSettingsHeading />
      <SessionList />
      <ChangePasswordSection />
    </Flex>
  );
}
