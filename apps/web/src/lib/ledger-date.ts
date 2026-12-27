/**
 * 账本时区的“今天”（GR-26、设计 4.3）：业务日期一律按 `Asia/Shanghai` 算，
 * 不用浏览器本机的日期，出差时才不会记错天；持续集成的机器是 UTC，
 * 本机是上海，用 Intl 按 `timeZone` 取年月日（`formatToParts` 最稳），
 * 结果和运行环境的时区无关。
 */
const LEDGER_ZONE = "Asia/Shanghai";

const LEDGER_DATE_FORMAT = new Intl.DateTimeFormat("en-CA", {
  timeZone: LEDGER_ZONE,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

/** 账本时区（Asia/Shanghai）的“今天”，返回 `YYYY-MM-DD`（WEB-U18）。 */
export function todayInLedgerZone(now: Date = new Date()): string {
  const part = (type: Intl.DateTimeFormatPartTypes): string => {
    const value = LEDGER_DATE_FORMAT.formatToParts(now).find(
      (p) => p.type === type,
    )?.value;
    // 选项钉死了年月日，取不到说明环境坏了：按约定抛程序错误，不静默吞掉
    if (value === undefined) {
      throw new Error(`Intl 没有给出账本时区日期的某个部件：${type}`);
    }
    return value;
  };
  return `${part("year")}-${part("month")}-${part("day")}`;
}
