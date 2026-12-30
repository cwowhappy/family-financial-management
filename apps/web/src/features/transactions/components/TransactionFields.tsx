"use client";

import { Flex, Select, type SelectProps } from "antd";
import type { Rule } from "antd/es/form";
import Decimal from "decimal.js";
import { categoryIcon } from "@/features/categories/category-icons";
import {
  buildCategoryTree,
  flattenTree,
  indentLabel,
} from "@/features/categories/category-tree";
import { decimalsOf } from "@/features/currency/api";
import { sortProfilesByName } from "@/features/family/profile-sort";
import { amountRulesForDecimals, decimalPlacesOf } from "@/lib/amount-rules";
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
 * 缩进按深度，有图标的带图标（键不在内置图标集里就不带）——图标和名称
 * 之间留出间距，不再直接挨着（F-003 遗留第 9 条）。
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
          <Flex align="center" gap={4}>
            {icon}
            {label}
          </Flex>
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
 * 金额的校验（WEB-U06 逐字的文案）：规则由 lib/amount-rules.ts 的工厂按两位
 * 生成（F-005 设计 4.9——规则只有一份，这里的数字格式、整数/小数位的助手也
 * 挪到了那边）。导出名和调用方式不变，三个表单的调用点不用改；记一笔、转账
 * 和编辑表单按交易币种传小数位（Task 10、11）时改成调工厂。每条输入只出现
 * 命中的第一条提示，配合 Form.Item 的 `validateFirst` 使用——antd 6.7.5 默认
 * 把没通过的规则全显示出来，`validateFirst` 遇到第一条没过的就停。
 */
export function amountRules() {
  return amountRulesForDecimals(2);
}

/**
 * 实际扣款金额的校验（F-005 设计 4.3、WEB-U56）：金额的规则去掉“必填”的那条
 * ——实扣非必填，缺了由接口报 REQUIRED、明细落到输入框下；填了按账户币种的
 * 小数位核，文案照工厂的拼法（“人民币最多 2 位小数”）。照账户表单“取工厂的
 * 规则数组再切”的做法。
 */
export function settledAmountRules(decimals: number, currencyName?: string) {
  return amountRulesForDecimals(decimals, currencyName).slice(1);
}

/** 汇率的写法（需求第 40 条）：正数、普通记法；负号在这里就拦下。 */
const RATE_PATTERN = /^\d+(\.\d+)?$/;

/**
 * 汇率的校验（F-005 设计 4.3、WEB-U56）：非必填——取不到自动汇率时由接口的
 * 422 说明（`TXN_EXCHANGE_RATE_REQUIRED`），不在这里拦空值；填了要是数字、
 * 大于 0、最多 6 位小数（需求第 40 条）。文案说的是“汇率”不是“金额”，所以
 * 不走金额的工厂，单独一份。
 */
export function exchangeRateRules(): Rule[] {
  return [
    { pattern: RATE_PATTERN, message: "汇率要是数字" },
    {
      validator: (_rule: unknown, value?: string) =>
        !value || !RATE_PATTERN.test(value) || Decimal(value).gt(0)
          ? Promise.resolve()
          : Promise.reject(new Error("汇率要大于 0")),
    },
    {
      validator: (_rule: unknown, value?: string) =>
        !value || !RATE_PATTERN.test(value) || decimalPlacesOf(value) <= 6
          ? Promise.resolve()
          : Promise.reject(new Error("汇率最多 6 位小数")),
    },
  ];
}

/**
 * 交易日期的格式（TXN-R01）：表单里日期是普通输入框，按日期取汇率之前先核
 * 格式（F-005 设计 4.10），导出给表单共用一份。
 */
export const TRANSACTION_DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;

/** 交易日期的校验（TXN-R01、GR-26）：必填、格式、不晚于账本时区的今天。 */
export function transactionDateRules() {
  return [
    { required: true, message: "请输入交易日期" },
    {
      pattern: TRANSACTION_DATE_PATTERN,
      message: "交易日期的格式是 YYYY-MM-DD",
    },
    {
      validator: (_rule: unknown, value?: string) =>
        !value ||
        !TRANSACTION_DATE_PATTERN.test(value) ||
        value <= todayInLedgerZone()
          ? Promise.resolve()
          : Promise.reject(new Error("交易日期不能晚于今天")),
    },
  ];
}

/**
 * 折算金额（F-005 设计 4.3）：原币金额 × 汇率，按目标币种（账户币种）的小数位
 * `ROUND_HALF_UP`（需求第 39 条）。解析不了、汇率不是正数时返回 null——折算
 * 的显示留空、实扣的默认值不动。
 */
export function convertedAmountOf(
  amount: string | undefined,
  rate: string | undefined,
  currency: string,
): string | null {
  if (!amount || !rate) {
    return null;
  }
  let parsedAmount: Decimal;
  let parsedRate: Decimal;
  try {
    parsedAmount = new Decimal(amount);
    parsedRate = new Decimal(rate);
  } catch {
    return null;
  }
  if (!parsedAmount.isFinite() || !parsedRate.isFinite() || !parsedRate.gt(0)) {
    return null;
  }
  return parsedAmount
    .times(parsedRate)
    .toFixed(decimalsOf(currency), Decimal.ROUND_HALF_UP);
}

/**
 * 交易接口的错误明细里能对上输入框的字段名（接口设计 2.4、4.3 节）：明细的
 * `field` 在这个清单里才落到输入框下，对不上的合成一句落在表单上方。除编辑
 * 表单现有的字段外，还有记一笔和转账的多币种字段（F-005 Task 4、5 的接口
 * 明细会带，Task 10、11 用）；`restoreAutoRate`、`recordFee` 是布尔开关，
 * 明细里不会以字段名出现，不列。
 */
export const TRANSACTION_FIELDS = [
  "amount",
  "transactionDate",
  "accountId",
  "categoryId",
  "fromAccountId",
  "toAccountId",
  "memberProfileId",
  "note",
  "currency",
  "exchangeRate",
  "settledAmount",
  "toAmount",
  "conversionRate",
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
  /** 交易的币种（F-005：账本启用多个币种时才有这一项，需求第 21 条）。 */
  currency?: string;
  /** 汇率（F-005：外币消费才有这一项，自动带出或手填）。 */
  exchangeRate?: string;
  /** 实际扣款金额（F-005：外币消费才有这一项，账户币种）。 */
  settledAmount?: string;
  /** 跨币种转账的汇率（F-005：转出→转入，两个账户币种不同才有，自动带出或手填）。 */
  conversionRate?: string;
  /** 跨币种转账的转入金额（F-005：转入账户的币种，两个账户币种不同才有，自动算出或手填）。 */
  toAmount?: string;
}
