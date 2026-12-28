"use client";

import {
  Button,
  Collapse,
  Flex,
  Listy,
  Popconfirm,
  Tag,
  Typography,
} from "antd";
import { useState } from "react";
import type { MemberProfileResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { relationshipLabel } from "../relationship-names";
import {
  archiveMemberProfile,
  deleteMemberProfile,
  unarchiveMemberProfile,
} from "../api";
import { MemberProfileForm } from "./MemberProfileForm";

/**
 * 成员档案（设计 4.3 的第四块，WEB-U21、WEB-U22）：状态正常的每一行是姓名、
 * 与本人关系、出生日期、绑定的成员（昵称）、状态，行上有“编辑”“归档”
 * “删除”（删除先弹确认框）；已归档的折成一栏，每一行有“编辑”“取消归档”
 * “删除”（已归档的也能编辑）。“新增档案”在列表上方，表单和编辑共用
 * （`MemberProfileForm`）。归档、取消归档、删除走 `useItemAction`：成功后
 * 刷新服务端的取数，失败时把接口的说明显示在那一行旁边。
 */
export function MemberProfileList({
  profiles,
}: {
  profiles: MemberProfileResponse[];
}) {
  const { pendingId, actionError, run } = useItemAction();
  const [creating, setCreating] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);

  // 接口已按状态、创建时间排好，前端只按状态分成两组，不再排
  const active = profiles.filter((profile) => profile.status === "ACTIVE");
  const archived = profiles.filter((profile) => profile.status === "ARCHIVED");
  const editing = profiles.find((profile) => profile.id === editingId);

  const renderRow = (profile: MemberProfileResponse, archivedRow: boolean) => (
    <Flex align="center" justify="space-between" gap={16}>
      <Flex align="center" gap={12}>
        <Typography.Text strong>{profile.name}</Typography.Text>
        <Typography.Text>
          {relationshipLabel(profile.relationship)}
        </Typography.Text>
        <Typography.Text type="secondary">
          {profile.birthDate ?? "没有登记出生日期"}
        </Typography.Text>
        <Typography.Text>
          {profile.member?.nickname ?? "未绑定"}
        </Typography.Text>
        {archivedRow ? <Tag>已归档</Tag> : <Tag>正常</Tag>}
      </Flex>
      <Flex align="center" gap={8}>
        {actionError?.id === profile.id && (
          <Typography.Text type="danger">{actionError.message}</Typography.Text>
        )}
        <Button onClick={() => setEditingId(profile.id)}>编辑</Button>
        {archivedRow ? (
          <Button
            loading={pendingId === profile.id}
            onClick={() =>
              run(profile.id, () => unarchiveMemberProfile(profile.id))
            }
          >
            取消归档
          </Button>
        ) : (
          <Button
            loading={pendingId === profile.id}
            onClick={() =>
              run(profile.id, () => archiveMemberProfile(profile.id))
            }
          >
            归档
          </Button>
        )}
        <Popconfirm
          title="确定删除这个档案吗？"
          okText="确认删除"
          cancelText="取消"
          onConfirm={() =>
            run(profile.id, () => deleteMemberProfile(profile.id))
          }
        >
          <Button danger loading={pendingId === profile.id}>
            删除
          </Button>
        </Popconfirm>
      </Flex>
    </Flex>
  );

  return (
    <Flex vertical gap={16}>
      {(creating || editing) && (
        <MemberProfileForm
          profile={editing}
          onCancel={() => {
            setCreating(false);
            setEditingId(null);
          }}
          onSaved={() => {
            setCreating(false);
            setEditingId(null);
          }}
        />
      )}
      {!creating && !editing && (
        <div>
          <Button type="primary" onClick={() => setCreating(true)}>
            新增档案
          </Button>
        </div>
      )}
      {active.length === 0 ? (
        <Typography.Text type="secondary">
          {archived.length > 0 ? "没有状态正常的成员档案" : "还没有成员档案"}
        </Typography.Text>
      ) : (
        <Listy
          items={active}
          rowKey="id"
          virtual={false}
          itemRender={(profile) => renderRow(profile, false)}
        />
      )}
      {archived.length > 0 && (
        <Collapse
          items={[
            {
              key: "archived",
              label: `已归档（${archived.length}）`,
              children: (
                <Listy
                  items={archived}
                  rowKey="id"
                  virtual={false}
                  itemRender={(profile) => renderRow(profile, true)}
                />
              ),
            },
          ]}
        />
      )}
    </Flex>
  );
}
