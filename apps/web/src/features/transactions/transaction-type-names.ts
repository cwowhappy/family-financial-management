import type { TransactionResponse } from "@/lib/api/types.gen";

/** 交易类型的中文名（设计 4.2）：收入、支出、转账。 */
export const TRANSACTION_TYPE_NAMES: Record<
  TransactionResponse["type"],
  string
> = {
  INCOME: "收入",
  EXPENSE: "支出",
  TRANSFER: "转账",
};
