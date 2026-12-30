import { apiClient } from "@/lib/api-client";
import type {
  LoginRequest,
  PasswordResetCodeRequest,
  PasswordResetCodeResponse,
  PasswordResetSubmitRequest,
  RegisterRequest,
  UserResponse,
} from "@/lib/api/types.gen";

/** 注册新用户（接口契约：POST /auth/register，返回新建的用户）。 */
export function register(body: RegisterRequest): Promise<UserResponse> {
  return apiClient.post<UserResponse>("/auth/register", body);
}

/** 用用户名和密码登录（接口契约：POST /auth/login）。 */
export function login(body: LoginRequest): Promise<UserResponse> {
  return apiClient.post<UserResponse>("/auth/login", body);
}

/** 退出登录：结束当前的会话（接口契约：POST /auth/logout，没有返回的内容）。 */
export function logout(): Promise<void> {
  return apiClient.post<void>("/auth/logout", undefined);
}

/** 发找回密码的验证码（接口契约：POST /auth/password-reset/code）。`phoneMasked` 为空是没绑定或用户名不存在的同形响应（设计 2.1）。 */
export function sendPasswordResetCode(
  body: PasswordResetCodeRequest,
): Promise<PasswordResetCodeResponse> {
  return apiClient.post<PasswordResetCodeResponse>(
    "/auth/password-reset/code",
    body,
  );
}

/** 提交验证码和新密码完成找回（接口契约：POST /auth/password-reset，没有返回的内容）。 */
export function resetPassword(body: PasswordResetSubmitRequest): Promise<void> {
  return apiClient.post<void>("/auth/password-reset", body);
}
