import Decimal from "decimal.js";

/**
 * 金额的格式和校验（设计 4.3）：账户表单和流水表单都用这一份，
 * 从 AccountForm.tsx 抽出来共用，不要各写一份。
 */

/** 金额的格式（设计 4.3）：整数最多 15 位、小数最多两位，提交时原样作为字符串。 */
export const AMOUNT_PATTERN = /^\d{1,15}(\.\d{1,2})?$/;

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
