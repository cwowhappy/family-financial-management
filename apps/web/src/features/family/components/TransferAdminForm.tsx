"use client";

import { Alert, Button, Form, Select, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  MembershipResponse,
  TransferAdminRequest,
} from "@/lib/api/types.gen";
import { transferFamilyAdmin } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["membershipId"] as const;

interface TransferAdminFormValues {
  membershipId?: string;
}

/**
 * 转让管理员（设计 4.3 的第五块，只有管理员看到，WEB-U16）：从状态正常的
 * 成员里排除自己选一个人，确认后调转让的接口，成功后重新取数（角色互换、
 * “退出家庭”的入口出现都靠刷新）；家庭只有他一人时选不到人，写明可以先
 * 解散家庭。失败时接口的说明显示在表单旁边。
 */
export function TransferAdminForm({
  memberships,
  myMembershipId,
}: {
  memberships: MembershipResponse[];
  /** 本人（现在的管理员）的成员关系标识：选项里排除自己。 */
  myMembershipId: string;
}) {
  const router = useRouter();
  const [form] = Form.useForm<TransferAdminFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  // 成员列表只含状态正常的（接口 2.1），排除自己就是全部候选
  const candidates = memberships.filter(
    (membership) => membership.id !== myMembershipId,
  );

  const { pending, submit } = useFormSubmit<TransferAdminFormValues>({
    onSubmit: async (values) => {
      setFormError(null);
      if (!values.membershipId) {
        // 没选人：表单的 required 规则先挡住，这里是程序错误的兜底
        return;
      }
      const body: TransferAdminRequest = { membershipId: values.membershipId };
      await transferFamilyAdmin(body);
      // 成功后重新取数：角色互换后家庭信息、成员行、退出与解散块都变了
      router.refresh();
    },
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  if (candidates.length === 0) {
    return (
      <Typography.Text type="secondary">
        家庭只有一位成员，没有人可以接任管理员；可以先解散家庭。
      </Typography.Text>
    );
  }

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
      <Form form={form} layout="inline" onFinish={submit}>
        <Form.Item
          name="membershipId"
          label="新管理员"
          rules={[{ required: true, message: "请选择新的管理员" }]}
        >
          <Select
            style={{ minWidth: 180 }}
            placeholder="选择接任的成员"
            options={candidates.map((membership) => ({
              value: membership.id,
              label: `${membership.nickname}（${membership.username}）`,
            }))}
            virtual={false}
          />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          确认转让
        </Button>
      </Form>
    </>
  );
}
