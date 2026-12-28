import { describe, expect, it } from "vitest";
import { aMemberProfile } from "./test-fixtures";
import { sortProfilesByName } from "./profile-sort";

describe("成员档案按姓名的拼音排（设计 4.7）", () => {
  it('接口给的顺序是创建时间序，重排成姓名的拼音序：李四、小张、张三（Intl.Collator("zh-CN")）', () => {
    const sorted = sortProfilesByName([
      aMemberProfile({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c90",
        name: "张三",
      }),
      aMemberProfile({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c91",
        name: "李四",
      }),
      aMemberProfile({
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c92",
        name: "小张",
      }),
    ]);

    expect(sorted.map((profile) => profile.name)).toEqual([
      "李四",
      "小张",
      "张三",
    ]);
  });

  it("不改传入的数组（返回新的数组）", () => {
    const profiles = [
      aMemberProfile({ name: "张三" }),
      aMemberProfile({ name: "李四" }),
    ];
    sortProfilesByName(profiles);

    expect(profiles.map((profile) => profile.name)).toEqual(["张三", "李四"]);
  });
});
