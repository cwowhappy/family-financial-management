"use client";

import { Alert, Button, Form, Input } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  AccountResponse,
  TransactionDefaultsResponse,
} from "@/lib/api/types.gen";
import { todayInLedgerZone } from "@/lib/ledger-date";
import { safeNextPath } from "@/lib/routing";
import { recordTransaction } from "../api";
import { newIdempotencyKey } from "../idempotency-key";
import {
  AccountSelect,
  amountRules,
  accountOptions,
  TRANSACTION_FIELDS,
  type TransactionFormBody,
  type TransactionFormValues,
  transactionDateRules,
} from "./TransactionFields";

/**
 * 转账的表单（设计 4.2、FS-TXN-03）：转出账户、转入账户（都是正常的现金
 * 账户）、金额、交易日期、备注。转出账户默认上次转账的转出账户（决策 07，
 * 可空），转入账户不预选；转出和转入相同在客户端就拦下，不调接口（WEB-U09）。
 * 本 feature 的账本只有人民币，没有“转入金额”这一项。
 *
 * 提交、幂等键、成功和失败的写法同记一笔（正文是转账的形状）。
 */
export function TransferForm({
  accounts,
  defaults,
  next,
}: {
  accounts: AccountResponse[];
  defaults: TransactionDefaultsResponse;
  next?: string;
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<TransactionFormValues>();
  const [formError, setFormError] = useState<string | null>(null);
  // 幂等键：useState 的惰性初始化，组件挂载时生成一次
  const [idempotencyKey] = useState(() => newIdempotencyKey());

  const cashOptions = accountOptions(accounts);

  const initialValues: TransactionFormValues = {
    type: "TRANSFER",
    amount: "",
    fromAccountId: defaults.transfer.accountId ?? undefined,
    transactionDate: todayInLedgerZone(),
  };

  const { pending, submit } = useFormSubmit<TransactionFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      const note =
        values.note && values.note.trim() ? { note: values.note } : {};
      const body: TransactionFormBody = {
        type: "TRANSFER",
        amount: values.amount,
        fromAccountId: values.fromAccountId,
        toAccountId: values.toAccountId,
        transactionDate: values.transactionDate,
        ...note,
      };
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
        <Form.Item
          name="fromAccountId"
          label="转出账户"
          rules={[{ required: true, message: "请选择转出账户" }]}
        >
          <AccountSelect options={cashOptions} />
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
          <AccountSelect options={cashOptions} />
        </Form.Item>
        {/* validateFirst：金额的每条输入只报命中的第一条提示（WEB-U06 同款） */}
        <Form.Item
          name="amount"
          label="金额"
          rules={amountRules()}
          validateFirst
        >
          <Input />
        </Form.Item>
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
