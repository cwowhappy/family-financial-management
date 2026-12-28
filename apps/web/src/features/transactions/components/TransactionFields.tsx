"use client";

import { Select, type SelectProps } from "antd";
import { categoryIcon } from "@/features/categories/category-icons";
import {
  buildCategoryTree,
  flattenTree,
  indentLabel,
} from "@/features/categories/category-tree";
import { sortProfilesByName } from "@/features/family/profile-sort";
import { positiveAmount } from "@/lib/amount-rules";
import { todayInLedgerZone } from "@/lib/ledger-date";
import type {
  AccountResponse,
  CategoryResponse,
  MemberProfileResponse,
  RecordTransactionRequest,
  TransactionResponse,
} from "@/lib/api/types.gen";

/**
 * 流水表单的字段件（设计 4.2）：编辑已有的一笔（TransactionForm）和记一笔
 * （Task 14）共用。属性是“值、选项、可否编辑”——值和 onChange 由 antd 的
 * Form.Item 注入，组件自己不知道表单的字段名和数据流。
 *
 * 金额、日期、备注是普通的 antd `Input`（没有选项），直接在表单里用；
 * 这里只放带选项的下拉、两边都要用的校验规则和选项的组装。
 */

type SelectOption = NonNullable<SelectProps["options"]>[number];

/** 资金账户的下拉选项（验收 25）：只列状态正常的现金账户。 */
export function accountOptions(accounts: AccountResponse[]): SelectOption[] {
  return accounts
    .filter(
      (account) => account.status === "ACTIVE" && account.category === "CASH",
    )
    .map((account) => ({ value: account.id, label: account.name }));
}

/**
 * 分类的下拉选项（设计 4.2、WEB-U20）：按交易的类型过滤，只留状态正常的
 * （接口只回正常的，这里防御性地再筛一遍——传进来的列表带不带已隐藏的都
 * 不影响结果），再排成树、摊平：一级在前、同级按 `sortOrder` 再按 `id`，
 * 缩进按深度，有图标的带图标（键不在内置图标集里就不带）。
 */
export function categoryOptions(
  categories: CategoryResponse[],
  type: TransactionResponse["type"],
): SelectOption[] {
  if (type === "TRANSFER") {
    return [];
  }
  const active = categories.filter((category) => category.status === "ACTIVE");
  return flattenTree(buildCategoryTree(active, type)).map(
    ({ category, depth }) => {
      const label = indentLabel(depth, category.name);
      const icon = categoryIcon(category.icon);
      return {
        value: category.id,
        label: icon ? (
          <>
            {icon}
            {label}
          </>
        ) : (
          label
        ),
      };
    },
  );
}

/**
 * 把这一笔现在用的账户或分类保留为选项（需求第 40 条）：接口只检查改动过的
 * 引用，所以当前值即使已经不可用（账户归档了、分类隐藏了）也要留在下拉里、
 * 注明现状，提交时原样带回；已经在可用选项里时不加。
 */
export function withCurrentOption(
  options: SelectOption[],
  value: string | null,
  label: string | null,
  note: string,
): SelectOption[] {
  if (!value || options.some((option) => option.value === value)) {
    return options;
  }
  return [...options, { value, label: `${label ?? value}（${note}）` }];
}

/**
 * 成员档案的下拉选项（设计 4.7、WEB-U34）：只列状态正常的档案，按姓名的
 * 拼音排（`Intl.Collator("zh-CN")`，和分类、账户按接口给的顺序排不是一个
 * 口径）。已归档的档案不进来——编辑表单里这一笔自己的已归档档案由
 * `withCurrentOption` 单独补；传进来的列表带不带已归档的都不影响结果。
 */
export function memberProfileOptions(
  profiles: MemberProfileResponse[],
): SelectOption[] {
  return sortProfilesByName(
    profiles.filter((profile) => profile.status === "ACTIVE"),
  ).map((profile) => ({ value: profile.id, label: profile.name }));
}

/**
 * 资金账户的下拉控件（资金账户、转出、转入共用）；分类和成员的下拉是同一个
 * 控件（`CategorySelect`、`MemberSelect` 是它的别名），几个名字留给几处字段
 * 各自的语义。
 */
