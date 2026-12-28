"use client";

import { Alert, Button, Form, Input, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { TRANSACTION_TYPE_NAMES } from "@/features/transactions/transaction-type-names";
import { plainAmount } from "@/lib/amount-rules";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { safeNextPath } from "@/lib/routing";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  CategoryResponse,
  MemberProfileResponse,
  TransactionResponse,
} from "@/lib/api/types.gen";
import { updateTransaction } from "../api";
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
  withCurrentOption,
} from "./TransactionFields";

/**
 * 编辑已有的一笔流水（设计 4.2、FS-TXN-06）：类型是禁用的控件（接口也不允许
 * 改类型）；其余字段照这一笔的类型出——收入、支出是金额、分类、资金账户，
 * 转账是金额、转出账户、转入账户；日期不晚于账本时区的今天。账户和分类的
 * 可用选项由页面在服务端取好经属性进来（字段的组件在 TransactionFields）。
 *
 * 家庭账本里页面多交一份成员档案（`memberProfiles` 属性，带已归档的）：
 * 收入、支出的编辑多一个必选的“成员”下拉（选项是状态正常的档案按姓名的
 * 拼音排），这一笔自己的档案即使已归档也保留为选中的选项、注明“已归档”
 * （照账户的 `withCurrentOption` 的做法）；页面取来的别的已归档档案不出现在
 * 选项里。没改成员就保存时原样带回这一笔的档案（WEB-U36、U37）。这一笔是
 * 转账时没有“成员”这一项、正文里也没有 `memberProfileId`——转账的成员由
 * 接口定（记的是记账的人，TXM-I05、TXM-I06），改不了。个人账本不给这个
 * 属性：没有“成员”这一项、正文里也没有这个键（WEB-U35）。
 *
 * 这一笔现在用的账户或分类即使后来不可用了（归档、隐藏），也保留为选中的
 * 选项、提交时原样带回（需求第 40 条：接口只检查改动过的引用）。提交成功后
 * 回到流水列表并刷新——`next` 是列表放进地址里的返回地址（需求第 43 条），
 * 不是站内路径或缺省时回 `/transactions`；接口的错误照 AccountForm 的写法落
 * 回表单。
 */
export function TransactionForm({
  transaction,
  accounts,
  categories,
  memberProfiles,
  next,
}: {
  transaction: TransactionResponse;
  accounts: AccountResponse[];
  categories: CategoryResponse[];
  /** 家庭账本下页面取来的成员档案（带已归档的；`undefined` 是个人账本）。 */
  memberProfiles?: MemberProfileResponse[];
  next?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const isTransfer = transaction.type === "TRANSFER";
  const cashOptions = accountOptions(accounts);
  // 这一笔的账户在转出（转账）或资金账户（收入、支出）的位置上，都叫“from”
  const fromOptions = withCurrentOption(
    cashOptions,
    transaction.accountId,
    transaction.accountName,
    "已归档",
  );
  const toOptions = isTransfer
    ? withCurrentOption(
        cashOptions,
        transaction.toAccountId,
        transaction.toAccountName,
        "已归档",
      )
    : cashOptions;
  const categoryOptionsForType = isTransfer
    ? []
    : withCurrentOption(
        categoryOptions(categories, transaction.type),
        transaction.categoryId,
        transaction.categoryName,
        "已隐藏",
      );
  // 成员的选项（`undefined` 是个人账本或转账，没有“成员”这一项）：正常的
  // 按拼音排，这一笔自己的档案（可能已归档）不在里面时补在最后并注明
  const memberOptions =
    memberProfiles && !isTransfer
      ? withCurrentOption(
          memberProfileOptions(memberProfiles),
          transaction.memberProfileId,
          transaction.memberProfileName,
          "已归档",
        )
      : undefined;

  const initialValues: TransactionFormValues = {
    type: transaction.type,
    // 接口读出来的金额带着列的小数位，先规范成表单能接受的写法再预填
    // （否则会被自己的“小数最多两位”拦下，见 `plainAmount` 的注释）
    amount: plainAmount(transaction.amount),
    categoryId: transaction.categoryId ?? undefined,
    accountId: transaction.accountId,
    fromAccountId: transaction.accountId,
    toAccountId: transaction.toAccountId ?? undefined,
    // 选中的是这一笔自己的档案（已归档的也在选项里，WEB-U36）
    memberProfileId:
      !isTransfer && memberProfiles
        ? (transaction.memberProfileId ?? undefined)
        : undefined,
    transactionDate: transaction.transactionDate,
    note: transaction.note ?? undefined,
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      // 类型带这一笔原来的值（WEB-U12：类型的控件是禁用的，接口也不接受别的值）；
      // 金额原样作为字符串（设计 4.3）；备注空着就不传（照 AccountForm 的比例字段）
      const shared = {
        type: transaction.type,
        amount: values.amount,
        transactionDate: values.transactionDate,
      };
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = isTransfer
        ? {
            ...shared,
            fromAccountId: values.fromAccountId,
            toAccountId: values.toAccountId,
            ...note,
          }
        : {
            ...shared,
            accountId: values.accountId,
            categoryId: values.categoryId,
            ...note,
          };
      // 家庭账本（给了成员档案）且不是转账才带成员：没改就原样带回这一笔的
      // （WEB-U37）；转账的正文里没有这个键（WEB-U38）
      if (memberProfiles && !isTransfer) {
        body.memberProfileId = values.memberProfileId;
      }
      await updateTransaction(ledger.id, transaction.id, body);
      // 成功后回到流水列表（带了 next 时是带条件的列表地址），刷新让服务端
      // 重新取数（设计 4.2）
      router.push(safeNextPath(next, "/transactions"));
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
          <Select
            options={[
              {
                value: transaction.type,
                label: TRANSACTION_TYPE_NAMES[transaction.type],
              },
            ]}
            disabled
            virtual={false}
          />
        </Form.Item>
        <Form.Item
          name="amount"
          label="金额"
          rules={amountRules()}
          validateFirst
        >
          <Input />
        </Form.Item>
        {isTransfer ? (
          <>
            <Form.Item
              name="fromAccountId"
              label="转出账户"
              rules={[{ required: true, message: "请选择转出账户" }]}
            >
              <AccountSelect options={fromOptions} />
            </Form.Item>
            <Form.Item
              name="toAccountId"
              label="转入账户"
              dependencies={["fromAccountId"]}
              rules={[
                { required: true, message: "请选择转入账户" },
                {
                  validator: (_rule, value?: string) =>
                    !value || value !== form.getFieldValue("fromAccountId")
                      ? Promise.resolve()
                      : Promise.reject(new Error("转出和转入不能是同一个账户")),
                },
              ]}
            >
              <AccountSelect options={toOptions} />
            </Form.Item>
          </>
        ) : (
          <>
            <Form.Item
              name="categoryId"
              label="分类"
              rules={[{ required: true, message: "请选择分类" }]}
            >
              <CategorySelect options={categoryOptionsForType} />
            </Form.Item>
            <Form.Item
              name="accountId"
              label="资金账户"
              rules={[{ required: true, message: "请选择资金账户" }]}
            >
              <AccountSelect options={fromOptions} />
            </Form.Item>
            {/* 家庭账本（给了成员档案）才有这一项，必选；转账没有（WEB-U38） */}
            {memberOptions && (
              <Form.Item
                name="memberProfileId"
                label="成员"
                rules={[{ required: true, message: "请选择成员" }]}
              >
                <MemberSelect options={memberOptions} />
              </Form.Item>
            )}
          </>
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
