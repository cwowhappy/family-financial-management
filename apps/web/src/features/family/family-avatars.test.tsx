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

  it("集合里每个键都能渲染，取不到的键返回 undefined", () => {
    for (const key of FAMILY_AVATAR_KEYS) {
      expect(renderToStaticMarkup(familyAvatar(key))).toContain("svg");
    }
    expect(familyAvatar("no-such-key")).toBeUndefined();
    expect(familyAvatar(null)).toBeUndefined();
  });
});
