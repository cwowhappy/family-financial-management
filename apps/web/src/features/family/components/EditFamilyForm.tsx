"use client";

import { Alert, Button, Form, Input, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type { FamilyResponse, UpdateFamilyRequest } from "@/lib/api/types.gen";
import {
  familyAvatar,
  FAMILY_AVATAR_OPTIONS,
  type FamilyAvatarKey,
} from "../family-avatars";
import { updateFamily } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["name", "avatar"] as const;

/** 表单值：头像选填，沿用原来的。 */
interface EditFamilyFormValues {
  name: string;
  avatar?: FamilyAvatarKey;
}

/** 头像的选项：和创建表单同一份（内置图标集里除 `default` 之外的键）。 */
const AVATAR_OPTIONS = FAMILY_AVATAR_OPTIONS.map((key) => ({
  value: key,
  label: familyAvatar(key),
}));

/**
 * 编辑家庭信息的表单（设计 4.3 的第一块，WEB-U15）：名称和头像的规则同创建
 * （去掉首尾空白后 2 到 20 个字）；头像可以一起换，沿用原来的——原值在选项
 * 里就预填，不在（缺省的 `default`、或前端不认识的键）就不预选，保存时正文
 * 不带 `avatar`、接口落回缺省的 `default`。保存成功后重新取数（`router.refresh()`）
 * 并通知父组件回到展示（`onSaved`）；取消由 `onCancel` 回到展示。
 */
export function EditFamilyForm({
  family,
  onCancel,
  onSaved,
}: {
  family: FamilyResponse;
  onCancel: () => void;
  /** 保存成功（重新取数已发起）之后由父组件收起表单。 */
  onSaved: () => void;
}) {
  const router = useRouter();
  const [form] = Form.useForm<EditFamilyFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const initialValues: EditFamilyFormValues = {
    name: family.name,
    // 选项里没有 `default`（设计 4.2：不选用系统默认头像），前端不认识的键
    // 同样没有选项：都不预选，免得下拉里显示原始的键名而不是图标
    avatar: FAMILY_AVATAR_OPTIONS.includes(family.avatar as FamilyAvatarKey)
      ? (family.avatar as FamilyAvatarKey)
      : undefined,
  };

  const { pending, submit } = useFormSubmit<EditFamilyFormValues>({
    // 只管发请求和成功之后的事（重新取数、收起表单）；表单级的错误状态由它在这里清掉
    onSubmit: async (values) => {
      setFormError(null);
      const body: UpdateFamilyRequest = {
        name: values.name.trim(),
        ...(values.avatar ? { avatar: values.avatar } : {}),
      };
      await updateFamily(body);
      // 成功后重新取数：家庭信息和页头（家庭账本的名称）都由服务端重新渲染
      router.refresh();
      // `router.refresh()` 保留客户端组件的状态，编辑表单不会自己收起，
      // 由父组件把展示换回来（`router.refresh()` 之后调用，刷新是它的前提）
      onSaved();
    },
    // 失败时错误的落位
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
          name="name"
          label="家庭名称"
          rules={[
            { required: true, whitespace: true, message: "请输入家庭名称" },
            {
              validator: (_rule, value?: string) => {
                const trimmed = (value ?? "").trim();
                if (trimmed.length < 2) {
                  return Promise.reject(new Error("名称至少 2 个字"));
                }
                return trimmed.length > 20
                  ? Promise.reject(new Error("名称最多 20 个字"))
                  : Promise.resolve();
              },
            },
          ]}
        >
          <Input />
        </Form.Item>
        <Form.Item name="avatar" label="头像">
          <Select options={AVATAR_OPTIONS} virtual={false} allowClear />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          保存
        </Button>
        <Button onClick={onCancel} disabled={pending}>
          取消
        </Button>
      </Form>
    </>
  );
}
