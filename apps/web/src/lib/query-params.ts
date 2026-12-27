/**
 * 读地址栏查询参数的公共读法（设计 4.3、决策 14；F-002 遗留第 7 条）：
 * 只该有一个值的参数取第一个，可重复的参数全收；读法只写这一处，
 * 页面里不再各自判断 `string[]` 和 `undefined`。
 */

/** Next 的服务端页面 `searchParams` 里一个参数可能的形态。 */
export type Param = string | string[] | undefined;

/** 取参数的第一个值；参数没出现或数组为空时是 undefined。 */
export function firstParam(value: Param): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

/**
 * 收下可重复参数的全部取值；不是数组时包成一层，没出现或是空串时是空数组
 * （空串按没传处理，和页面里靠真值判断的口径一致）。
 */
export function listParam(value: Param): string[] {
  if (Array.isArray(value)) {
    return value;
  }
  return value ? [value] : [];
}
