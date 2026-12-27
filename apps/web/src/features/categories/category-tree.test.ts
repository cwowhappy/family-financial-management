import { describe, expect, it } from "vitest";
import type { CategoryResponse } from "@/lib/api/types.gen";
import { aCategory } from "./test-fixtures";
import {
  buildCategoryTree,
  descendantIds,
  flattenTree,
  indentLabel,
} from "./category-tree";

const FOOD_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c70";
const BREAKFAST_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71";
const SOY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const SALARY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";
const LITTER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75";

/**
 * 造一组三级分类：支出里 餐饮 → 早餐 → 豆浆，收入里 工资；外加
 * 宠物 → 猫砂（都是已隐藏的，给 descendantIds 用）。
 */
function threeLevels(): CategoryResponse[] {
  return [
    aCategory({ id: FOOD_ID, name: "餐饮", sortOrder: 1 }),
    aCategory({
      id: BREAKFAST_ID,
      name: "早餐",
      parentId: FOOD_ID,
      sortOrder: 0,
    }),
    aCategory({
      id: SOY_ID,
      name: "豆浆",
      parentId: BREAKFAST_ID,
      sortOrder: 0,
    }),
    aCategory({
      id: SALARY_ID,
      name: "工资",
      type: "INCOME",
      isPreset: true,
      sortOrder: 0,
    }),
    aCategory({
      id: PET_ID,
      name: "宠物",
      sortOrder: 2,
      isPreset: true,
      status: "HIDDEN",
    }),
    aCategory({
      id: LITTER_ID,
      name: "猫砂",
      parentId: PET_ID,
      sortOrder: 0,
      status: "HIDDEN",
    }),
  ];
}

/**
 * 分类树的纯函数（设计 4.2 节）：一级在前、下级嵌在 children 里，同级按
 * `sortOrder` 再按 `id` 排；`flattenTree` 深度优先、一级的深度是 0；
 * `descendantIds` 收下选中的和它们的全部下级（含已隐藏的）。
 */
describe("分类树的纯函数", () => {
  describe("buildCategoryTree", () => {
    it("三级的分类：一级在前，下级嵌在 children 里", () => {
      const tree = buildCategoryTree(threeLevels());
      expect(tree.map((node) => node.category.name)).toEqual([
        "工资",
        "餐饮",
        "宠物",
      ]);
      const food = tree[1];
      expect(food.children.map((node) => node.category.name)).toEqual(["早餐"]);
      expect(
        food.children[0].children.map((node) => node.category.name),
      ).toEqual(["豆浆"]);
    });

    it("同级按 sortOrder 排，sortOrder 相同时按 id 排", () => {
      const firstId = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3ca0";
      const secondId = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3ca1";
      const tree = buildCategoryTree([
        aCategory({ id: secondId, name: "乙", sortOrder: 1 }),
        aCategory({ id: firstId, name: "甲", sortOrder: 1 }),
        aCategory({ id: FOOD_ID, name: "丙", sortOrder: 0 }),
      ]);
      expect(tree.map((node) => node.category.id)).toEqual([
        FOOD_ID,
        firstId,
        secondId,
      ]);
    });

    it("传了类型只留那一类", () => {
      const tree = buildCategoryTree(threeLevels(), "INCOME");
      expect(tree.map((node) => node.category.name)).toEqual(["工资"]);
      expect(
        buildCategoryTree(threeLevels(), "EXPENSE").map(
          (node) => node.category.name,
        ),
      ).toEqual(["餐饮", "宠物"]);
    });

    it("父分类不在列表里的下级当一级处理，不丢", () => {
      const orphan = aCategory({
        id: BREAKFAST_ID,
        name: "孤儿",
        parentId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3cff",
      });
      const tree = buildCategoryTree([orphan]);
      expect(tree.map((node) => node.category.name)).toEqual(["孤儿"]);
      expect(tree[0].children).toEqual([]);
    });
  });

  describe("flattenTree", () => {
    it("深度优先摊平，一级的深度是 0，往下逐级加一", () => {
      const flat = flattenTree(buildCategoryTree(threeLevels()));
      expect(flat.map(({ category, depth }) => [category.name, depth])).toEqual(
        [
          ["工资", 0],
          ["餐饮", 0],
          ["早餐", 1],
          ["豆浆", 2],
          ["宠物", 0],
          ["猫砂", 1],
        ],
      );
    });
  });

  describe("descendantIds", () => {
    it("选中的和它们的全部下级都收进来，已隐藏的下级也在", () => {
      const ids = descendantIds(threeLevels(), [FOOD_ID, PET_ID]);
      expect(ids.has(FOOD_ID)).toBe(true);
      expect(ids.has(BREAKFAST_ID)).toBe(true);
      expect(ids.has(SOY_ID)).toBe(true);
      expect(ids.has(PET_ID)).toBe(true);
      expect(ids.has(LITTER_ID)).toBe(true);
      expect(ids.has(SALARY_ID)).toBe(false);
    });

    it("选中的标识不在列表里时原样放在结果里", () => {
      const missing = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3cfe";
      const ids = descendantIds(threeLevels(), [missing]);
      expect(ids.has(missing)).toBe(true);
      expect(ids.size).toBe(1);
    });
  });

  describe("indentLabel", () => {
    it("每级一个全角空格加在名称前面", () => {
      expect(indentLabel(0, "餐饮")).toBe("餐饮");
      expect(indentLabel(1, "早餐")).toBe("\u3000早餐");
      expect(indentLabel(2, "豆浆")).toBe("\u3000\u3000豆浆");
    });
  });
});
