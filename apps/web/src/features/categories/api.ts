import { apiClient } from "@/lib/api-client";
import type {
  CategoryListResponse,
  CategoryResponse,
  CreateTagRequest,
  TagListResponse,
  TagResponse,
  UpdateTagRequest,
} from "@/lib/api/types.gen";

/**
 * 账本里的分类列表（接口契约：GET /ledgers/{ledgerId}/categories，200）。
 * `includeHidden` 真时带上 `?includeHidden=true`，连已隐藏的一起返回。
 */
export function listCategories(
  ledgerId: string,
  options: { includeHidden: boolean },
): Promise<CategoryListResponse> {
  const query = options.includeHidden ? "?includeHidden=true" : "";
  return apiClient.get<CategoryListResponse>(
    `/ledgers/${ledgerId}/categories${query}`,
  );
}

/**
 * 隐藏分类（接口契约：POST …/categories/{categoryId}/hide）：这个动作没有
 * 请求正文，成功返回 200 和隐藏后的分类，正文传 `undefined` 就不带
 * `Content-Type`（照 `archiveAccount` 的写法）。
 */
export function hideCategory(
  ledgerId: string,
  categoryId: string,
): Promise<CategoryResponse> {
  return apiClient.post<CategoryResponse>(
    `/ledgers/${ledgerId}/categories/${categoryId}/hide`,
    undefined,
  );
}

/** 取消隐藏分类（接口契约：POST …/categories/{categoryId}/unhide，200 返回分类）。 */
export function unhideCategory(
  ledgerId: string,
  categoryId: string,
): Promise<CategoryResponse> {
  return apiClient.post<CategoryResponse>(
    `/ledgers/${ledgerId}/categories/${categoryId}/unhide`,
    undefined,
  );
}

/** 删除分类（接口契约：DELETE …/categories/{categoryId}）：成功 204、没有内容。 */
export function deleteCategory(
  ledgerId: string,
  categoryId: string,
): Promise<void> {
  return apiClient.delete<void>(
    `/ledgers/${ledgerId}/categories/${categoryId}`,
  );
}

/** 账本里的标签列表，按名称排（接口契约：GET /ledgers/{ledgerId}/tags，200）。 */
export function listTags(ledgerId: string): Promise<TagListResponse> {
  return apiClient.get<TagListResponse>(`/ledgers/${ledgerId}/tags`);
}

/** 新建标签（接口契约：POST /ledgers/{ledgerId}/tags，201 返回建好的标签）。 */
export function createTag(
  ledgerId: string,
  body: CreateTagRequest,
): Promise<TagResponse> {
  return apiClient.post<TagResponse>(`/ledgers/${ledgerId}/tags`, body);
}

/** 改标签的名称（接口契约：PUT /ledgers/{ledgerId}/tags/{tagId}，200 返回改后的标签）。 */
export function renameTag(
  ledgerId: string,
  tagId: string,
  body: UpdateTagRequest,
): Promise<TagResponse> {
  return apiClient.put<TagResponse>(`/ledgers/${ledgerId}/tags/${tagId}`, body);
}

/** 删除标签（接口契约：DELETE /ledgers/{ledgerId}/tags/{tagId}）：成功 204、没有内容。 */
export function deleteTag(ledgerId: string, tagId: string): Promise<void> {
  return apiClient.delete<void>(`/ledgers/${ledgerId}/tags/${tagId}`);
}
