import { describe, expect, it } from "vitest";
import { formatDateTime } from "./format-time";

describe("会话时间的显示格式", () => {
  it("按浏览器的本地化显示成 年月日 + 时:分", () => {
    // 用本地时区造时间：显示也用本地时区，断言才不受机器时区影响
    const iso = new Date(2026, 0, 5, 8, 30).toISOString();
    expect(formatDateTime(iso)).toBe("2026年1月5日 08:30");
  });

  // Task 19 评审轻微 5：坏数据不能把整个列表拖崩
  it("解析不出的字符串显示占位符", () => {
    expect(formatDateTime("不是时间")).toBe("—");
  });
});
