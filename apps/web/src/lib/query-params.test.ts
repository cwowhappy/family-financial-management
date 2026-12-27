import { describe, expect, it } from "vitest";
import { firstParam, listParam, type Param } from "./query-params";

/**
 * 读地址栏参数的公共读法（设计 4.3、决策 14；F-002 遗留第 7 条）：
 * 只该有一个值的参数取第一个，可重复的参数全收（WEB-U24 的函数部分——
 * 页面读地址栏条件的函数是 Task 14 的，这里只锁两个读法的本身）。
 */
describe("读地址栏参数的公共读法", () => {
  describe("firstParam（只该有一个值的参数取第一个）", () => {
    const cases: Array<[Param, string | undefined]> = [
      ["a", "a"],
      [["a", "b"], "a"],
      [[], undefined],
      [undefined, undefined],
    ];

    it.each(cases)("firstParam(%j) 是 %j", (value, expected) => {
      expect(firstParam(value)).toBe(expected);
    });

    it("重复出现的参数只收第一个：?q=a&q=b 取到 a（WEB-U24）", () => {
      expect(firstParam(["a", "b"])).toBe("a");
    });
  });

  describe("listParam（可重复的参数全收）", () => {
    const cases: Array<[Param, string[]]> = [
      ["x", ["x"]],
      [
        ["x", "y"],
        ["x", "y"],
      ],
      [[], []],
      [undefined, []],
    ];

    it.each(cases)("listParam(%j) 是 %j", (value, expected) => {
      expect(listParam(value)).toEqual(expected);
    });

    it("可重复的参数全收：?accountId=x&accountId=y 是 x 和 y（WEB-U24）", () => {
      expect(listParam(["x", "y"])).toEqual(["x", "y"]);
    });
  });
});
