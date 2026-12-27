import Decimal from "decimal.js";

/** 解析不了的坏数据显示的占位符（照 format-time.ts 的做法，不让页面崩）。 */
const PLACEHOLDER = "—";

/**
 * 金额的显示格式（设计 4.3、WEB-U04）：输入是接口给的十进制金额字符串，
 * 输出保留两位小数（多于两位时 ROUND_HALF_UP）、整数部分加千分位的逗号，
 * 负号用 ASCII 的 `-`（不用 Intl 在别的语言环境里可能给出的其它负号）。
 * 不加币种的符号——那是有多币种之后（F-005）的事。
 *
 * `sign` 缺省（`"auto"`）保留输入的符号；`"never"` 去掉负号
 * （流水列表里收入的金额按正数显示时用）。
 */
export function formatAmount(
  amount: string,
  options?: { sign?: "auto" | "never" },
): string {
  let value: Decimal;
  try {
    value = new Decimal(amount);
  } catch {
    return PLACEHOLDER;
  }
  const rounded = value.toDecimalPlaces(2, Decimal.ROUND_HALF_UP);
  const withSign = options?.sign === "never" ? rounded.abs() : rounded;
  const [integerPart, fractionPart] = withSign.toFixed(2).split(".");
  const grouped = integerPart.replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  return `${grouped}.${fractionPart}`;
}
