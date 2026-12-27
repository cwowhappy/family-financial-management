import { describe, expect, it } from "vitest";
import type { TransactionResponse } from "@/lib/api/types.gen";
import { aTransaction } from "@/features/transactions/test-fixtures";
import { transferSign } from "./transfer-direction";

const CASH_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c80";
const DEBIT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c81";
const CREDIT_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c82";

/** 一笔转账：现金 → 储蓄卡 60（WEB-U26 的前置条件）。 */
function aTransfer(
  overrides: Partial<TransactionResponse> = {},
): TransactionResponse {
  return aTransaction({
    type: "TRANSFER",
    amount: "60.00",
    baseAmount: "60.00",
    accountId: CASH_ID,
    accountName: "现金",
    categoryId: null,
    categoryName: null,
    toAccountId: DEBIT_ID,
    toAccountName: "储蓄卡",
    ...overrides,
  });
}

/**
 * 转账正负按所选账户算（决策 09；设计 4.2 节，WEB-U26）：没选账户时照
 * F-002 一律负数；转出、转入都在所选范围里的不带正负号；只有转入在所选
 * 范围里的是正数；其余（只有转出在，或都不在）是负数。收入正数、支出
 * 负数这两档给流水页的金额显示用（Task 14）。
 */
describe("transferSign（转账的正负按所选账户算，WEB-U26）", () => {
  it.each([
    ["所选账户是空", [], "negative"],
    ["只选了转出账户", [CASH_ID], "negative"],
    ["只选了转入账户", [DEBIT_ID], "positive"],
    ["转出和转入都在所选范围里", [CASH_ID, DEBIT_ID], "neutral"],
    ["转入在所选范围里、转出不在", [DEBIT_ID, CREDIT_ID], "positive"],
    ["只有转出在所选范围里（其余情形）", [CASH_ID, CREDIT_ID], "negative"],
  ] as const)(
    "转账 现金→储蓄卡 60：%s 时是 %s",
    (_label, selectedAccountIds, expected) => {
      expect(transferSign(aTransfer(), selectedAccountIds)).toBe(expected);
    },
  );

  it("不是转账时：收入是正数、支出是负数（设计 4.2 节）", () => {
    expect(transferSign(aTransaction({ type: "INCOME" }), [CASH_ID])).toBe(
      "positive",
    );
    expect(transferSign(aTransaction({ type: "EXPENSE" }), [])).toBe(
      "negative",
    );
  });

  it("转账的转入账户是 null 时按不在所选范围里处理", () => {
    const transfer = aTransfer({ toAccountId: null, toAccountName: null });
    expect(transferSign(transfer, [CASH_ID, DEBIT_ID])).toBe("negative");
  });
});
