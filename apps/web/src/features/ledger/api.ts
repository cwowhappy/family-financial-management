import { apiClient } from "@/lib/api-client";
import type {
  CurrentLedgerResponse,
  LedgerListResponse,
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
