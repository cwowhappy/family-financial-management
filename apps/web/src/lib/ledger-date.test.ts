import { describe, expect, it } from "vitest";
import { todayInLedgerZone } from "./ledger-date";

describe("账本时区的“今天”（WEB-U18）", () => {
  // 时钟拨到 UTC 的 2026-12-27 16:30，上海已经是 12-28 00:30
  it("UTC 16:30 返回上海的 12-28", () => {
    expect(todayInLedgerZone(new Date("2026-12-27T16:30:00Z"))).toBe(
      "2026-12-28",
    );
  });

  // 刚跨过零点前一秒：还是 12-27，证明边界按秒算
  it("UTC 15:59:59 返回上海的 12-27", () => {
    expect(todayInLedgerZone(new Date("2026-12-27T15:59:59Z"))).toBe(
      "2026-12-27",
    );
  });

  // WEB-U24 的“跨年那一刻”：UTC 的 2026-12-31 16:30，上海已是 2027-01-01
  it("UTC 2026-12-31 16:30 返回上海的 2027-01-01（WEB-U24 跨年那一刻）", () => {
    expect(todayInLedgerZone(new Date("2026-12-31T16:30:00Z"))).toBe(
      "2027-01-01",
    );
  });
});
