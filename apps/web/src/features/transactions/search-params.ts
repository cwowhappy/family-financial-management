import type { TransactionResponse } from "@/lib/api/types.gen";
import { firstParam, listParam, type Param } from "@/lib/query-params";

/**
 * 流水页地址栏条件的读、写（设计 4.3、决策 14、WEB-U24）：读法基于
 * `lib/query-params` 的公共读法（只该有一个值的取第一个，可重复的全收），
 * 服务端页面用它读条件、拼接口的查询串，筛选栏和翻页用它拼地址。
 */

type TransactionType = TransactionResponse["type"];

/** 接口认识的交易类型（地址栏里的 `type` 出现别的值时丢掉，不让接口报 400）。 */
const TRANSACTION_TYPES: TransactionType[] = ["INCOME", "EXPENSE", "TRANSFER"];

/** 流水页的查找条件：字段和地址栏参数的对应见 `readSearch`、`toHref`。 */
export interface TransactionSearch {
  /** 关键词（地址栏的 `q`）。 */
  keyword?: string;
  /** 交易日期的起、止（地址栏的 `from`、`to`）。地址栏什么都不带时是补的本月。 */
  from?: string;
  to?: string;
  /** 不限日期（地址栏的 `range=all`）。 */
  allDates: boolean;
  /** 交易类型（地址栏的 `type`，可重复）。 */
  types: TransactionType[];
  /** 金额区间的最小、最大（地址栏的 `min`、`max`）。 */
  min?: string;
  max?: string;
  /** 分类（地址栏的 `category`，可重复）。 */
  categoryIds: string[];
  /** 资金账户（地址栏的 `accountId`，可重复，沿用 F-002 的名字）。 */
  accountIds: string[];
  /** 成员档案（地址栏的 `member`，可重复；交给接口的是 `memberProfileId`，设计 4.7）。 */
  memberProfileIds: string[];
  /** 是否本金往来（地址栏的 `principal`；不带是全部）。 */
  principal?: "true" | "false";
  /** 页码。 */
  page: number;
  /**
   * `from`、`to` 是 `readSearch` 补的本月（地址栏没带 `from`、`to`、`range`）。
   * 默认日期不算用户的条件、写地址时不带上（WEB-U27、WEB-U28）；筛选栏提交
   * 之后日期由用户确认过，标记去掉（WEB-U21 的地址带 `from`、`to`）。
   */
  defaultDates: boolean;
}

function isTransactionType(value: string): value is TransactionType {
  return (TRANSACTION_TYPES as string[]).includes(value);
}

/** 页码：不是正整数时按第一页处理（F-002 遗留第 9 条的读法）。 */
function pageOf(value: Param): number {
  const first = firstParam(value);
  return first && /^\d+$/.test(first) && Number(first) > 0 ? Number(first) : 1;
}

function principalOf(value: Param): "true" | "false" | undefined {
  const first = firstParam(value);
  return first === "true" || first === "false" ? first : undefined;
}

/** `today`（`YYYY-MM-DD`）所在月的一号和最后一天。 */
function monthBoundsOf(today: string): { from: string; to: string } {
  const year = Number(today.slice(0, 4));
  const month = Number(today.slice(5, 7));
  // `Date.UTC` 的月份从 0 起：第 `month` 月的 0 号就是它的最后一天
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  const prefix = today.slice(0, 7);
  return {
    from: `${prefix}-01`,
    to: `${prefix}-${String(lastDay).padStart(2, "0")}`,
  };
}

/**
 * 读地址栏的条件（WEB-U24）：没带 `from`、`to`、`range` 时补上本月（`today`
 * 所在月的一号和最后一天，`today` 用 `todayInLedgerZone()` 取）；`range=all`
 * 时 `allDates` 为真、不带日期；带了 `from`、`to` 里的一个就照带的用（另一个
 * 不传）；`page` 不是正整数时是 1。
 */
