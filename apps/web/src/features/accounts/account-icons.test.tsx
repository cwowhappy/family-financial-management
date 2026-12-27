import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import {
  ACCOUNT_ICONS,
  type AccountIconKey,
  type AccountTypeValue,
  defaultIconFor,
} from "./account-icons";

// 接口契约里账户类型的五个取值（types.gen.ts：AccountResponse.type 的联合）
const ALL_TYPES: AccountTypeValue[] = [
  "CASH",
  "DEBIT_CARD",
  "THIRD_PARTY",
  "STORED_VALUE",
  "CREDIT_CARD",
];

describe("账户的预置图标集", () => {
  // 设计 3.3：五个默认键和服务端 Account.create 填的是同一套名字
  // （类型名转小写、下划线变连字符）
  it.each([
    ["CASH", "cash"],
    ["DEBIT_CARD", "debit-card"],
    ["THIRD_PARTY", "third-party"],
    ["STORED_VALUE", "stored-value"],
    ["CREDIT_CARD", "credit-card"],
  ] as const)("类型 %s 的默认图标键是 %s，且在集合里", (type, key) => {
    expect(defaultIconFor(type)).toBe(key);
    expect(ACCOUNT_ICONS[key as AccountIconKey]).toBeDefined();
  });

  it("五种类型的默认图标渲染出来都不是空的", () => {
    for (const type of ALL_TYPES) {
      const markup = renderToStaticMarkup(ACCOUNT_ICONS[defaultIconFor(type)]);
      expect(markup).toContain("svg");
    }
  });

  it("集合里每个键都能渲染", () => {
    for (const key of Object.keys(ACCOUNT_ICONS) as AccountIconKey[]) {
      const markup = renderToStaticMarkup(ACCOUNT_ICONS[key]);
      expect(markup).toContain("svg");
    }
  });
});
