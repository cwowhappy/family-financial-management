import { describe, expect, it } from "vitest";
import {
  RELATIONSHIP_LABELS,
  RELATIONSHIP_OPTIONS,
  relationshipLabel,
} from "./relationship-names";

describe("与本人关系的中文", () => {
  it("六个取值各有中文，一个不多", () => {
    expect(RELATIONSHIP_LABELS).toEqual({
      SELF: "本人",
      SPOUSE: "配偶",
      CHILD: "子女",
      PARENT: "父母",
      SIBLING: "兄弟姐妹",
      OTHER: "其他",
    });
  });

  it("下拉的选项是六个取值按枚举的顺序", () => {
    expect(RELATIONSHIP_OPTIONS).toEqual([
      { value: "SELF", label: "本人" },
      { value: "SPOUSE", label: "配偶" },
      { value: "CHILD", label: "子女" },
      { value: "PARENT", label: "父母" },
      { value: "SIBLING", label: "兄弟姐妹" },
      { value: "OTHER", label: "其他" },
    ]);
  });

  it("不认识的键原样显示，不让页面崩", () => {
    expect(relationshipLabel("SELF")).toBe("本人");
    expect(relationshipLabel("MACHINE")).toBe("MACHINE");
  });
});
