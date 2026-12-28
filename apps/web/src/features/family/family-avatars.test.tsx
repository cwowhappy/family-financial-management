import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import {
  FAMILY_AVATAR_KEYS,
  FAMILY_AVATAR_OPTIONS,
  familyAvatar,
} from "./family-avatars";

describe("家庭的预置头像集", () => {
  it("`default` 键一定要有：接口在不带 avatar 时返回 default", () => {
    expect(FAMILY_AVATAR_KEYS).toContain("default");
    expect(familyAvatar("default")).toBeDefined();
  });

  it("选项里没有 `default`：设计 4.2 说头像不选用系统默认头像", () => {
    expect(FAMILY_AVATAR_OPTIONS).not.toContain("default");
    expect(FAMILY_AVATAR_OPTIONS.length).toBeGreaterThanOrEqual(7);
  });

  it("集合里每个键都能渲染，null 返回 undefined（契约里 avatar 是必有字段，null 不是接口会出现的形态）", () => {
    for (const key of FAMILY_AVATAR_KEYS) {
      expect(renderToStaticMarkup(familyAvatar(key))).toContain("svg");
    }
    expect(familyAvatar(null)).toBeUndefined();
  });

  it("不认识的键回落到 default 的图标：契约里 avatar 不带枚举，库里可能存前端不认识的键，展示块不缺一格", () => {
    const fallback = familyAvatar("no-such-key");
    expect(fallback).toBeDefined();
    // 和 default 键渲染出来的是同一个图标
    expect(renderToStaticMarkup(fallback)).toBe(
      renderToStaticMarkup(familyAvatar("default")),
    );
  });
});
