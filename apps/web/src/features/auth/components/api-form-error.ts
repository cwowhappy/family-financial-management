import type { FormInstance } from "antd";
import { ApiError } from "@/lib/api-client";
import { fieldErrorsOf, formErrorOf } from "@/lib/api-errors";

/**
 * 把接口的错误落回表单（设计 4.4）：`details` 里能对上输入框的按 `field`
 * 用 `form.setFields` 落到对应的输入框下；对不上输入框的合成一句返回，
 * 和没有明细时的接口说明一样，由调用方显示在表单上方。
 */
export function applyApiErrorToForm(
  form: FormInstance,
  error: ApiError,
  knownFields: readonly string[],
): string | null {
  const unmatched: string[] = [];
  const matched: { name: string; errors: string[] }[] = [];
  for (const [field, message] of Object.entries(fieldErrorsOf(error))) {
    if (knownFields.includes(field)) {
      matched.push({ name: field, errors: [message] });
    } else {
      unmatched.push(message);
    }
  }
  if (matched.length > 0) {
    form.setFields(matched);
  }
  return unmatched.length > 0
    ? unmatched.join("；")
    : (formErrorOf(error) ?? null);
}