export function readSearch(
  params: Record<string, Param | undefined>,
  today: string,
): TransactionSearch {
  const from = firstParam(params.from);
  const to = firstParam(params.to);
  const allDates = firstParam(params.range) === "all";
  // `range=all` 时日期不生效：把 `from`、`to` 丢掉，对象里不留不生效的值
  const dates = allDates
    ? { from: undefined, to: undefined, allDates: true, defaultDates: false }
    : from !== undefined || to !== undefined
      ? { from, to, allDates: false, defaultDates: false }
      : { ...monthBoundsOf(today), allDates: false, defaultDates: true };
  return {
    keyword: firstParam(params.q),
    ...dates,
    types: listParam(params.type).filter(isTransactionType),
    min: firstParam(params.min),
    max: firstParam(params.max),
    categoryIds: listParam(params.category),
    accountIds: listParam(params.accountId),
    memberProfileIds: listParam(params.member),
    principal: principalOf(params.principal),
    page: pageOf(params.page),
  };
}

/**
 * 接口的查询串（设计 2.3）：`keyword`、`dateFrom`、`dateTo`、`type`（每个值
 * 一项）、`amountMin`、`amountMax`、`categoryId`（每个值一项）、`accountId`
 * （每个值一项）、`memberProfileId`（每个值一项，设计 4.7）、`principal`、
 * `page`、`pageSize`；为空的项不出现。
 */
export function toApiQuery(
  search: TransactionSearch,
  pageSize: number,
): URLSearchParams {
  const query = new URLSearchParams();
  if (search.keyword) {
    query.set("keyword", search.keyword);
  }
  if (!search.allDates) {
    if (search.from) {
      query.set("dateFrom", search.from);
    }
    if (search.to) {
      query.set("dateTo", search.to);
    }
  }
  for (const type of search.types) {
    query.append("type", type);
  }
  if (search.min) {
    query.set("amountMin", search.min);
  }
  if (search.max) {
    query.set("amountMax", search.max);
  }
  for (const categoryId of search.categoryIds) {
    query.append("categoryId", categoryId);
  }
  for (const accountId of search.accountIds) {
    query.append("accountId", accountId);
  }
  for (const memberProfileId of search.memberProfileIds) {
    query.append("memberProfileId", memberProfileId);
  }
  if (search.principal) {
    query.set("principal", search.principal);
  }
  query.set("page", String(search.page));
  query.set("pageSize", String(pageSize));
  return query;
}

/**
 * 地址栏的写法（决策 14），翻页和筛选栏的“查询”共用：`allDates` 写
 * `range=all`；补的本月不算条件、不写 `from`、`to`（WEB-U28：翻页只换
 * `page`，WEB-U21：重置后的地址是 `/transactions`）；`page` 是 1 时不写
 * （WEB-U21：点查询后的地址里没有 `page`）。
 */
export function toHref(search: TransactionSearch): string {
  const query = new URLSearchParams();
  if (search.keyword) {
    query.set("q", search.keyword);
  }
  for (const type of search.types) {
    query.append("type", type);
  }
  if (!search.allDates && !search.defaultDates) {
    if (search.from) {
      query.set("from", search.from);
    }
    if (search.to) {
      query.set("to", search.to);
    }
  }
  if (search.allDates) {
    query.set("range", "all");
  }
  if (search.min) {
    query.set("min", search.min);
  }
  if (search.max) {
    query.set("max", search.max);
  }
  for (const categoryId of search.categoryIds) {
    query.append("category", categoryId);
  }
  for (const accountId of search.accountIds) {
    query.append("accountId", accountId);
  }
  for (const memberProfileId of search.memberProfileIds) {
    query.append("member", memberProfileId);
  }
  if (search.principal) {
    query.set("principal", search.principal);
  }
  if (search.page !== 1) {
    query.set("page", String(search.page));
  }
  const queryString = query.toString();
  return queryString ? `/transactions?${queryString}` : "/transactions";
}

/**
 * 除默认日期之外有没有条件（WEB-U27 空态的岔路）：地址栏带了 `from`、`to`、
 * `range` 也算有条件（默认日期的标记 `defaultDates` 为假时日期才算）。
 */
export function hasUserFilter(search: TransactionSearch): boolean {
  const explicitDates =
    !search.defaultDates && Boolean(search.from || search.to);
  return (
    Boolean(search.keyword) ||
    search.allDates ||
    explicitDates ||
    search.types.length > 0 ||
    search.min !== undefined ||
    search.max !== undefined ||
    search.categoryIds.length > 0 ||
    search.accountIds.length > 0 ||
    search.memberProfileIds.length > 0 ||
    search.principal !== undefined
  );
}
