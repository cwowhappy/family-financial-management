"use client";

import { Alert, Button, Flex } from "antd";
import { useRouter } from "next/navigation";
import { logout } from "@/features/auth/api";
import type { UserResponse } from "@/lib/api/types.gen";

/**
 * 没有可用账本时占的整页（设计 4.3，不应该发生）：注册时会建好个人账本，
 * 取不到账本说明出了异常，给一句说明和退出的入口。
 */
export function NoLedger({ user }: { user: UserResponse }) {
  const router = useRouter();

  // 退出失败时会话还有效，留在当前页可以再点一次（和用户菜单一样）
  const logoutAndGoToLogin = async () => {
    try {
      await logout();
      router.replace("/login");
    } catch {
      // 留在当前页
    }
  };

  return (
    <Flex
      component="main"
      vertical
      justify="center"
      align="center"
      style={{ minHeight: "100vh", padding: 16 }}
    >
      <Flex vertical style={{ width: "100%", maxWidth: 480 }} gap={16}>
        <Alert
          type="warning"
          showIcon
          title={`这个账号（${user.username}）还没有账本`}
          description="请联系产品负责人（搭建这个系统的人）。"
        />
        <Button onClick={logoutAndGoToLogin}>退出登录</Button>
      </Flex>
    </Flex>
  );
}
