"use client";

import { Alert, Button, Form, Input, Radio } from "antd";
import type { RadioChangeEvent } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  CategoryDefaults,
  CategoryResponse,
  MemberProfileResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { safeNextPath } from "@/lib/routing";
import { recordTransaction } from "../api";
import { newIdempotencyKey } from "../idempotency-key";
import {
  AccountSelect,
  amountRules,
  CategorySelect,
  MemberSelect,
  categoryOptions,
  memberProfileOptions,
  accountOptions,
  TRANSACTION_FIELDS,
  type TransactionFormBody,
  type TransactionFormValues,
  transactionDateRules,
} from "./TransactionFields";

/** 收入、支出的切换选项（转账在另一个表单里，这里没有）。 */
const TYPE_OPTIONS = (["EXPENSE", "INCOME"] as const).map((value) => ({
  value,
  label: TRANSACTION_TYPE_NAMES[value],
}));

/** 类型的值（大写）对应的默认值分组（接口的分组字段是小写的 expense、income）。 */
function defaultsFor(
  defaults: TransactionDefaultsResponse,
  type: "INCOME" | "EXPENSE",
): CategoryDefaults {
  return type === "INCOME" ? defaults.income : defaults.expense;
}

/**
 * 记一笔的表单（设计 4.2、FS-TXN-01）：支出或收入的切换、金额、分类、资金
 * 账户、交易日期、备注。类型默认支出，日期默认账本时区的今天且不晚于今天。
 * 账户和分类默认选上次使用的（决策 07，默认值由页面在服务端取好经属性进来，
 * 每一项可空）；查询参数带来的账户只有在选项里才预选。切换类型时分类的下拉
 * 换成新类型的分类、按新类型的默认值重新预选（null 不预选），账户不动
 * （需求第 26、32 条）。
 *
 * 家庭账本里页面多交一份状态正常的成员档案（`memberProfiles` 属性）：表单
 * 显示必选的“成员”下拉，预选 `defaults.memberProfileId`（不在选项里就不
 * 预选，WEB-U34），提交带 `memberProfileId`；个人账本不给这个属性——没有
 * “成员”这一项、正文里也没有这个键（WEB-U35）。靠“有没有这个属性”区分，
 * 不用空数组区分：家庭账本里一个状态正常的档案都没有时也要显示必选的成员，
 * 用户才知道为什么保存不了。
 *
 * 提交带 `Idempotency-Key`（进入表单生成一次，提交失败留在表单时不变，
 * WEB-U07）；成功后回到 `next` 指的站内页面（缺省首页）并刷新，让服务端
 * 重新取数（WEB-U08）；接口的错误照 TransactionForm 的写法落回表单。
 */
export function RecordTransactionForm({
  accounts,
  categories,
  defaults,
  memberProfiles,
  type = "EXPENSE",
  next,
  accountId,
}: {
  accounts: AccountResponse[];
  categories: CategoryResponse[];
  defaults: TransactionDefaultsResponse;
  /** 家庭账本下页面取来的成员档案（`undefined` 是个人账本，不显示成员）。 */
  memberProfiles?: MemberProfileResponse[];
  type?: "INCOME" | "EXPENSE";
  next?: string;
  accountId?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  // 幂等键：useState 的惰性初始化，组件挂载时生成一次
  const [idempotencyKey] = useState(() => newIdempotencyKey());

  const cashOptions = accountOptions(accounts);
  const currentType = Form.useWatch("type", { form, preserve: true }) ?? type;
  // 预选的账户：查询参数带来的 accountId 只有在选项里才用（WEB-U05 的入口），
  // 否则用这个类型的默认账户（决策 07；没有默认就是 null，不预选）
  const initialAccountId =
    accountId && cashOptions.some((option) => option.value === accountId)
      ? accountId
      : (defaultsFor(defaults, type).accountId ?? undefined);
  // 成员的选项（`undefined` 是个人账本，没有“成员”这一项，WEB-U35）
  const memberOptions = memberProfiles
    ? memberProfileOptions(memberProfiles)
    : undefined;
  // 预选的成员：默认值里的档案只有在选项里才用（WEB-U34：不在选项里就不预选）
  const initialMemberProfileId =
    memberOptions &&
    defaults.memberProfileId &&
    memberOptions.some((option) => option.value === defaults.memberProfileId)
      ? defaults.memberProfileId
      : undefined;

  const initialValues: TransactionFormValues = {
    type,
    amount: "",
    categoryId: defaultsFor(defaults, type).categoryId ?? undefined,
    accountId: initialAccountId,
    memberProfileId: initialMemberProfileId,
    transactionDate: todayInLedgerZone(),
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      // 金额原样作为字符串（设计 4.3）；备注空着就不传（照 TransactionForm）
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = {
        type: values.type,
        amount: values.amount,
        accountId: values.accountId,
        categoryId: values.categoryId,
        transactionDate: values.transactionDate,
        ...note,
      };
      // 家庭账本（给了成员档案）才带成员；个人账本的正文里没有这个键（WEB-U35）
      if (memberOptions) {
        body.memberProfileId = values.memberProfileId;
      }
      await recordTransaction(ledger.id, body, idempotencyKey);
      // 成功后回到 next 指的站内页面（缺省首页），刷新让服务端重新取数（设计 4.2）
      router.push(safeNextPath(next));
      router.refresh();
    },
    // 失败时错误的落位
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, TRANSACTION_FIELDS));
    },
  });

  return (
    <>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={initialValues}
      >
        <Form.Item name="type" label="类型">
          <Radio.Group
            optionType="button"
            options={TYPE_OPTIONS}
            onChange={(event: RadioChangeEvent) => {
              // 换类型后分类按新类型的默认值重新预选（null 不预选，需求第 32
              // 条）；账户是用户已经选了的，不跟着换
              const nextType = event.target.value as "INCOME" | "EXPENSE";
              form.setFieldValue(
                "categoryId",
                defaultsFor(defaults, nextType).categoryId ?? undefined,
              );
            }}
          />
        </Form.Item>
        {/* validateFirst：金额的每条输入只报命中的第一条提示（WEB-U06） */}
        <Form.Item
          name="amount"
          label="金额"
          rules={amountRules()}
          validateFirst
        >
          <Input />
        </Form.Item>
        <Form.Item
          name="categoryId"
          label="分类"
          rules={[{ required: true, message: "请选择分类" }]}
        >
          <CategorySelect options={categoryOptions(categories, currentType)} />
        </Form.Item>
        <Form.Item
          name="accountId"
          label="资金账户"
          rules={[{ required: true, message: "请选择资金账户" }]}
        >
          <AccountSelect options={cashOptions} />
        </Form.Item>
        {/* 家庭账本（给了成员档案）才有这一项，必选（WEB-U34）；个人账本没有 */}
        {memberOptions && (
          <Form.Item
            name="memberProfileId"
            label="成员"
            rules={[{ required: true, message: "请选择成员" }]}
          >
            <MemberSelect options={memberOptions} />
          </Form.Item>
        )}
        <Form.Item
          name="transactionDate"
          label="交易日期"
          rules={transactionDateRules()}
        >
          <Input placeholder="YYYY-MM-DD" />
        </Form.Item>
        <Form.Item
          name="note"
          label="备注"
          rules={[{ max: 200, message: "备注最多 200 个字" }]}
        >
          <Input maxLength={200} />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          保存
        </Button>
      </Form>
    </>
  );
}
