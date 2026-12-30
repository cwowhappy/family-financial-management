"use client";

import { App, Button, Dropdown } from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { logout } from "@/features/auth/api";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";

/** 用户菜单（设计 4.2）：里面是“账号安全”和“退出登录”，触发器显示用户的名字。 */
export function UserMenu({ user }: { user: UserResponse }) {
  const router = useRouter();
  const { message } = App.useApp();

  // 退出失败时会话还有效，留在当前页可以再点一次；
  // 失败的原因提示出来（接口返回的说明优先，不是接口错误给一句通用的）
  const logoutAndGoToLogin = async () => {
    try {
      await logout();
      // 和登录成功路径一致：replace 之后刷新路由器的状态，清掉旧的缓存内容
      router.replace("/login");
      router.refresh();
    } catch (error) {
      message.error(
        error instanceof ApiError
          ? error.message
          : "退出登录没有成功，请稍后再试",
      );
    }
  };

  return (
    <Dropdown
      trigger={["click"]}
      menu={{
        items: [
          {
            key: "settings",
            label: <Link href="/settings/account">账号安全</Link>,
          },
          { key: "logout", label: "退出登录" },
        ],
        onClick: ({ key }) => {
          if (key === "logout") {
            void logoutAndGoToLogin();
          }
        },
      }}
    >
      {/* 昵称可能没有，回退到用户名 */}
      <Button type="text">{user.nickname || user.username}</Button>
    </Dropdown>
  );
}
