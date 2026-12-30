import { Card, Flex } from "antd";
import Link from "next/link";
import type { Metadata } from "next";
import { AccountSettingsHeading } from "@/features/account-settings/components/AccountSettingsHeading";
import { PhoneSection } from "@/features/account-settings/components/PhoneSection";
import { SessionList } from "@/features/account-settings/components/SessionList";
import { WechatCallbackNotice } from "@/features/account-settings/components/WechatCallbackNotice";
import { WechatSection } from "@/features/account-settings/components/WechatSection";
import { requireUser } from "@/lib/auth";

export const metadata: Metadata = {
  title: "账号安全",
};

/**
 * 账号安全（设计 4.1、4.2）：手机号、微信两项，指向改密码页的入口，
 * 和当前的登录会话列表。页面是服务端组件，取当前用户交给手机号、微信
 * 和 `?wechat=` 提示条三个客户端组件；绑定、解绑成功后由它们刷新路由器，
 * 服务端重新取 `/users/me`。改密码不再内嵌表单，只留指向改密码页的入口
 * （需求第 3 条：指向 F-001 已有的改密码页，不再做一份）。
 */
export default async function AccountSettingsPage() {
  const user = await requireUser();
  return (
    <Flex vertical gap={24}>
      <AccountSettingsHeading />
      <WechatCallbackNotice />
      <PhoneSection user={user} />
      <WechatSection user={user} />
      <Card>
        <Link href="/change-password">修改密码</Link>
      </Card>
      <SessionList />
    </Flex>
  );
}
