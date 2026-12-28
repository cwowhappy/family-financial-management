import "server-only";
import { cache } from "react";
import { ApiError } from "@/lib/api-client";
import { serverRequest } from "@/lib/server-request";
import type {
  FamilyResponse,
  InvitationResponse,
  MemberProfileListResponse,
  MemberProfileResponse,
  MembershipListResponse,
  MembershipResponse,
} from "@/lib/api/types.gen";

/**
 * **只在服务端组件里用**：本模块引了 `server-request`，它读请求的 Cookie
 * （`next/headers`）。开头的 `import "server-only"`（照 `lib/auth.ts` 的写法）
 * 让客户端模块引入它在构建期就报错，不靠注释守。家庭页从这里取当前家庭；
 * 成员档案的列表给家庭页和后面的交易页面用（设计 4.9）。
 *
 * 注意：接口的 `ApiError` 只有 `code`、`details`、`requestId`，没有状态码；
 * “还没有家庭”的 404 的码是 `NOT_FOUND`，只认它，别的错误不吞、照旧抛给
 * Next 的错误边界（照 `app/(app)/layout.tsx` 的写法）。
 */

/**
 * 当前用户的家庭（按请求缓存）：还没有加入任何家庭时接口是 404，这时返回
 * 空、不抛——家庭页靠它区分“没有家庭”和“有家庭”两种形态（设计 4.9）。
 */
export const getCurrentFamily = cache(
  async (): Promise<FamilyResponse | null> => {
    try {
      return await serverRequest<FamilyResponse>("/families/current");
    } catch (error) {
      if (error instanceof ApiError && error.code === "NOT_FOUND") {
        return null;
      }
      throw error;
    }
  },
);

/**
 * 当前家庭的成员档案列表（按请求缓存）：`includeArchived` 为真时连已归档的
 * 一起取（详情页、筛选栏要保留已归档的档案）。还没有家庭时接口是 404，
 * 返回空列表、不抛（个人账本的页面不会用到它，但照 `getCurrentFamily` 的
 * 口径兜住）。
 */
export const listMemberProfiles = cache(
  async (includeArchived: boolean): Promise<MemberProfileResponse[]> => {
    try {
      const response = await serverRequest<MemberProfileListResponse>(
        `/families/current/member-profiles${
          includeArchived ? "?includeArchived=true" : ""
        }`,
      );
      return response.items;
    } catch (error) {
      if (error instanceof ApiError && error.code === "NOT_FOUND") {
        return [];
      }
      throw error;
    }
  },
);

/**
 * 当前家庭的成员列表，只含状态正常的（按请求缓存）：家庭页的“成员”块和
 * “转让管理员”的选项用它。还没有家庭时接口是 404，返回空列表、不抛
 * （口径同 `getCurrentFamily`）。
 */
export const listMemberships = cache(
  async (): Promise<MembershipResponse[]> => {
    try {
      const response = await serverRequest<MembershipListResponse>(
        "/families/current/memberships",
      );
      return response.items;
    } catch (error) {
      if (error instanceof ApiError && error.code === "NOT_FOUND") {
        return [];
      }
      throw error;
    }
  },
);

/**
 * 当前的有效邀请（按请求缓存）：家庭页的“邀请”块用它。没有有效邀请时接口
 * 是 404，返回空、不抛——404 当作没有邀请（设计 4.3），不是错误；其它的
 * 错误照旧抛给 Next 的错误边界。
 */
export const getActiveInvitation = cache(
  async (): Promise<InvitationResponse | null> => {
    try {
      return await serverRequest<InvitationResponse>(
        "/families/current/invitations/active",
      );
    } catch (error) {
      if (error instanceof ApiError && error.code === "NOT_FOUND") {
        return null;
      }
      throw error;
    }
  },
);
