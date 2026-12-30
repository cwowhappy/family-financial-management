/**
 * 手机号的显示文本（设计 4.2）：接口返回的是 E.164 规范形式，国内号码
 * （`+86` 开头）去掉国家码更好认；别的国家码的号码原样显示。
 */
export function phoneDisplay(phone: string): string {
  return phone.startsWith("+86") ? phone.slice("+86".length) : phone;
}
