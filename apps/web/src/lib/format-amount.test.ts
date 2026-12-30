import { describe, expect, it, vi } from "vitest";
import { formatAmount, formatWithCurrency } from "./format-amount";

// formatWithCurrency 的小数位来自币种清单的同步助手（features/currency/api）：
// 这是纯函数的测试，直接替身让它按表返回（清单怎么取的由 api.test.ts 钉）
vi.mock("../features/currency/api", () => ({
  decimalsOf: (code: string) =>
    ({ CNY: 2, JPY: 0, USD: 2 })[code as "CNY" | "JPY" | "USD"] ?? 2,
}));

describe("金额的显示格式（WEB-U04）", () => {
  // 接口给的是十进制的字符串，显示保留两位小数、整数部分加千分位的逗号
  it.each([
    ["1234.5", "1,234.50"],
    ["0", "0.00"],
    ["-20", "-20.00"],
    ["1000000.00", "1,000,000.00"],
    ["0.05", "0.05"],
  ] as const)("formatAmount(%j) 显示成 %j", (amount, expected) => {
    expect(formatAmount(amount)).toBe(expected);
  });

  // 小数位多于两位时四舍五入到两位（ROUND_HALF_UP）
  it.each([
    ["1.005", "1.01"],
    ["2.675", "2.68"],
  ] as const)("formatAmount(%j) 四舍五入到 %j", (amount, expected) => {
    expect(formatAmount(amount)).toBe(expected);
  });

  it("缺省保留输入的符号（auto）", () => {
    expect(formatAmount("-20", { sign: "auto" })).toBe("-20.00");
    expect(formatAmount("20", { sign: "auto" })).toBe("20.00");
  });

  it("sign 为 never 时去掉负号（收入按正数显示时用）", () => {
    expect(formatAmount("-20", { sign: "never" })).toBe("20.00");
    expect(formatAmount("20", { sign: "never" })).toBe("20.00");
  });

  // 照 format-time.tsx 的做法：解析不了的坏数据显示占位符，不让页面崩。
  // NaN 和正负无穷不是十进制数，也当坏数据处理（decimal.js 不抛错，要自己挡）
  it.each(["", "abc", "12,34", "--5", "NaN", "Infinity", "-Infinity"])(
    "解析不了的 %j 显示占位符",
    (amount) => {
      expect(formatAmount(amount)).toBe("—");
    },
  );
});

/** 显示按币种（WEB-U59）：外币带代码、本位币不带后缀、小数位按币种、缺省不变。 */
describe("金额的显示按币种（WEB-U59）", () => {
  it.each([
    ["1000", "USD", "1,000.00 USD"],
    ["1000", "CNY", "1,000.00"],
  ] as const)(
    "formatWithCurrency(%j, %j) 显示成 %j",
    (amount, code, expected) => {
      expect(formatWithCurrency(amount, code)).toBe(expected);
    },
  );

  it("formatWithCurrency 的 sign 透传给 formatAmount", () => {
    expect(formatWithCurrency("-20", "USD", { sign: "never" })).toBe(
      "20.00 USD",
    );
  });

  it.each([
    ["1000", 0, "1,000"],
    // 5 位小数按 4 位 HALF_UP 舍入（和下一行 3 位的 HALF_UP 同一个道理）
    ["1.23456", 4, "1.2346"],
    ["1.2", 4, "1.2000"],
    ["1.2345", 3, "1.235"],
  ] as const)(
    "formatAmount(%j, { decimals: %i }) 显示成 %j",
    (amount, decimals, expected) => {
      expect(formatAmount(amount, { decimals })).toBe(expected);
    },
  );

  it("不带选项的缺省行为不变（没启用外币的账本显示不变）", () => {
    expect(formatAmount("1234.5")).toBe("1,234.50");
    expect(formatWithCurrency("1234.5", "CNY")).toBe("1,234.50");
  });
});
