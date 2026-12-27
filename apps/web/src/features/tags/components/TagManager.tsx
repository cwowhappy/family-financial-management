"use client";

import {
  Button,
  Card,
  Empty,
  Flex,
  Input,
  Listy,
  Popconfirm,
  Typography,
} from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { createTag, deleteTag, renameTag } from "@/features/categories/api";
import { ApiError } from "@/lib/api-client";
import type { TagListResponse, TagResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";

/** 一个账本最多 50 个标签（接口用 TAG_LIMIT_EXCEEDED 判，前端满 50 就禁用输入框）。 */
const TAG_LIMIT = 50;

/**
 * 标签一栏（设计 4.2）：标签列表，每一项「改名」（就地改：一个输入框加
 * 保存、取消）和「删除」（确认）；下面一行输入框加「新增」；显示 N / 50。
 * 新增、改名、删除成功后刷新服务端的取数；新增失败时说明显示在输入框
 * 旁边，改名、删除失败时显示在这一项旁边（骨架在共用的 `useItemAction`）。
 */
export function TagManager({ tags }: { tags: TagListResponse }) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const items = tags.items;
  const full = items.length >= TAG_LIMIT;

  // 新增不是对某一项的动作，失败说明落位在输入框旁边，状态单独放
  const [newName, setNewName] = useState("");
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  // 就地改名的那一项和输入框里的内容
  const [renamingId, setRenamingId] = useState<string | null>(null);
  const [renameValue, setRenameValue] = useState("");
  const { pendingId, actionError, run } = useItemAction();

  const create = async () => {
    setCreating(true);
    setCreateError(null);
    try {
      await createTag(ledger.id, { name: newName });
      setNewName("");
      router.refresh();
    } catch (error) {
      setCreateError(
        error instanceof ApiError ? error.message : "请求没有成功",
      );
    } finally {
      setCreating(false);
    }
  };

  const beginRename = (tag: TagResponse) => {
    setRenamingId(tag.id);
    setRenameValue(tag.name);
  };

  const saveRename = (tag: TagResponse) =>
    run(tag.id, async () => {
      await renameTag(ledger.id, tag.id, { name: renameValue });
      // 成功后退出改名状态；列表由刷新后的服务端重新给
      setRenamingId(null);
    });

  return (
    <Card title="标签">
      <Flex vertical gap={16}>
        {items.length === 0 ? (
          <Empty description="还没有标签" />
        ) : (
          <Listy
            items={items}
            rowKey="id"
            virtual={false}
            itemRender={(tag) =>
              renamingId === tag.id ? (
                <Flex align="center" justify="space-between" gap={16}>
                  <Flex align="center" gap={8}>
                    <Input
                      value={renameValue}
                      onChange={(event) => setRenameValue(event.target.value)}
                      style={{ width: 240 }}
                    />
                    {actionError?.id === tag.id && (
                      <Typography.Text type="danger">
                        {actionError.message}
                      </Typography.Text>
                    )}
                  </Flex>
                  <Flex align="center" gap={8}>
                    <Button
                      type="primary"
                      loading={pendingId === tag.id}
                      onClick={() => saveRename(tag)}
                    >
                      保存
                    </Button>
                    <Button onClick={() => setRenamingId(null)}>取消</Button>
                  </Flex>
                </Flex>
              ) : (
                <Flex align="center" justify="space-between" gap={16}>
                  <span>{tag.name}</span>
                  <Flex align="center" gap={8}>
                    {actionError?.id === tag.id && (
                      <Typography.Text type="danger">
                        {actionError.message}
                      </Typography.Text>
                    )}
                    <Button onClick={() => beginRename(tag)}>改名</Button>
                    <Popconfirm
                      title="确定删除这个标签吗？"
                      okText="确认删除"
                      cancelText="取消"
                      onConfirm={() =>
                        run(tag.id, () => deleteTag(ledger.id, tag.id))
                      }
                    >
                      <Button danger loading={pendingId === tag.id}>
                        删除
                      </Button>
                    </Popconfirm>
                  </Flex>
                </Flex>
              )
            }
          />
        )}
        <Flex align="center" gap={8}>
          <Input
            value={newName}
            onChange={(event) => {
              setNewName(event.target.value);
              // 改了输入就撤掉上一次新增失败的说明，不让它一直留着
              setCreateError(null);
            }}
            placeholder={full ? "标签最多 50 个" : "输入新标签的名称"}
            disabled={full}
            style={{ width: 240 }}
          />
          <Button
            type="primary"
            onClick={create}
            loading={creating}
            disabled={full}
          >
            新增
          </Button>
          <Typography.Text type="secondary">
            {`${items.length} / ${TAG_LIMIT}`}
          </Typography.Text>
          {createError && (
            <Typography.Text type="danger">{createError}</Typography.Text>
          )}
        </Flex>
      </Flex>
    </Card>
  );
}
