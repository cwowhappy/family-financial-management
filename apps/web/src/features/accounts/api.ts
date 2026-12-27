import { apiClient } from "@/lib/api-client";
import type {
  AccountResponse,
  CreateAccountRequest,
  UpdateAccountRequest,
} from "@/lib/api/types.gen";

/** 新建账户，排在账本里现有账户的最后（接口契约：POST /ledgers/{ledgerId}/accounts，201 返回建好的账户）。 */
export function createAccount(
  ledgerId: string,
  body: CreateAccountRequest,
): Promise<AccountResponse> {
  return apiClient.post<AccountResponse>(`/ledgers/${ledgerId}/accounts`, body);
}

/** 修改账户（接口契约：PUT /ledgers/{ledgerId}/accounts/{accountId}）。 */
export function updateAccount(
  ledgerId: string,
  accountId: string,
  body: UpdateAccountRequest,
): Promise<AccountResponse> {
  return apiClient.put<AccountResponse>(
    `/ledgers/${ledgerId}/accounts/${accountId}`,
    body,
  );
}

/**
 * 归档账户（接口契约：POST …/archive）：这两个动作没有请求正文，
 * 成功返回 204、没有内容，正文传 `undefined` 就不带 `Content-Type`。
 */
export function archiveAccount(
  ledgerId: string,
  accountId: string,
): Promise<void> {
  return apiClient.post<void>(
    `/ledgers/${ledgerId}/accounts/${accountId}/archive`,
    undefined,
  );
}

/** 取消归档账户（接口契约：POST …/unarchive，同归档：没有正文，成功 204）。 */
export function unarchiveAccount(
  ledgerId: string,
  accountId: string,
): Promise<void> {
  return apiClient.post<void>(
    `/ledgers/${ledgerId}/accounts/${accountId}/unarchive`,
    undefined,
  );
}
