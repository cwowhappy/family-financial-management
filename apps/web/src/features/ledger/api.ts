import { apiClient } from "@/lib/api-client";
import type {
  ChangeLedgerSettingsRequest,
  CurrentLedgerResponse,
  LedgerListResponse,
  LedgerResponse,
} from "@/lib/api/types.gen";

/** 查询用户可见的账本列表和当前的账本（接口契约：GET /ledgers）。 */
export function fetchLedgers(): Promise<LedgerListResponse> {
  return apiClient.get<LedgerListResponse>("/ledgers");
}

/** 选择当前的账本（接口契约：PUT /users/me/current-ledger）。 */
export function selectCurrentLedger(
  ledgerId: string,
): Promise<CurrentLedgerResponse> {
  return apiClient.put<CurrentLedgerResponse>("/users/me/current-ledger", {
    ledgerId,
  });
}

/** 更新账本的设置：启用的币种整体替换（接口契约：PUT /ledgers/{ledgerId}/settings）。 */
export function updateLedgerSettings(
  ledgerId: string,
  body: ChangeLedgerSettingsRequest,
): Promise<LedgerResponse> {
  return apiClient.put<LedgerResponse>(`/ledgers/${ledgerId}/settings`, body);
}
