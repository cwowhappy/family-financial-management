import { type ApiError } from "./api-client";

/**
 * 接口的错误到表单的映射（设计 4.4）：
 * `details` 里的每一项按 `field` 落到对应的输入框下，没有明细的
 * 在表单上方显示接口返回的说明。
 */

/** 把错误明细按字段落成 `{ 字段: 说明 }`，给 antd 的表单校验状态用。 */
export function fieldErrorsOf(error: ApiError): Record<string, string> {
  const errors: Record<string, string> = {};
  for (const detail of error.details) {
    errors[detail.field] = detail.message;
  }
  return errors;
}

/** 表单上方的说明：没有字段级的明细时是接口返回的说明，否则不显示（undefined）。 */
export function formErrorOf(error: ApiError): string | undefined {
  return error.details.length === 0 ? error.message : undefined;
}
