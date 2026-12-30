"use client";

import Decimal from "decimal.js";
import {
  Button,
  Checkbox,
  Col,
  DatePicker,
  Flex,
  Form,
  Input,
  Row,
  Select,
  type SelectProps,
} from "antd";
import dayjs, { type Dayjs } from "dayjs";
import customParseFormat from "dayjs/plugin/customParseFormat";
import { useRouter } from "next/navigation";
import {
  buildCategoryTree,
  flattenTree,
  indentLabel,
} from "@/features/categories/category-tree";
import { sortProfilesByName } from "@/features/family/profile-sort";
import { AMOUNT_PATTERN, positiveAmount } from "@/lib/amount-rules";
import type {
  AccountResponse,
  CategoryResponse,
  MemberProfileResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { toHref, type TransactionSearch } from "../search-params";
import { TRANSACTION_TYPE_NAMES } from "../transaction-type-names";

type TransactionType = TransactionResponse["type"];
type SelectOption = NonNullable<SelectProps["options"]>[number];

// 地址栏的字符串按 `YYYY-MM-DD` 严格解析成控件的值要用这个插件（格式不
// 合的参数如 from=abc 解析不出，按空处理，设计 4.5）
dayjs.extend(customParseFormat);

/** 表单里的字段：日期是控件的 dayjs 值，其余和 `TransactionSearch` 一一对应。 */
interface FilterValues {
  keyword?: string;
  allDates: boolean;
  from?: Dayjs | null;
  to?: Dayjs | null;
  types?: TransactionType[];
  min?: string;
  max?: string;
  categoryIds?: string[];
  accountIds?: string[];
  memberProfileIds?: string[];
  principal?: "true" | "false";
}

/** 地址栏的日期（`YYYY-MM-DD`）转成控件的 dayjs 值；解析不出按没选。 */
function toControlValue(value: string | undefined): Dayjs | undefined {
  if (!value) {
    return undefined;
  }
  const parsed = dayjs(value, "YYYY-MM-DD", true);
  return parsed.isValid() ? parsed : undefined;
}

/** 交易类型的选项：收入、支出、转账。 */
const TYPE_OPTIONS = (
  Object.entries(TRANSACTION_TYPE_NAMES) as [TransactionType, string][]
).map(([value, label]) => ({ value, label }));

/** 本金往来的选项：空（清空）是全部。 */
const PRINCIPAL_OPTIONS: SelectOption[] = [
  { value: "true", label: "是" },
  { value: "false", label: "否" },
];

/**
 * 分类的选项（设计 4.2、WEB-U23）：收入在前、支出在后，各自按层级缩进
 * （`flattenTree`）；状态正常的在前，已隐藏的排在后面并注明“已隐藏”
 * （隐藏分类名下的历史流水照常可查，需求补充说明第 6 条）。
 */
function categoryFilterOptions(categories: CategoryResponse[]): SelectOption[] {
  const rows = [
    ...flattenTree(buildCategoryTree(categories, "INCOME")),
    ...flattenTree(buildCategoryTree(categories, "EXPENSE")),
  ];
  const active = rows.filter((row) => row.category.status === "ACTIVE");
  const hidden = rows.filter((row) => row.category.status === "HIDDEN");
  return [...active, ...hidden].map(({ category, depth }) => ({
    value: category.id,
    label:
      category.status === "HIDDEN"
        ? `${indentLabel(depth, category.name)}（已隐藏）`
        : indentLabel(depth, category.name),
  }));
}

/**
 * 资金账户的选项（设计 4.2、WEB-U23）：已归档的账户也在里面（归档账户的
 * 流水照常可查），并注明“已归档”。
 */
function accountFilterOptions(accounts: AccountResponse[]): SelectOption[] {
  return accounts.map((account) => ({
    value: account.id,
    label:
      account.status === "ARCHIVED"
        ? `${account.name}（已归档）`
        : account.name,
  }));
}

/**
 * 成员的选项（设计 4.7、WEB-U40）：已归档的档案也在里面（已归档档案的历史
 * 流水照常可查）——状态正常的在前、已归档的排在后面并注明“已归档”，两组
 * 各自按姓名的拼音排。
 */
function memberFilterOptions(
  profiles: MemberProfileResponse[],
): SelectOption[] {
  const byName = (status: MemberProfileResponse["status"]) =>
    sortProfilesByName(profiles.filter((profile) => profile.status === status));
  return [...byName("ACTIVE"), ...byName("ARCHIVED")].map((profile) => ({
    value: profile.id,
    label:
      profile.status === "ARCHIVED"
        ? `${profile.name}（已归档）`
        : profile.name,
  }));
}

/**
 * 流水页的筛选栏（设计 4.2，WEB-U21 到 WEB-U23）：初始值来自地址栏的条件，
 * 点“查询”把条件写进地址（页码回到 1），服务端页面按新条件重新取数；点
 * “重置”回 `/transactions`（条件清掉、日期回到页面补的本月——页面按新地址
 * 重新渲染时这里会带着新的初始值重来）。最小大于最大时在表单里提示、不跳转。
 * 表单里没有接口调用，不用 `useFormSubmit` 的提交护栏（F-002 遗留第 1 条
 * 管的是发请求的表单）。家庭账本里页面多交一份成员档案（`memberProfiles`
 * 属性）：“资金账户”之后多一个“成员”多选（WEB-U40）；个人账本不给这个
 * 属性，没有这一项。
 *
 * 字段横排成栅格（评审 A）：内容区随视口全宽，`xl`（视口 ≥1200px，内容区
 * ≥1152px）下每格 `xl={8}`、一共三行；`sm`（≥576px）两列、宽的格子（日期、
 * 金额）独占一行；`xs` 每格整行。
 */
export function TransactionFilters({
  search,
  categories,
  accounts,
  memberProfiles,
}: {
  search: TransactionSearch;
  categories: CategoryResponse[];
  accounts: AccountResponse[];
  /** 家庭账本下页面取来的成员档案（带已归档的；`undefined` 是个人账本）。 */
  memberProfiles?: MemberProfileResponse[];
}) {
  const router = useRouter();
  const [form] = Form.useForm<FilterValues>();
  // “全部日期”勾上时日期输入禁用（设计 4.2）；页面用 `toHref(search)` 当
  // 重挂载的键：地址变了（查询、重置、翻页）这里带着新的初始值重来
  const allDates =
    Form.useWatch("allDates", { form, preserve: true }) ?? search.allDates;

  const initialValues: FilterValues = {
    keyword: search.keyword ?? "",
    allDates: search.allDates,
    from: search.allDates ? undefined : toControlValue(search.from),
    to: search.allDates ? undefined : toControlValue(search.to),
    types: search.types,
    min: search.min,
    max: search.max,
    categoryIds: search.categoryIds,
    accountIds: search.accountIds,
    memberProfileIds: search.memberProfileIds,
    principal: search.principal,
  };

  return (
    <Form<FilterValues>
      form={form}
      layout="vertical"
      onFinish={(values) => {
        // 两个日期都清空、又没勾“全部日期”时视同勾了（F3-U03，决策 17）：
        // 提交时把勾打上，地址写 range=all，按全部日期查询，不再变回本月
        const allDates = values.allDates || (!values.from && !values.to);
        if (allDates !== values.allDates) {
          form.setFieldValue("allDates", true);
        }
        // 条件写进地址、页码回到第 1 页（WEB-U21：地址里没有 page）；日期
        // 由表单确认过，不算默认日期（写进地址）
        router.push(
          toHref({
            ...search,
            keyword: values.keyword?.trim() || undefined,
            allDates,
            // 控件的 dayjs 值格式化回 `YYYY-MM-DD` 写进地址；清空（null）按没选
            from: allDates
              ? undefined
              : values.from
                ? values.from.format("YYYY-MM-DD")
                : undefined,
            to: allDates
              ? undefined
              : values.to
                ? values.to.format("YYYY-MM-DD")
                : undefined,
            types: values.types ?? [],
            min: values.min || undefined,
            max: values.max || undefined,
            categoryIds: values.categoryIds ?? [],
            accountIds: values.accountIds ?? [],
            memberProfileIds: values.memberProfileIds ?? [],
            principal: values.principal,
            page: 1,
            defaultDates: false,
          }),
        );
      }}
      initialValues={initialValues}
    >
      <Row gutter={16}>
        <Col xs={24} sm={12} xl={8}>
          <Form.Item name="keyword" label="关键词">
            <Input placeholder="备注、分类或账户名称" allowClear />
          </Form.Item>
        </Col>
        <Col xs={24} sm={24} xl={8}>
          {/* “全部日期”和两个并排的日期控件在同一格；复选框和控件底部对齐，
              标签仍在控件上方。日期用 antd 的 DatePicker（决策 16、设计 4.5）：
              控件值是 dayjs，提交时格式化回 YYYY-MM-DD 写进地址——地址栏参数
              和接口查询串的形状不变；解析不出格式（如 from=abc）按空处理，
              提交按没选，控件选不出格式不对的值，不需要格式校验 */}
          <Flex gap={16} align="flex-end">
            <Form.Item name="allDates" valuePropName="checked">
              <Checkbox>全部日期</Checkbox>
            </Form.Item>
            <Form.Item name="from" label="开始日期" style={{ flex: 1 }}>
              <DatePicker format="YYYY-MM-DD" disabled={allDates} />
            </Form.Item>
            <Form.Item name="to" label="结束日期" style={{ flex: 1 }}>
              <DatePicker format="YYYY-MM-DD" disabled={allDates} />
            </Form.Item>
          </Flex>
        </Col>
        <Col xs={24} sm={12} xl={8}>
          <Form.Item name="types" label="交易类型">
            <Select
              mode="multiple"
              options={TYPE_OPTIONS}
              virtual={false}
              placeholder="全部类型"
            />
          </Form.Item>
        </Col>
        <Col xs={24} sm={24} xl={8}>
          <Flex gap={16}>
            <Form.Item
              name="min"
              label="最小金额"
              style={{ flex: 1 }}
              rules={[
                {
                  pattern: AMOUNT_PATTERN,
                  message: "金额要是数字，整数最多 15 位、小数最多两位",
                },
                positiveAmount("金额要大于 0"),
              ]}
            >
              <Input />
            </Form.Item>
            <Form.Item
              name="max"
              label="最大金额"
              dependencies={["min"]}
              validateFirst
              style={{ flex: 1 }}
              rules={[
                {
                  pattern: AMOUNT_PATTERN,
                  message: "金额要是数字，整数最多 15 位、小数最多两位",
                },
                positiveAmount("金额要大于 0"),
                {
                  validator: (_rule, value?: string) => {
                    const min = form.getFieldValue("min") as string | undefined;
                    // 格式的问题由各自的规则报（validateFirst 在没过的规则处
                    // 停住），这里只在两边都是数字时比大小
                    if (
                      !min ||
                      !value ||
                      !AMOUNT_PATTERN.test(min) ||
                      !AMOUNT_PATTERN.test(value)
                    ) {
                      return Promise.resolve();
                    }
                    return new Decimal(min).gt(value)
                      ? Promise.reject(new Error("最小金额不能大于最大金额"))
                      : Promise.resolve();
                  },
                },
              ]}
            >
              <Input />
            </Form.Item>
          </Flex>
        </Col>
        <Col xs={24} sm={12} xl={8}>
          <Form.Item name="categoryIds" label="分类">
            <Select
              mode="multiple"
              options={categoryFilterOptions(categories)}
              virtual={false}
              placeholder="全部分类（含下级）"
            />
          </Form.Item>
        </Col>
        <Col xs={24} sm={12} xl={8}>
          <Form.Item name="accountIds" label="资金账户">
            <Select
              mode="multiple"
              options={accountFilterOptions(accounts)}
              virtual={false}
              placeholder="全部账户"
            />
          </Form.Item>
        </Col>
        {/* 家庭账本（给了成员档案）才有这一项；个人账本没有（WEB-U35） */}
        {memberProfiles && (
          <Col xs={24} sm={12} xl={8}>
            <Form.Item name="memberProfileIds" label="成员">
              <Select
                mode="multiple"
                options={memberFilterOptions(memberProfiles)}
                virtual={false}
                placeholder="全部成员"
              />
            </Form.Item>
          </Col>
        )}
        <Col xs={24} sm={12} xl={8}>
          <Form.Item name="principal" label="本金往来">
            <Select
              options={PRINCIPAL_OPTIONS}
              virtual={false}
              allowClear
              placeholder="全部"
            />
          </Form.Item>
        </Col>
        <Col xs={24} sm={12} xl={16}>
          {/* “查询”“重置”在最后一行的末尾靠右；格子撑满行高、留出表单项的
              下边距，和左边的控件对齐 */}
          <Flex
            gap={8}
            justify="flex-end"
            align="flex-end"
            style={{ height: "100%", paddingBottom: 24 }}
          >
            <Button type="primary" htmlType="submit">
              查询
            </Button>
            <Button onClick={() => router.push("/transactions")}>重置</Button>
          </Flex>
        </Col>
      </Row>
    </Form>
  );
}
