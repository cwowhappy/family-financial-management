import { describe, expect, it } from "vitest";
import { phoneDisplay } from "./phone-display";

describe("手机号的显示文本（设计 4.2）", () => {
  it("+86 开头的去掉国家码", () => {
    expect(phoneDisplay("+8613900000001")).toBe("13900000001");
  });

  it("别的国家码原样显示", () => {
    expect(phoneDisplay("+14155550123")).toBe("+14155550123");
  });

  it("不带国家码的原样显示", () => {
    expect(phoneDisplay("13900000001")).toBe("13900000001");
  });

  it("只有国家码不报错，返回去掉后的空串", () => {
    expect(phoneDisplay("+86")).toBe("");
  });
});
