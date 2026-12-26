import { apiClient } from "@/lib/api-client";
import type {
  LoginRequest,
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
