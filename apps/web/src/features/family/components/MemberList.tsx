"use client";

import { Button, Flex, Listy, Popconfirm, Typography } from "antd";
import {
  FormattedDateTime,
  formatDateTime,
} from "@/features/account-settings/format-time";
import type { MembershipResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { removeMember } from "../api";

/** 角色的说法（设计 4.3 的成员行）。 */
const ROLE_LABELS: Record<string, string> = {
  ADMIN: "管理员",
  MEMBER: "成员",
  READ_ONLY: "只读成员",
};

/**
 * 成员列表（设计 4.3 的第二块，WEB-U08、WEB-U09、WEB-U14）：每一行是档案的
 * 姓名、昵称（用户名）、角色、加入时间。档案为空的成员（数据问题，接口正常
 * 不会给空）姓名的位置顶上昵称。只有管理员（`canRemove`）在非管理员那一行有
 * “移除”，点了先弹确认框；确认后调移除的接口，成功后刷新服务端的取数、
 * 失败时把接口的说明显示在那一行旁边（骨架在共用的 `useItemAction`）。
 */
export function MemberList({
  memberships,
  canRemove,
}: {
  memberships: MembershipResponse[];
  /** 看这份列表的人是不是管理员：只有管理员能移除别人。 */
  canRemove: boolean;
}) {
  const { pendingId, actionError, run } = useItemAction();

  return (
    // 行的根带 listitem（见 itemRender），容器带 list 的语义
    // （Listy 把多余的属性透传到根节点）
    <Listy
      role="list"
      items={memberships}
      rowKey="id"
      virtual={false}
      itemRender={(membership) => (
        // 行根带 listitem 的语义、以昵称为可访问名：Listy 的行容器是普通
        // div、没有列表语义，端到端按角色和名称找行都要这一层（F-004 遗留
        // 第 17 条；档案的姓名可能和别人的昵称相同，用昵称区分行）
        <Flex
          align="center"
          justify="space-between"
          gap={16}
          role="listitem"
          aria-label={membership.nickname}
        >
          <Flex align="center" gap={12}>
            <Typography.Text strong>
              {membership.profile?.name ?? membership.nickname}
            </Typography.Text>
            <Typography.Text>
              {`${membership.nickname}（${membership.username}）`}
            </Typography.Text>
            <Typography.Text>
              {ROLE_LABELS[membership.role] ?? membership.role}
            </Typography.Text>
            <Typography.Text type="secondary">
              {`加入于 `}
              <FormattedDateTime
                iso={membership.joinedAt}
                format={formatDateTime}
              />
            </Typography.Text>
          </Flex>
          <Flex align="center" gap={8}>
            {actionError?.id === membership.id && (
              <Typography.Text type="danger">
                {actionError.message}
              </Typography.Text>
            )}
            {canRemove && membership.role !== "ADMIN" && (
              <Popconfirm
                title="确定移除这个成员吗？"
                okText="确认移除"
                cancelText="取消"
                onConfirm={() =>
                  run(membership.id, () => removeMember(membership.id))
                }
              >
                <Button danger loading={pendingId === membership.id}>
                  移除
                </Button>
              </Popconfirm>
            )}
          </Flex>
        </Flex>
      )}
    />
  );
}
