import { describe, expect, it } from "vitest";
import {
  hasUserFilter,
  readSearch,
  toApiQuery,
  toHref,
  type TransactionSearch,
} from "./search-params";

/**
 * WEB-U24 的其余部分（Task 14）：页面读地址栏条件的函数。
 * “今天”的用例按用例表把时刻固定在 2026-12-31T16:30:00Z——上海已是
 * 2027-01-01 00:30，页面取到的 `today` 是 "2027-01-01"，本月是 2027-01-01
 * 到 01-31（跨年那一刻）。
 */
const TODAY = "2027-01-01";

/** 地址栏查询串解析成 `readSearch` 收的参数形态。 */
function paramsOf(query: string): Record<string, string | string[]> {
  const params = new URLSearchParams(query);
  const result: Record<string, string | string[]> = {};
  for (const key of new Set(params.keys())) {
    const values = params.getAll(key);
    result[key] = values.length === 1 ? values[0] : values;
  }
  return result;
}

/** 造一份“什么都不筛”的查找条件（日期是补的本月）。 */
function aBareSearch(
  overrides: Partial<TransactionSearch> = {},
): TransactionSearch {
  return {
    allDates: false,
    types: [],
    categoryIds: [],
    accountIds: [],
    memberProfileIds: [],
    page: 1,
    defaultDates: true,
    ...overrides,
  };
}

describe("readSearch（WEB-U24）", () => {
  it("地址栏不带条件时补上本月（2027-01-01 到 01-31，跨年那一刻），页码是 1（WEB-U24）", () => {
    expect(readSearch({}, TODAY)).toEqual(
      aBareSearch({ from: "2027-01-01", to: "2027-01-31" }),
    );
  });

  it("普通月份的一号和最后一天也算得对（2027-04 → 04-01 到 04-30）", () => {
    expect(readSearch({}, "2027-04-15")).toMatchObject({
      from: "2027-04-01",
      to: "2027-04-30",
      defaultDates: true,
    });
  });

  it("range=all 时不带日期、allDates 为真，页码照读（WEB-U24）", () => {
    expect(readSearch(paramsOf("range=all&page=3"), TODAY)).toEqual(
      aBareSearch({ allDates: true, page: 3, defaultDates: false }),
    );
  });

  it("range=all 和 from、to 同时出现时日期清空，对象里不留不生效的值（评审 C）", () => {
    expect(
      readSearch(paramsOf("range=all&from=2026-01-01&to=2026-01-15"), TODAY),
    ).toEqual(aBareSearch({ allDates: true, defaultDates: false }));
  });

  it("只该有一个值的参数取第一个，可重复的全收（WEB-U24）", () => {
    expect(
      readSearch(paramsOf("q=a&q=b&accountId=x&accountId=y"), TODAY),
    ).toEqual(
      aBareSearch({
        keyword: "a",
        from: "2027-01-01",
        to: "2027-01-31",
        accountIds: ["x", "y"],
      }),
    );
  });

  it("带了 from、to 里的一个就照带的用，另一个不传，默认日期的标记去掉（WEB-U24）", () => {
    expect(readSearch(paramsOf("from=2027-01-15"), TODAY)).toEqual(
      aBareSearch({ from: "2027-01-15", defaultDates: false }),
    );
    expect(readSearch(paramsOf("to=2027-02-05"), TODAY)).toEqual(
      aBareSearch({ to: "2027-02-05", defaultDates: false }),
    );
  });

  it("member 可重复的全收（WEB-U41）；可重复参数混着取互不干扰", () => {
    expect(readSearch(paramsOf("member=a&member=b"), TODAY)).toEqual(
      aBareSearch({
        from: "2027-01-01",
        to: "2027-01-31",
        memberProfileIds: ["a", "b"],
      }),
    );
    // 成员和其它可重复的条件各收各的
    expect(
      readSearch(paramsOf("member=a&member=b&accountId=x&type=EXPENSE"), TODAY),
    ).toEqual(
      aBareSearch({
        from: "2027-01-01",
        to: "2027-01-31",
        types: ["EXPENSE"],
        accountIds: ["x"],
        memberProfileIds: ["a", "b"],
      }),
    );
  });

  it("type 收全部取值，不认识的丢掉；principal 只认 true/false；min、max、category 原样收", () => {
    expect(
      readSearch(
        paramsOf(
          "type=EXPENSE&type=INCOME&type=BOGUS&principal=true&min=10&max=99&category=1&category=2",
        ),
        TODAY,
      ),
    ).toEqual(
      aBareSearch({
        from: "2027-01-01",
        to: "2027-01-31",
        types: ["EXPENSE", "INCOME"],
        min: "10",
        max: "99",
        categoryIds: ["1", "2"],
        principal: "true",
      }),
    );
    expect(readSearch(paramsOf("principal=false"), TODAY).principal).toBe(
      "false",
    );
    expect(
      readSearch(paramsOf("principal=maybe"), TODAY).principal,
    ).toBeUndefined();
    expect(readSearch(paramsOf("type=TRANSFER"), TODAY).types).toEqual([
      "TRANSFER",
    ]);
  });

  it("page 不是正整数时是 1；可重复的 page 取第一个（WEB-U24、F-002 遗留第 7 条）", () => {
    const pages = ["3", "abc", "0", "-2", "2.5", ""];
    expect(pages.map((page) => readSearch({ page }, TODAY).page)).toEqual([
      3, 1, 1, 1, 1, 1,
    ]);
    expect(readSearch({ page: ["5", "6"] }, TODAY).page).toBe(5);
    expect(readSearch({}, TODAY).page).toBe(1);
  });
});

