import type { TransactionResponse } from "@/lib/api/types.gen";

/** 一笔流水的金额显示的正负：正数、负数、不带正负号。 */
export type AmountSign = "positive" | "negative" | "neutral";

/**
 * 一笔流水金额的正负（设计 4.2 节；决策 09，WEB-U26）：收入是正数、支出
 * 是负数（这两档给流水列表的金额显示用）；转账按所选账户定——没选账户时
 * 照 F-002 一律负数；转出和转入都在所选范围里的不带正负号；只有转入在
 * 所选范围里的是正数；其余（只有转出在，或都不在）是负数。规则只取决于
 * 筛选条件和响应里已有的账户字段，接口不给带符号的金额。
 */
export function transferSign(
  transaction: TransactionResponse,
  selectedAccountIds: readonly string[],
): AmountSign {
  if (transaction.type !== "TRANSFER") {
    return transaction.type === "INCOME" ? "positive" : "negative";
  }
  const selected = new Set(selectedAccountIds);
  const toSelected =
    transaction.toAccountId !== null && selected.has(transaction.toAccountId);
  if (toSelected) {
    return selected.has(transaction.accountId) ? "neutral" : "positive";
  }
  return "negative";
}
