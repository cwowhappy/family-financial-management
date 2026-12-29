import { describe, expect, it } from "vitest";
import { amountRulesForDecimals, plainAmount } from "./amount-rules";

/**
 * 接口输出的金额带着币种的小数位（F-005 起；比例固定六位），列补的尾零还在，
 * 而表单的校验按 `.` 后面的位数算——原样预填会被自己的“小数最多 N 位小数”
 * 拦下。`plainAmount` 把预填进输入框的值规范成表单能接受的写法（去掉末尾多余的 0）。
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

/**
 * 照 Form.Item 加 `validateFirst` 的语义逐条跑规则：返回命中的第一条提示，
 * 全过返回 null。required 只看空值；validator 的拒绝信息和 antd 一样取
 * Error 的 message。
 */
async function firstMessage(
  rules: ReturnType<typeof amountRulesForDecimals>,
  value?: string,
): Promise<string | null> {
  for (const rule of rules) {
    if ("required" in rule && rule.required && !value) {
      return typeof rule.message === "string" ? rule.message : null;
    }
    if (
      "pattern" in rule &&
      rule.pattern instanceof RegExp &&
      typeof value === "string" &&
      !rule.pattern.test(value)
    ) {
      return typeof rule.message === "string" ? rule.message : null;
    }
    if ("validator" in rule && typeof rule.validator === "function") {
      try {
        await (rule.validator as (r: unknown, v?: string) => Promise<unknown>)(
          {},
          value,
        );
      } catch (error) {
        return error instanceof Error ? error.message : String(error);
      }
    }
  }
  return null;
}

/**
 * 金额的校验规则按币种的小数位生成（WEB-U58）：表驱动钉 0、2、4 位的文案和
 * 次序；期初余额的 `signed` 变体不带“大于 0”那条。
 */
describe("amountRulesForDecimals（校验规则按币种的小数位，WEB-U58）", () => {
  it.each([
    [0, "100.5", "金额最多 0 位小数"],
    [0, "100", null],
    [2, "1.234", "金额最多 2 位小数"],
    [2, "1.23", null],
    [4, "1.23456", "金额最多 4 位小数"],
  ] as const)(
    "不传币种名、小数 %i 位时输入 %j 命中 %j",
    async (decimals, value, expected) => {
      await expect(
        firstMessage(amountRulesForDecimals(decimals), value),
      ).resolves.toBe(expected);
    },
  );

  it("传币种名时小数位的文案带名字（日元最多 0 位小数）", async () => {
    await expect(
      firstMessage(amountRulesForDecimals(0, "日元"), "100.5"),
    ).resolves.toBe("日元最多 0 位小数");
  });

  it("signed 的期初余额：-1000 通过，规则数组里没有大于 0 那条", async () => {
    const rules = amountRulesForDecimals(2, "人民币", { signed: true });
    expect(rules).toHaveLength(4);
    await expect(firstMessage(rules, "-1000")).resolves.toBeNull();
  });

  it("不 signed 时 -5 被大于 0 那条拦下（WEB-U06 的语义不变）", async () => {
    await expect(firstMessage(amountRulesForDecimals(2), "-5")).resolves.toBe(
      "金额必须大于 0",
    );
  });

  it("整数部分 16 位报整数的那条", async () => {
    await expect(
      firstMessage(amountRulesForDecimals(2), "1234567890123456"),
    ).resolves.toBe("金额的整数部分最多 15 位");
  });

  it("空值报请输入金额", async () => {
    await expect(firstMessage(amountRulesForDecimals(2), "")).resolves.toBe(
      "请输入金额",
    );
    await expect(
      firstMessage(amountRulesForDecimals(2), undefined),
    ).resolves.toBe("请输入金额");
  });

  it("次序照旧（空 → 数字 → 整数 → 小数 → 大于 0）：abc 只报请输入数字", async () => {
    await expect(firstMessage(amountRulesForDecimals(2), "abc")).resolves.toBe(
      "请输入数字",
    );
  });
});
