import { apiClient } from "@/lib/api-client";
import type {
  ChangePasswordRequest,
  SessionListResponse,
  UserResponse,
} from "@/lib/api/types.gen";

/** 修改自己的密码，其它的会话会被退出（接口契约：PUT /users/me/password）。 */
export function changePassword(
  body: ChangePasswordRequest,
): Promise<UserResponse> {
  return apiClient.put<UserResponse>("/users/me/password", body);
}

/** 查询当前登录的会话列表（接口契约：GET /auth/sessions）。 */
export function fetchSessions(): Promise<SessionListResponse> {
  return apiClient.get<SessionListResponse>("/auth/sessions");
}

/** 结束一个会话（接口契约：DELETE /auth/sessions/{sessionId}，没有返回的内容）。 */
export function revokeSession(sessionId: string): Promise<void> {
  // 标识来自接口的响应，拼进路径前编码一次是零成本的防御
  return apiClient.delete<void>(
    `/auth/sessions/${encodeURIComponent(sessionId)}`,
  );
}
