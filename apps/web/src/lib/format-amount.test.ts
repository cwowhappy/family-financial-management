import { describe, expect, it } from "vitest";
import { formatAmount } from "./format-amount";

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

  // 照 format-time.ts 的做法：解析不了的坏数据显示占位符，不让页面崩。
  // NaN 和正负无穷不是十进制数，也当坏数据处理（decimal.js 不抛错，要自己挡）
  it.each(["", "abc", "12,34", "--5", "NaN", "Infinity", "-Infinity"])(
    "解析不了的 %j 显示占位符",
    (amount) => {
      expect(formatAmount(amount)).toBe("—");
    },
  );
});