describe("toApiQuery（WEB-U24）", () => {
  it("只有默认日期时查询串带 dateFrom、dateTo、page、pageSize，为空的项不出现（WEB-U24）", () => {
    expect(
      toApiQuery(
        aBareSearch({ from: "2027-01-01", to: "2027-01-31" }),
        50,
      ).toString(),
    ).toBe("dateFrom=2027-01-01&dateTo=2027-01-31&page=1&pageSize=50");
  });

  it("条件全带上时按接口的参数名、每个值一项，allDates 时不带日期（WEB-U24）", () => {
    const search = aBareSearch({
      keyword: "午饭",
      allDates: true,
      types: ["EXPENSE", "TRANSFER"],
      min: "10",
      max: "99",
      categoryIds: ["1", "2"],
      accountIds: ["x", "y"],
      memberProfileIds: ["p1", "p2"],
      principal: "false",
      page: 2,
      defaultDates: false,
    });
    expect(toApiQuery(search, 50).toString()).toBe(
      "keyword=%E5%8D%88%E9%A5%AD&type=EXPENSE&type=TRANSFER&amountMin=10&amountMax=99&categoryId=1&categoryId=2&accountId=x&accountId=y&memberProfileId=p1&memberProfileId=p2&principal=false&page=2&pageSize=50",
    );
  });

  it("成员条件交给接口的是 memberProfileId、每个值一项（WEB-U41）", () => {
    expect(
      toApiQuery(aBareSearch({ memberProfileIds: ["a", "b"] }), 50).toString(),
    ).toBe("memberProfileId=a&memberProfileId=b&page=1&pageSize=50");
  });
});

describe("toHref（WEB-U21、WEB-U28）", () => {
  it("默认日期、第 1 页的写法就是 /transactions（重置后的地址，WEB-U21）", () => {
    expect(toHref(aBareSearch({ from: "2027-01-01", to: "2027-01-31" }))).toBe(
      "/transactions",
    );
  });

  it("点查询后的写法：q、type、from、to 都带上，第 1 页不写 page（WEB-U21）", () => {
    // 浏览器地址栏显示的是解码后的文字（用例表里写 q=午饭），URLSearchParams
    // 存的是百分号编码，比较前先解码
    expect(
      decodeURIComponent(
        toHref(
          aBareSearch({
            keyword: "午饭",
            types: ["EXPENSE"],
            from: "2027-01-01",
            to: "2027-01-31",
            defaultDates: false,
          }),
        ),
      ),
    ).toBe("/transactions?q=午饭&type=EXPENSE&from=2027-01-01&to=2027-01-31");
  });

  it("allDates 时写 range=all、不写日期；翻页只换 page（WEB-U28：条件原样带上）", () => {
    expect(toHref(aBareSearch({ allDates: true, defaultDates: false }))).toBe(
      "/transactions?range=all",
    );
    expect(
      decodeURIComponent(toHref(aBareSearch({ keyword: "午饭", page: 2 }))),
    ).toBe("/transactions?q=午饭&page=2");
  });

  it("成员条件写回地址的是 member、每个值一项（WEB-U41）", () => {
    expect(toHref(aBareSearch({ memberProfileIds: ["a", "b"] }))).toBe(
      "/transactions?member=a&member=b",
    );
  });

  it("其余条件各占一项、顺序稳定", () => {
    expect(
      toHref(
        aBareSearch({
          keyword: "a b",
          types: ["INCOME", "TRANSFER"],
          min: "1",
          max: "2",
          categoryIds: ["1", "2"],
          accountIds: ["x"],
          memberProfileIds: ["p1"],
          principal: "true",
          page: 3,
          defaultDates: false,
        }),
      ),
    ).toBe(
      "/transactions?q=a+b&type=INCOME&type=TRANSFER&min=1&max=2&category=1&category=2&accountId=x&member=p1&principal=true&page=3",
    );
  });
});

