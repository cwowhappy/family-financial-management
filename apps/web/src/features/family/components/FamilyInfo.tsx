"use client";

import { Button, Flex, Typography } from "antd";
import { useState } from "react";
import type { FamilyResponse } from "@/lib/api/types.gen";
import { familyAvatar } from "../family-avatars";
import { EditFamilyForm } from "./EditFamilyForm";

/** 角色的说法（设计 4.3）：“我是管理员 / 我是成员”。 */
const MY_ROLE_LABELS: Record<string, string> = {
  ADMIN: "我是管理员",
  MEMBER: "我是成员",
  READ_ONLY: "我是只读成员",
};

/**
 * 家庭信息（设计 4.3 的第一块）：头像、名称、“我是管理员/成员”、成员 N/10、
 * 档案 M/20；管理员有“编辑”，点了显示编辑表单。保存成功（`onSaved`）或取消
 * （`onCancel`）后收起表单回到展示——`router.refresh()` 保留客户端组件的
 * 状态，收起要靠这个回调。页面上的其余四块（成员、邀请、成员档案、退出与
 * 解散）在 `app/(app)/family/page.tsx` 里。
 *
 * 要是客户端组件：`Typography.Text` 是挂在 `Typography` 这个对象上的组件，
 * 服务端组件拿到的客户端引用不能取属性（照 `TransactionTotals.tsx` 的注释），
 * 而且“编辑”的展开是有状态的交互。
 */
export function FamilyInfo({ family }: { family: FamilyResponse }) {
  const [editing, setEditing] = useState(false);
  const avatar = familyAvatar(family.avatar);
  const myRoleLabel = MY_ROLE_LABELS[family.myRole] ?? family.myRole;

  if (editing) {
    return (
      <EditFamilyForm
        family={family}
        onCancel={() => setEditing(false)}
        onSaved={() => setEditing(false)}
      />
    );
  }

  return (
    <Flex vertical gap={16}>
      <Flex align="center" gap={12}>
        {avatar && (
          <span style={{ fontSize: 32, lineHeight: 1 }}>{avatar}</span>
        )}
        <Typography.Text strong style={{ fontSize: 20 }}>
          {family.name}
        </Typography.Text>
      </Flex>
      <Flex vertical gap={4}>
        <Typography.Text>{myRoleLabel}</Typography.Text>
        <Typography.Text>{`成员 ${family.memberCount} / 10`}</Typography.Text>
        <Typography.Text>{`档案 ${family.profileCount} / 20`}</Typography.Text>
      </Flex>
      {family.myRole === "ADMIN" && (
        <div>
          <Button onClick={() => setEditing(true)}>编辑</Button>
        </div>
      )}
    </Flex>
  );
}
