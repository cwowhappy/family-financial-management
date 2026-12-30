"use client";

import { Alert, Button, Card, Flex, Tag, Typography } from "antd";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { startWechatAuthorization, unbindWechat } from "../api";
import { UnbindPasswordModal } from "./UnbindPasswordModal";

/**
 * 账号安全页的微信一项（设计 4.2）：未绑定时“绑定微信”按钮——点它调
 * 发起授权的接口，拿到 `authorizationUrl` 后跳过去（真实环境是微信的
 * 扫码页，替身环境直接回到本站的回调；跳转用可替换的
 * `window.location.assign`，测试替换它来断言）；已绑定时显示“已绑定”
 * 和“解绑”，不显示任何微信标识（需求第 21 条）。解绑成功后的登录态
 * 刷新由共用的对话框负责（`UnbindPasswordModal`）。
 */
export function WechatSection({ user }: { user: UserResponse }) {
  const [starting, setStarting] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [unbindOpen, setUnbindOpen] = useState(false);

  const startAuthorization = async () => {
    setStarting(true);
    // 上一次的提示不挂着陪用户重试（照 PhoneSection）
    setFormError(null);
    try {
      const { authorizationUrl } = await startWechatAuthorization();
      window.location.assign(authorizationUrl);
    } catch (error) {
      setFormError(
        error instanceof ApiError
          ? error.message
          : "没有发起微信授权，请稍后再试",
      );
    } finally {
      setStarting(false);
    }
  };

  return (
    <Card title="微信">
      <Flex justify="space-between" align="center">
        {user.wechatBound ? (
          <Tag color="processing">已绑定</Tag>
        ) : (
          <Typography.Text>未绑定</Typography.Text>
        )}
        {user.wechatBound ? (
          <Button onClick={() => setUnbindOpen(true)}>解绑</Button>
        ) : (
          <Button
            type="primary"
            loading={starting}
            disabled={starting}
            onClick={() => void startAuthorization()}
          >
            绑定微信
          </Button>
        )}
      </Flex>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      {user.wechatBound && (
        <UnbindPasswordModal
          open={unbindOpen}
          title="解绑微信"
          unbind={(currentPassword) => unbindWechat({ currentPassword })}
          onClose={() => setUnbindOpen(false)}
        />
      )}
    </Card>
  );
}
