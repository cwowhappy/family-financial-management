import Decimal from "decimal.js";
import { decimalsOf } from "@/features/currency/api";

/** 解析不了的坏数据显示的占位符（照 format-time.tsx 的做法，不让页面崩）。 */
const PLACEHOLDER = "—";

/**
 * 金额的显示格式（设计 4.3、WEB-U04；F-005 设计 4.9）：输入是接口给的十进制
 * 金额字符串，输出按 `decimals`（缺省 2，行为和两位时一样）舍入
 * （ROUND_HALF_UP）、整数部分加千分位的逗号，负号用 ASCII 的 `-`（不用
 * Intl 在别的语言环境里可能给出的其它负号）。不加币种的符号；带币种代码的
 * 显示用 `formatWithCurrency`。
 *
 * `sign` 缺省（`"auto"`）保留输入的符号；`"never"` 去掉负号
 * （流水列表里收入的金额按正数显示时用）。
 */
export function formatAmount(
  amount: string,
  options?: { sign?: "auto" | "never"; decimals?: number },
): string {
  const decimals = options?.decimals ?? 2;
  let value: Decimal;
  try {
    value = new Decimal(amount);
  } catch {
    return PLACEHOLDER;
  }
  // decimal.js 把 "NaN"、"Infinity"、"-Infinity" 当成合法的数不抛错，
  // try/catch 接不住，要自己挡：它们不是十进制的金额
  if (!value.isFinite()) {
    return PLACEHOLDER;
  }
  const rounded = value.toDecimalPlaces(decimals, Decimal.ROUND_HALF_UP);
  const withSign = options?.sign === "never" ? rounded.abs() : rounded;
  const [integerPart, fractionPart = ""] = withSign
    .toFixed(decimals)
    .split(".");
  const grouped = integerPart.replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  return fractionPart ? `${grouped}.${fractionPart}` : grouped;
}

/**
 * 金额带币种代码的显示（F-005 设计 4.9、WEB-U59）：外币在金额后面空一格带
 * 币种代码（"1,000.00 USD"），本位币不带后缀（"1,000.00"，和现在一样）。
 * 小数位是这个币种的（`decimalsOf`，清单没到手时回落 2）。
 *
 * M1 的本位币固定人民币（F-005 决策 07）：这里是 lib 里的纯函数、不读账本的
 * 上下文，所以把本位币写死成 "CNY"——将来更换本位币时这里要改成读账本。
 */
export function formatWithCurrency(
  amount: string,
  currencyCode: string,
  options?: { sign?: "auto" | "never" },
): string {
  const formatted = formatAmount(amount, {
    ...options,
    decimals: decimalsOf(currencyCode),
  });
  return currencyCode === "CNY" ? formatted : `${formatted} ${currencyCode}`;
}