describe("toHref 和 readSearch 来回一致（WEB-U24）", () => {
  /**
   * 表驱动：每个条件写进地址再读回来，条件一致。地址里带日期的写法只有两种
   * 来路——默认日期（`defaultDates` 为真、日期是补的本月）和用户确认过的日期
   * （筛选栏提交之后，`defaultDates` 为假、`from`、`to` 都在），都各来一遍。
   */
  const cases: { name: string; today?: string; search: TransactionSearch }[] = [
    {
      name: "什么都不筛（默认日期，换个月份验来回）",
      today: "2027-04-15",
      search: aBareSearch({ from: "2027-04-01", to: "2027-04-30" }),
    },
    {
      name: "默认日期加翻页（WEB-U28：地址里不带日期）",
      search: aBareSearch({
        keyword: "午饭",
        from: "2027-01-01",
        to: "2027-01-31",
        page: 2,
      }),
    },
    {
      name: "提交过的日期加关键词（WEB-U21：地址里带 from、to）",
      search: aBareSearch({
        keyword: "午饭",
        types: ["EXPENSE"],
        from: "2027-01-01",
        to: "2027-01-31",
        defaultDates: false,
      }),
    },
    {
      name: "只有一头日期",
      search: aBareSearch({ from: "2027-01-15", defaultDates: false }),
    },
    {
      name: "全部日期",
      search: aBareSearch({ allDates: true, defaultDates: false }),
    },
    {
      name: "金额区间",
      search: aBareSearch({
        min: "1",
        max: "2",
        from: "2027-01-01",
        to: "2027-01-31",
        defaultDates: false,
      }),
    },
    {
      name: "分类和账户多选加本金往来",
      search: aBareSearch({
        categoryIds: ["1", "2"],
        accountIds: ["x", "y"],
        principal: "true",
        from: "2027-01-01",
        to: "2027-01-31",
        defaultDates: false,
      }),
    },
    {
      name: "成员条件（WEB-U41：member 可重复）",
      search: aBareSearch({
        memberProfileIds: ["a", "b"],
        from: "2027-01-01",
        to: "2027-01-31",
        defaultDates: false,
      }),
    },
  ];

  for (const { name, today = TODAY, search } of cases) {
    it(`${name}：写进地址再读回来，条件一致`, () => {
      const href = toHref(search);
      const reread = readSearch(paramsOf(href.split("?")[1] ?? ""), today);
      expect(reread).toEqual(search);
    });
  }
});

describe("hasUserFilter（WEB-U27）", () => {
  it("只有补的本月时是假（本月还没有流水的空态）", () => {
    expect(
      hasUserFilter(aBareSearch({ from: "2027-01-01", to: "2027-01-31" })),
    ).toBe(false);
  });

  it("地址栏带了 from、to、range 也算有条件", () => {
    expect(
      hasUserFilter(
        aBareSearch({
          from: "2027-01-01",
          to: "2027-01-31",
          defaultDates: false,
        }),
      ),
    ).toBe(true);
    expect(
      hasUserFilter(aBareSearch({ from: "2027-01-15", defaultDates: false })),
    ).toBe(true);
    expect(
      hasUserFilter(aBareSearch({ allDates: true, defaultDates: false })),
    ).toBe(true);
  });

  /** 表驱动：每一项条件单独都算有条件（页码不算——它不是筛选条件）。 */
  const eachCondition: { name: string; search: TransactionSearch }[] = [
    { name: "关键词", search: aBareSearch({ keyword: "午饭" }) },
    { name: "类型", search: aBareSearch({ types: ["EXPENSE"] }) },
    { name: "最小金额", search: aBareSearch({ min: "1" }) },
    { name: "最大金额", search: aBareSearch({ max: "2" }) },
    { name: "分类", search: aBareSearch({ categoryIds: ["1"] }) },
    { name: "账户", search: aBareSearch({ accountIds: ["x"] }) },
    {
      name: "成员（WEB-U41：只有成员条件也算有筛选）",
      search: aBareSearch({ memberProfileIds: ["a"] }),
    },
    { name: "本金往来", search: aBareSearch({ principal: "false" }) },
  ];
  for (const { name, search } of eachCondition) {
    it(`${name}算一个条件`, () => {
      expect(hasUserFilter(search)).toBe(true);
    });
  }
});
