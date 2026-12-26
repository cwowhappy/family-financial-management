import { describe, expect, it } from "vitest";
import { safeNextPath } from "./routing";

describe("站内跳转地址的校验（WEB-U03）", () => {
  it("站内的相对路径原样返回", () => {
    expect(safeNextPath("/")).toBe("/");
    expect(safeNextPath("/settings/account")).toBe("/settings/account");
    expect(safeNextPath("/change-password?next=%2F")).toBe(
      "/change-password?next=%2F",
    );
  });

  it("绝对地址、协议相对地址和没有斜杠的都回退到默认页", () => {
    expect(safeNextPath("https://evil.example/login")).toBe("/");
    expect(safeNextPath("http://evil.example")).toBe("/");
    expect(safeNextPath("//evil.example")).toBe("/");
    expect(safeNextPath("/\\evil.example")).toBe("/");
    expect(safeNextPath("settings/account")).toBe("/");
    expect(safeNextPath("javascript:alert(1)")).toBe("/");
  });

  it("路径的任何位置出现反斜杠都回退（浏览器把反斜杠当斜杠解析）", () => {
    expect(safeNextPath("/settings\\account")).toBe("/");
    expect(safeNextPath("/settings/account\\")).toBe("/");
  });

  it("路径的任何位置出现控制字符都回退", () => {
    expect(safeNextPath("/foo\u0000bar")).toBe("/");
    expect(safeNextPath("/foo\nbar")).toBe("/");
    expect(safeNextPath("/foo\u007f")).toBe("/");
    // C1 一段（\u0080-\u009f）断言两个端点，把整段钉住
    expect(safeNextPath("/foo\u0080bar")).toBe("/");
    expect(safeNextPath("/foo\u009f")).toBe("/");
  });

  it("空值和空字符串回退", () => {
    expect(safeNextPath(null)).toBe("/");
    expect(safeNextPath(undefined)).toBe("/");
    expect(safeNextPath("")).toBe("/");
  });

  it("指定了回退页面时回退到它", () => {
    expect(safeNextPath("//evil.example", "/dashboard")).toBe("/dashboard");
    expect(safeNextPath("/settings/account", "/dashboard")).toBe(
      "/settings/account",
    );
  });
});
