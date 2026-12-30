import { apiClient } from "@/lib/api-client";
import type {
  BindPhoneRequest,
  ChangePasswordRequest,
  EmptyResponse,
  SendPhoneCodeRequest,
  SessionListResponse,
  UnbindByPasswordRequest,
  UserResponse,
  WechatAuthorizationResponse,
} from "@/lib/api/types.gen";

/** 修改自己的密码，其它的会话会被退出（接口契约：PUT /users/me/password）。 */
export function changePassword(
  body: ChangePasswordRequest,
): Promise<UserResponse> {
  return apiClient.put<UserResponse>("/users/me/password", body);
}

/** 给要绑定的手机号发一条短信验证码（接口契约：POST /users/me/phone/code）。 */
export function sendPhoneCode(
  body: SendPhoneCodeRequest,
): Promise<EmptyResponse> {
  return apiClient.post<EmptyResponse>("/users/me/phone/code", body);
}

/** 用短信验证码绑定手机号，返回绑定后的当前用户（接口契约：POST /users/me/phone）。 */
export function bindPhone(body: BindPhoneRequest): Promise<UserResponse> {
  return apiClient.post<UserResponse>("/users/me/phone", body);
}

/** 输当前密码解绑手机号，返回解绑后的当前用户（接口契约：POST /users/me/phone/unbind）。 */
export function unbindPhone(
  body: UnbindByPasswordRequest,
): Promise<UserResponse> {
  return apiClient.post<UserResponse>("/users/me/phone/unbind", body);
}

/** 发起微信授权，返回要跳转的授权地址（接口契约：POST /users/me/wechat/authorizations）。 */
export function startWechatAuthorization(): Promise<WechatAuthorizationResponse> {
  return apiClient.post<WechatAuthorizationResponse>(
    "/users/me/wechat/authorizations",
    undefined,
  );
}

/** 输当前密码解绑微信，返回解绑后的当前用户（接口契约：POST /users/me/wechat/unbind）。 */
export function unbindWechat(
  body: UnbindByPasswordRequest,
): Promise<UserResponse> {
  return apiClient.post<UserResponse>("/users/me/wechat/unbind", body);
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
