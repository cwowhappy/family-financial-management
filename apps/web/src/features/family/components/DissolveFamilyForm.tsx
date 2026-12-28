"use client";

import { Alert, Button, Form, Input, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  DissolveFamilyRequest,
  FamilyResponse,
} from "@/lib/api/types.gen";
import { dissolveFamily } from "../api";
import { switchToPersonalLedgerThenRefresh } from "./use-family-action";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["name"] as const;

interface DissolveFamilyFormValues {
  name?: string;
}

/**
 * 解散家庭（设计 4.3 的第五块，只有管理员看到，WEB-U19）：说明写明家庭账本
 * 的数据将全部删除、无法恢复；输入的家庭名称去掉首尾空白后和家庭名称相同
 * 才能点确认；确认后调解散的接口，成功后先把当前账本切回个人账本再刷新
 * （共用的 `switchToPersonalLedgerThenRefresh`），页面变成“没有家庭”的形态。
 * 失败时接口的说明显示在表单旁边。
 */
export function DissolveFamilyForm({
  family,
  personalLedgerId,
}: {
  family: FamilyResponse;
  personalLedgerId: string;
}) {
  const router = useRouter();
  const [form] = Form.useForm<DissolveFamilyFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  // 确认按钮跟着输入走：去掉首尾空白后和家庭名称相同才能点（WEB-U19）
  const name = Form.useWatch("name", form);
  const nameMatches = (name ?? "").trim() === family.name;

  const { pending, submit } = useFormSubmit<DissolveFamilyFormValues>({
    onSubmit: async (values) => {
      setFormError(null);
      const body: DissolveFamilyRequest = {
        name: (values.name ?? "").trim(),
      };
      await dissolveFamily(body);
      // 成功后先切回个人账本再刷新（设计 4.3）；切换失败由共用收尾兜底
      await switchToPersonalLedgerThenRefresh(personalLedgerId, router);
    },
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  return (
    <>
      <Typography.Text type="danger">
        解散后，家庭账本的数据将全部删除、无法恢复。
      </Typography.Text>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      <Form form={form} layout="inline" onFinish={submit}>
        <Form.Item name="name" label="家庭名称">
          <Input placeholder="输入家庭名称确认" autoComplete="off" />
        </Form.Item>
        <Button
          type="primary"
          danger
          htmlType="submit"
          loading={pending}
          disabled={!nameMatches || pending}
        >
          确认解散
        </Button>
      </Form>
    </>
  );
}