export function AccountSelect({
  options,
  disabled,
  ...selectProps
}: SelectProps) {
  // Form.Item 注入的 value、onChange、id 从 selectProps 原样转给 Select
  return (
    <Select
      options={options}
      disabled={disabled}
      virtual={false}
      {...selectProps}
    />
  );
}

/** 分类的下拉控件：实现就是 `AccountSelect`，不维护两份。 */
export const CategorySelect = AccountSelect;

/** 成员的下拉控件：实现就是 `AccountSelect`，不维护两份。 */
export const MemberSelect = AccountSelect;

/**
 * 数字的写法（WEB-U06 的“请输入数字”）：带可选的负号、整数、可选的小数部分；
 * `abc`、`.5`、`1e3` 都不算。负号放行给后面的“大于 0”去报（WEB-U06 规定
 * `-5` 的提示是“金额必须大于 0”），所以这里和 AMOUNT_PATTERN 不一样。
 */
const NUMERIC_AMOUNT_PATTERN = /^-?\d+(\.\d+)?$/;

/** 整数部分（负号不算在内）。 */
function integerPartOf(value: string): string {
  return value.replace(/^-/, "").split(".")[0];
}

/** 小数位的位数（没有小数点是 0）。 */
function decimalPlacesOf(value: string): number {
  const dot = value.indexOf(".");
  return dot < 0 ? 0 : value.length - dot - 1;
}

/**
 * 金额的校验（WEB-U06 逐字的文案）：每条输入只出现命中的第一条提示，配合
 * Form.Item 的 `validateFirst` 使用——antd 6.7.5 默认把没通过的规则全显示
 * 出来（实测 `abc` 会同时报“请输入数字”和“金额最多两位小数”），`validateFirst`
 * 遇到第一条没过的就停。顺序照 WEB-U06：空 → 不是数字 → 整数位 → 小数位
 * → 大于 0（整数 15 位、小数两位的上限是设计 4.3）。
 */
export function amountRules() {
  return [
    { required: true, message: "请输入金额" },
    { pattern: NUMERIC_AMOUNT_PATTERN, message: "请输入数字" },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !NUMERIC_AMOUNT_PATTERN.test(value) ||
        integerPartOf(value).length <= 15
          ? Promise.resolve()
          : Promise.reject(new Error("金额的整数部分最多 15 位")),
    },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !NUMERIC_AMOUNT_PATTERN.test(value) ||
        decimalPlacesOf(value) <= 2
          ? Promise.resolve()
          : Promise.reject(new Error("金额最多两位小数")),
    },
    positiveAmount("金额必须大于 0"),
  ];
}

/** 交易日期的校验（TXN-R01、GR-26）：必填、格式、不晚于账本时区的今天。 */
export function transactionDateRules() {
  const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
  return [
    { required: true, message: "请输入交易日期" },
    { pattern: DATE_PATTERN, message: "交易日期的格式是 YYYY-MM-DD" },
    {
      validator: (_rule: unknown, value?: string) =>
        !value || !DATE_PATTERN.test(value) || value <= todayInLedgerZone()
          ? Promise.resolve()
          : Promise.reject(new Error("交易日期不能晚于今天")),
    },
  ];
}

/** 编辑接口正文里有的字段：接口错误里能对上输入框的才落到输入框下。 */
export const TRANSACTION_FIELDS = [
  "amount",
  "transactionDate",
  "accountId",
  "categoryId",
  "fromAccountId",
  "toAccountId",
  "memberProfileId",
  "note",
] as const;

/** 表单提交给修改接口的正文。 */
export type TransactionFormBody = RecordTransactionRequest;

/** Form 的值：金额和日期都是接口要的字符串，原样进原样出（设计 4.3）。 */
export interface TransactionFormValues {
  type: TransactionResponse["type"];
  amount: string;
  categoryId?: string;
  accountId?: string;
  fromAccountId?: string;
  toAccountId?: string;
  /** 家庭账本里选的成员档案（个人账本和转账没有这一项，设计 4.7）。 */
  memberProfileId?: string;
  transactionDate: string;
  note?: string;
}
