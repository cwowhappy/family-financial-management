import { Flex } from "antd";
import type { Metadata } from "next";
import { CategoryManageList } from "@/features/categories/components/CategoryManageList";
import { currentLedgerId } from "@/features/ledger/server-api";
import { TagManager } from "@/features/tags/components/TagManager";
import type {
  CategoryListResponse,
  TagListResponse,
} from "@/lib/api/types.gen";
import { requireUser } from "@/lib/auth";
import { serverRequest } from "@/lib/server-request";

export const metadata: Metadata = {
  title: "分类与标签",
};

/**
 * 分类与标签的管理页（设计 4.1、4.2）：上面是分类，下面是标签。服务端
 * 并行取全部分类（带 `includeHidden=true`，已隐藏的折成一栏）和标签，
 * 交给两个客户端组件；新增、编辑、合并分类进各自的页面，这里只放入口。
 * 页面自己再要求一次登录（页面要能独立于布局成立）；取数失败交给
 * Next 的错误边界。
 */
export default async function CategoriesPage() {
  await requireUser();
  const ledgerId = await currentLedgerId();
  const [categories, tags] = await Promise.all([
    serverRequest<CategoryListResponse>(
      `/ledgers/${ledgerId}/categories?includeHidden=true`,
    ),
    serverRequest<TagListResponse>(`/ledgers/${ledgerId}/tags`),
  ]);
  return (
    <Flex vertical gap={24}>
      <CategoryManageList categories={categories} />
      <TagManager tags={tags} />
    </Flex>
  );
}
