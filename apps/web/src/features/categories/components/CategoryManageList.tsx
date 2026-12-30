"use client";

import {
  Button,
  Card,
  Empty,
  Flex,
  Listy,
  Popconfirm,
  Tag,
  Typography,
} from "antd";
import { AppLinkButton } from "@/components/AppLinkButton";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import type {
  CategoryListResponse,
  CategoryResponse,
} from "@/lib/api/types.gen";
import { useItemAction } from "@/lib/use-item-action";
import { deleteCategory, hideCategory } from "../api";
import { categoryIcon } from "../category-icons";
import { buildCategoryTree, flattenTree, indentLabel } from "../category-tree";
import { HiddenCategories } from "./HiddenCategories";

/** 分类的两个组和它们在页面上的先后：收入组在前、支出组在后（设计 4.2）。 */
const GROUPS = [
  { type: "INCOME", title: "收入" },
  { type: "EXPENSE", title: "支出" },
] as const;

/**
 * 分类管理（设计 4.2、决策 13）：分类按收入、支出两组显示成树（下级缩进），
 * 预置的标「预置」，带图标的显示图标；状态正常的每一项有「编辑」「合并」
 * 「隐藏」，自定义的还有「删除」；已隐藏的折成一栏，交给
 * `HiddenCategories`。隐藏和删除是客户端动作：先确认，成功后刷新服务端的
 * 取数、失败时把接口的说明显示在这一项旁边（骨架在共用的 `useItemAction`）。
 * 新增、编辑、合并进各自的页面，这里只放入口。
 */
export function CategoryManageList({
  categories,
}: {
  categories: CategoryListResponse;
}) {
  const ledger = useCurrentLedger();
  const { pendingId, actionError, run } = useItemAction();

  // 接口已按 sortOrder、标识排好，前端只按状态分成两组，组内的树由公共函数排
  const active = categories.items.filter(
    (category) => category.status === "ACTIVE",
  );
  const hidden = categories.items.filter(
    (category) => category.status === "HIDDEN",
  );

  const renderRow = (entry: { category: CategoryResponse; depth: number }) => {
    const { category, depth } = entry;
    return (
      // 行根带 listitem 的语义、以分类名为可访问名（F-004 遗留第 17 条，
      // 同 HiddenCategories）
      <Flex
        align="center"
        justify="space-between"
        gap={16}
        role="listitem"
        aria-label={category.name}
      >
        <Flex align="center" gap={8}>
          {categoryIcon(category.icon)}
          <span>{indentLabel(depth, category.name)}</span>
          {category.isPreset && <Tag>预置</Tag>}
        </Flex>
        <Flex align="center" gap={8}>
          {actionError?.id === category.id && (
            <Typography.Text type="danger">
              {actionError.message}
            </Typography.Text>
          )}
          <AppLinkButton href={`/settings/categories/${category.id}/edit`}>
            编辑
          </AppLinkButton>
          <AppLinkButton href={`/settings/categories/${category.id}/merge`}>
            合并
          </AppLinkButton>
          <Popconfirm
            title="确定隐藏这个分类吗？"
            okText="确认隐藏"
            cancelText="取消"
            onConfirm={() =>
              run(category.id, () => hideCategory(ledger.id, category.id))
            }
          >
            <Button loading={pendingId === category.id}>隐藏</Button>
          </Popconfirm>
          {!category.isPreset && (
            <Popconfirm
              title="确定删除这个分类吗？"
              okText="确认删除"
              cancelText="取消"
              onConfirm={() =>
                run(category.id, () => deleteCategory(ledger.id, category.id))
              }
            >
              <Button danger loading={pendingId === category.id}>
                删除
              </Button>
            </Popconfirm>
          )}
        </Flex>
      </Flex>
    );
  };

  return (
    <Card
      title="分类管理"
      extra={
        <AppLinkButton href="/settings/categories/new" type="primary">
          新增分类
        </AppLinkButton>
      }
    >
      <Flex vertical gap={16}>
        {active.length === 0 ? (
          <Empty description="还没有分类，先新增一个" />
        ) : (
          GROUPS.map((group) => {
            const rows = flattenTree(buildCategoryTree(active, group.type));
            if (rows.length === 0) {
              return null;
            }
            return (
              <section key={group.type}>
                <Typography.Title level={5}>{group.title}</Typography.Title>
                {/* 行的根带 listitem（见 renderRow），容器带 list 的语义
                    （Listy 把多余的属性透传到根节点） */}
                <Listy
                  role="list"
                  items={rows}
                  rowKey={(row) => row.category.id}
                  virtual={false}
                  itemRender={renderRow}
                />
              </section>
            );
          })
        )}
        {hidden.length > 0 && <HiddenCategories items={hidden} />}
      </Flex>
    </Card>
  );
}
