import { apiClient } from "@/lib/api-client";
import type {
  RecordTransactionRequest,
  TransactionResponse,
} from "@/lib/api/types.gen";

/**
 * 记一笔或转账（接口契约：POST /ledgers/{ledgerId}/transactions）：正文照
 * 类型组装——收入、支出带 `accountId` 和 `categoryId`，转账带 `fromAccountId`
 * 和 `toAccountId`；`Idempotency-Key` 请求头必填，由这里带上（决策 06）。
 * 记一笔和转账共用这一个方法。
 */
export function recordTransaction(
  ledgerId: string,
  body: RecordTransactionRequest,
  idempotencyKey: string,
): Promise<TransactionResponse> {
  return apiClient.post<TransactionResponse>(
    `/ledgers/${ledgerId}/transactions`,
    body,
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
}

/**
 * 修改流水（接口契约：PUT /ledgers/{ledgerId}/transactions/{transactionId}，
 * 正文和记一笔相同，`type` 必须和原来的一样，否则 422 `TXN_TYPE_IMMUTABLE`）。
 */
export function updateTransaction(
  ledgerId: string,
  transactionId: string,
  body: RecordTransactionRequest,
): Promise<TransactionResponse> {
  return apiClient.put<TransactionResponse>(
    `/ledgers/${ledgerId}/transactions/${transactionId}`,
    body,
  );
}

/**
 * 删除流水（接口契约：DELETE …）：逻辑删除，成功返回 204、没有内容，
 * 正文传 `undefined` 就不带 `Content-Type`。
 */
export function deleteTransaction(
  ledgerId: string,
  transactionId: string,
): Promise<void> {
  return apiClient.delete<void>(
    `/ledgers/${ledgerId}/transactions/${transactionId}`,
  );
}
