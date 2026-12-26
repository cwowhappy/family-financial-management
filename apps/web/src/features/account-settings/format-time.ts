/**
 * 会话时间的显示格式（设计 4.3）：交给浏览器按 zh-CN 本地化（年月日 + 时:分），
 * 时区用用户浏览器的设置，不在代码里写死。
 */
const DATE_TIME_FORMAT = new Intl.DateTimeFormat("zh-CN", {
  dateStyle: "medium",
  timeStyle: "short",
});

/** 把 ISO 的时间字符串显示成本地的时间文本，例如“2026年1月5日 08:30”。 */
export function formatDateTime(isoDateTime: string): string {
  return DATE_TIME_FORMAT.format(new Date(isoDateTime));
}
