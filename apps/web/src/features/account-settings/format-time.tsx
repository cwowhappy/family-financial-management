import { useSyncExternalStore } from "react";

/**
 * 会话时间的显示格式（设计 4.3）：交给浏览器按 zh-CN 本地化（年月日 + 时:分），
 * 时区用用户浏览器的设置，不在代码里写死。
 */
const DATE_TIME_FORMAT = new Intl.DateTimeFormat("zh-CN", {
  dateStyle: "medium",
  timeStyle: "short",
});

/** 把 ISO 的时间字符串显示成本地的时间文本，例如“2026年1月5日 08:30”；解析不出（坏数据）时显示占位符，不让列表崩掉。 */
export function formatDateTime(isoDateTime: string): string {
  const date = new Date(isoDateTime);
  return Number.isNaN(date.getTime()) ? "—" : DATE_TIME_FORMAT.format(date);
}

// 一次页面的生命周期里时区不会变，不需要订阅任何东西；引用保持稳定
const subscribeNoop = () => () => {};

/**
 * 时间统一在客户端水合之后再格式化（F-004 遗留第 7 条）：服务端渲染和水合
 * 那一刻都用服务端的快照出原始的 ISO 串（两边一致、不再有水合不一致的
 * 警告），水合之后换成 `format` 按浏览器时区格式化的文本。`format` 传
 * 模块级的格式化函数（引用稳定）；渲染列表里一行多处用时配
 * `FormattedDateTime`（钩子不能在循环里调）。
 */
export function useFormattedDateTime(
  isoDateTime: string,
  format: (isoDateTime: string) => string,
): string {
  return useSyncExternalStore(
    subscribeNoop,
    () => format(isoDateTime),
    () => isoDateTime,
  );
}

/** `useFormattedDateTime` 的元素形态：服务端出原始串、水合后换成格式化文本。 */
export function FormattedDateTime({
  iso,
  format,
}: {
  iso: string;
  format: (isoDateTime: string) => string;
}) {
  return <>{useFormattedDateTime(iso, format)}</>;
}
