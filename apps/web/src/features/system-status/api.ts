import { apiClient } from "@/lib/api-client";

/** 健康检查接口的返回（接口契约第 3 章）。 */
export interface Health {
  status: string;
  service: string;
  version: string;
}

/** 查询接口服务是否正常。 */
export function fetchHealth(): Promise<Health> {
  return apiClient.get<Health>("/health");
}
