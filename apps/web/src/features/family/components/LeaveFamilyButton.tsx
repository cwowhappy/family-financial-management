"use client";

import { Button, Flex, Popconfirm, Typography } from "antd";
import { leaveFamily } from "../api";
import { useFamilyAction } from "./use-family-action";

/**
 * 退出家庭（设计 4.3 的第五块，非管理员看到，WEB-U17）：先弹确认框，写明
 * 会失去家庭账本的访问权、留下的流水保留；确认后调退出的接口，成功后先把
 * 当前账本切回个人账本再刷新（骨架在共用的 `useFamilyAction`），失败时把
 * 接口的说明显示在按钮旁边。
 */
export function LeaveFamilyButton({
  personalLedgerId,
}: {
  personalLedgerId: string;
}) {
  const { pending, actionError, run } = useFamilyAction(personalLedgerId);

  return (
    <Flex vertical gap={12}>
      <Flex align="center" gap={12}>
        {actionError && (
          <Typography.Text type="danger">{actionError}</Typography.Text>
        )}
        <Popconfirm
          title="确定退出这个家庭吗？"
          description="退出后将失去家庭账本的访问权，你留下的流水会保留。"
          okText="确认退出"
          cancelText="取消"
          onConfirm={() => run(() => leaveFamily())}
        >
          <Button danger loading={pending} disabled={pending}>
            退出家庭
          </Button>
        </Popconfirm>
      </Flex>
    </Flex>
  );
}
