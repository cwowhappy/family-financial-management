import { describe, expect, it } from "vitest";
import { plainAmount } from "./amount-rules";

/**
 * 接口从数据库读出来的小数带着列的小数位（金额四位、比例六位），而表单的
 * 校验按 `.` 后面的位数算——原样预填会被自己的“小数最多两位”拦下。
 * `plainAmount` 把预填进输入框的值规范成表单能接受的写法（去掉末尾多余的 0）。
 */
describe("plainAmount（预填的金额去掉接口带来的多余小数位）", () => {
  it.each([
    ["12.5000", "12.5"],
    ["1000.0000", "1000"],
    ["10000.5000", "10000.5"],
    ["0.0000", "0"],
    ["0.1", "0.1"],
    ["-50.5000", "-50.5"],
    // 整数部分打满 15 位也不能出现指数写法（输入框里得是能编辑的普通写法）
    ["123456789012345.0000", "123456789012345"],
  ] as const)("plainAmount(%j) 变成 %j", (value, expected) => {
    const result = plainAmount(value);
    expect(result).toBe(expected);
    // 输入框里不能出现 1e+15 这样的指数写法
    expect(result).not.toMatch(/e/i);
  });

  // 解析不了的和不是有限的数原样返回，让表单的校验去报（不在这里改写）
  it.each(["", "abc", "NaN", "Infinity"] as const)(
    "plainAmount(%j) 原样返回",
    (value) => {
      expect(plainAmount(value)).toBe(value);
    },
  );
});
