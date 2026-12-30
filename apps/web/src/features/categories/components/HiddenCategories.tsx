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
import { AppLinkButton } from "@/components/AppLinkButton";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import type { CategoryResponse } from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { unhideCategory } from "../api";
import { categoryIcon } from "../category-icons";

/**
 * 已隐藏的分类（设计 4.2）：默认折叠的一栏，每一项有「取消隐藏」「编辑」
 * 「合并」，不提供隐藏和删除。取消隐藏先确认，成功后刷新服务端的取数、
 * 失败时把接口的说明显示在这一项旁边（骨架在共用的 `useItemAction`）。
 */
export function HiddenCategories({ items }: { items: CategoryResponse[] }) {
  const ledger = useCurrentLedger();
  const { pendingId, actionError, run } = useItemAction();

  return (
    <Collapse
      items={[
        {
          key: "hidden",
          label: `已隐藏（${items.length}）`,
          children: (
            // 行的根带 listitem（见 itemRender），容器带 list 的语义
            // （同 CategoryManageList）
            <Listy
              role="list"
              items={items}
              rowKey="id"
              virtual={false}
              itemRender={(category) => (
                // 行根带 listitem 的语义、以分类名为可访问名（F-004 遗留
                // 第 17 条，同 MemberList）
                <Flex
                  align="center"
                  justify="space-between"
                  gap={16}
                  role="listitem"
                  aria-label={category.name}
                >
                  <Flex align="center" gap={8}>
                    {categoryIcon(category.icon)}
                    <span>{category.name}</span>
                    {category.isPreset && <Tag>预置</Tag>}
                  </Flex>
                  <Flex align="center" gap={8}>
                    {actionError?.id === category.id && (
                      <Typography.Text type="danger">
                        {actionError.message}
                      </Typography.Text>
                    )}
                    <Popconfirm
                      title="确定取消隐藏这个分类吗？"
                      okText="确认取消隐藏"
                      cancelText="取消"
                      onConfirm={() =>
                        run(category.id, () =>
                          unhideCategory(ledger.id, category.id),
                        )
                      }
                    >
                      <Button loading={pendingId === category.id}>
                        取消隐藏
                      </Button>
                    </Popconfirm>
                    <AppLinkButton
                      href={`/settings/categories/${category.id}/edit`}
                    >
                      编辑
                    </AppLinkButton>
                    <AppLinkButton
                      href={`/settings/categories/${category.id}/merge`}
                    >
                      合并
                    </AppLinkButton>
                  </Flex>
                </Flex>
              )}
            />
          ),
        },
      ]}
    />
  );
}
