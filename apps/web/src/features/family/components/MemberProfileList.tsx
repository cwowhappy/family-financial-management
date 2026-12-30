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
  // 表单开着（新增或编辑）时行上的归档、取消归档、删除都禁用（F-004 遗留
  // 第 6 条）：不锁的话动了列表，开着的表单对着的就不是刚才那份数据
  const formOpen = creating || editingId !== null;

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
        {/* 换编辑目标要收起新增的表单：表单是就地渲染的，目标变了必须重挂载 */}
        <Button
          onClick={() => {
            setCreating(false);
            setEditingId(profile.id);
          }}
        >
          编辑
        </Button>
        {archivedRow ? (
          <Button
            loading={pendingId === profile.id}
            disabled={formOpen}
            onClick={() =>
              run(profile.id, () => unarchiveMemberProfile(profile.id))
            }
          >
            取消归档
          </Button>
        ) : (
          <Button
            loading={pendingId === profile.id}
            disabled={formOpen}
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
          /* 纯键盘路径下确认框可以开着活过“表单打开”（按钮 disabled 只挡
             鼠标）：表单开着时把还开着的确认框收起，删的动作不会再落到
             开着的表单对着的这份数据上（F-004 遗留第 6 条的保险） */
          open={formOpen ? false : undefined}
        >
          <Button danger loading={pendingId === profile.id} disabled={formOpen}>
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
          // 就地的同一个表单位：换编辑目标（key 换成新档案的 id）或从新增切
          // 到编辑（key 从 "new" 换成 id）时靠 key 重挂载，initialValues 重新
          // 生效——不重挂载的话 antd 的 Form 里还留着上一个目标的值，保存会把
          // A 的数据整体替换进 B 的档案
          key={editing ? editing.id : "new"}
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
          {/* 开编辑表单时清掉编辑目标，反过来同理（见上面“编辑”的 onClick） */}
          <Button
            type="primary"
            onClick={() => {
              setEditingId(null);
              setCreating(true);
            }}
          >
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
