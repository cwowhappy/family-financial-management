"use client";

import { Alert, App, Button, Flex } from "antd";
import { useRouter } from "next/navigation";
import { logout } from "@/features/auth/api";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import styles from "./NoLedger.module.css";

/**
 * 没有可用账本时占的整页（设计 4.3，不应该发生）：注册时会建好个人账本，
 * 取不到账本说明出了异常，给一句说明和退出的入口。
 */
export function NoLedger({ user }: { user: UserResponse }) {
  const router = useRouter();
  const { message } = App.useApp();

  // 退出失败时会话还有效，留在当前页可以再点一次（和用户菜单一样）；
  // 失败的原因提示出来（接口返回的说明优先，不是接口错误给一句通用的）
  const logoutAndGoToLogin = async () => {
    try {
      await logout();
      // 和登录成功路径一致：replace 之后刷新路由器的状态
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
    <Flex
      component="main"
      vertical
      justify="center"
      align="center"
      className={styles.page}
    >
      <Flex vertical gap={16} className={styles.body}>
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
