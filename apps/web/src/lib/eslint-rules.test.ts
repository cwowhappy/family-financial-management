import { ESLint } from "eslint";
import { describe, expect, it } from "vitest";

// 用仓库里真实的 ESLint 配置检查源码（apps/web/eslint.config.mjs）。
// vitest 一律在 apps/web 下运行，ESLint 从这里找配置文件。
async function lint(source: string) {
  const eslint = new ESLint();
  const [result] = await eslint.lintText(source, {
    filePath: "src/lib/sample.ts",
  });
  return result?.messages ?? [];
}

describe("禁止浏览器的本地存储（WEB-U15）", () => {
  it("引用 localStorage、sessionStorage、indexedDB 的代码报错", async () => {
    const messages = await lint(
      [
        "export function readStorage() {",
        "  const token = localStorage.getItem('token');",
        "  const cached = sessionStorage.getItem('cached');",
        "  const db = indexedDB.open('app');",
        "  return { token, cached, db };",
        "}",
      ].join("\n"),
    );
    const violations = messages.filter(
      (message) => message.ruleId === "no-restricted-globals",
    );
    expect(violations).toHaveLength(3);
    const reported = violations.map((message) => message.message).join("\n");
    expect(reported).toContain("localStorage");
    expect(reported).toContain("sessionStorage");
    expect(reported).toContain("indexedDB");
  });

  it("通过 window 或 globalThis 访问存储的代码报错", async () => {
    const messages = await lint(
      [
        "export function readStorage() {",
        "  const token = window.localStorage.getItem('token');",
        "  const cached = globalThis.sessionStorage.getItem('cached');",
        "  window.indexedDB.open('app');",
        "  return { token, cached };",
        "}",
      ].join("\n"),
    );
    const violations = messages.filter(
      (message) => message.ruleId === "no-restricted-properties",
    );
    expect(violations).toHaveLength(3);
    const reported = violations.map((message) => message.message).join("\n");
    expect(reported).toContain("window.localStorage");
    expect(reported).toContain("globalThis.sessionStorage");
    expect(reported).toContain("window.indexedDB");
  });

  it("从 window 或 globalThis 解构存储的代码报错", async () => {
    const messages = await lint(
      [
        "export function readStorage() {",
        "  const { localStorage } = window;",
        "  return localStorage.getItem('token');",
        "}",
      ].join("\n"),
    );
    const violations = messages.filter(
      (message) => message.ruleId === "no-restricted-syntax",
    );
    expect(violations).toHaveLength(1);
    expect(violations[0]?.message).toContain("localStorage");
  });

  it("普通代码不报错", async () => {
    const messages = await lint(
      [
        "export function add(a: number, b: number) {",
        "  return a + b;",
        "}",
      ].join("\n"),
    );
    expect(messages).toHaveLength(0);
  });
});
