import type { Rule } from "antd/es/form";
import Decimal from "decimal.js";

/**
 * 金额的格式和校验（设计 4.3；F-005 设计 4.9）：账户表单和流水表单都用这一份，
 * 从 AccountForm.tsx 抽出来共用，不要各写一份。
 */

/** 金额的格式（设计 4.3）：整数最多 15 位、小数最多两位，提交时原样作为字符串。 */
export const AMOUNT_PATTERN = /^\d{1,15}(\.\d{1,2})?$/;

/**
 * 数字的写法（WEB-U06 的“请输入数字”）：带可选的负号、整数、可选的小数部分；
 * `abc`、`.5`、`1e3` 都不算。负号放行给后面的“大于 0”去报（WEB-U06 规定
 * `-5` 的提示是“金额必须大于 0”），所以这里和 AMOUNT_PATTERN 不一样。
 */
const NUMERIC_AMOUNT_PATTERN = /^-?\d+(\.\d+)?$/;

/**
 * 预填进输入框的金额规范成表单能接受的写法：接口输出的金额带着币种的小数位
 * （F-005 起；比例固定六位），列补的尾零还在，而表单的校验按 `.` 后面的位数
 * 算——原样预填会被自己的“小数最多 N 位小数”拦下。`toFixed()` 去掉末尾多余
 * 的 0（`"12.5000"` → `"12.5"`，`"1000.0000"` → `"1000"`），并且不出现指数
 * 写法。解析不了的和不是有限的数（NaN、Infinity）原样返回，让校验去报。
 */
export function plainAmount(value: string): string {
  if (!value) {
    return value;
  }
  let parsed: Decimal;
  try {
    parsed = new Decimal(value);
  } catch {
    return value;
  }
  return parsed.isFinite() ? parsed.toFixed() : value;
}

/**
 * 金额要大于 0 的校验：值能解析成有限的数就比较大小，解析不了的不报这一条
 * （格式的问题由前面的规则报）。
 */
export function positiveAmount(message: string) {
  return {
    validator: (_rule: unknown, value?: string) => {
      if (!value) {
        return Promise.resolve();
      }
      let parsed: Decimal;
      try {
        parsed = new Decimal(value);
      } catch {
        return Promise.resolve();
      }
      return parsed.isFinite() && parsed.gt(0)
        ? Promise.resolve()
        : Promise.reject(new Error(message));
    },
  };
}

/** 整数部分（负号不算在内）。 */
function integerPartOf(value: string): string {
  return value.replace(/^-/, "").split(".")[0];
}

/** 小数位的位数（没有小数点是 0）；金额的规则和汇率的校验共用这一份。 */
export function decimalPlacesOf(value: string): number {
  const dot = value.indexOf(".");
  return dot < 0 ? 0 : value.length - dot - 1;
}

/** 规则工厂的可选项：`signed` 时期初余额这类可以为负的金额不带“大于 0”那条。 */
export interface AmountRuleOptions {
  signed?: boolean;
}

/**
 * 金额的校验规则按币种的小数位生成（F-005 设计 4.9、WEB-U58）：空 → 数字 →
 * 整数部分最多 15 位 → 小数最多 `decimals` 位 → 大于 0，顺序不变，配合
 * Form.Item 的 `validateFirst` 每条输入只报命中的第一条。小数位那条的文案带
 * 币种名（“日元最多 0 位小数”），不传名是“金额最多 N 位小数”（流水筛选的
 * 金额区间用这一种）。`signed` 时可以为负（账户的期初余额），规则数组里没有
 * “大于 0”那条。
 */
export function amountRulesForDecimals(
  decimals: number,
  currencyName?: string,
  options?: AmountRuleOptions,
): Rule[] {
  const rules: Rule[] = [
    { required: true, message: "请输入金额" },
    { pattern: NUMERIC_AMOUNT_PATTERN, message: "请输入数字" },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !NUMERIC_AMOUNT_PATTERN.test(value) ||
        integerPartOf(value).length <= 15
          ? Promise.resolve()
          : Promise.reject(new Error("金额的整数部分最多 15 位")),
    },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !NUMERIC_AMOUNT_PATTERN.test(value) ||
        decimalPlacesOf(value) <= decimals
          ? Promise.resolve()
          : Promise.reject(
              new Error(`${currencyName ?? "金额"}最多 ${decimals} 位小数`),
            ),
    },
  ];
  if (!options?.signed) {
    rules.push(positiveAmount("金额必须大于 0"));
  }
  return rules;
}
