"use client";

import { Alert, Button, Form, Input, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type { CreateFamilyRequest } from "@/lib/api/types.gen";
import {
  familyAvatar,
  FAMILY_AVATAR_OPTIONS,
  type FamilyAvatarKey,
} from "../family-avatars";
import { createFamily } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["name", "avatar"] as const;

/** 表单值：头像选填，不选时提交的正文里没有它。 */
interface CreateFamilyFormValues {
  name: string;
  avatar?: FamilyAvatarKey;
}

/** 头像的选项：内置图标集里除 `default` 之外的键（设计 4.2：不选用系统默认头像）。 */
const AVATAR_OPTIONS = FAMILY_AVATAR_OPTIONS.map((key) => ({
  value: key,
  label: familyAvatar(key),
}));

/**
 * 创建家庭的表单（设计 4.2）：名称去掉首尾空白后 2 到 20 个字（留空、太短、
 * 太长的提示照用例的原文，长度按去掉空白后的算）；头像选填，不选时正文里
 * 不带 `avatar`。已属于家庭的错误（`ACC_ALREADY_IN_FAMILY`，没有明细）照
 * `applyApiErrorToForm` 的默认口径落在表单上方，并刷新页面——服务端会取到
 * 当前家庭，页面换成“有家庭”的形态。创建成功后当前账本已经切到家庭账本，
 * 刷新让页头变成切换器（设计 4.2）。
 */
export function CreateFamilyForm() {
  const router = useRouter();
  const [form] = Form.useForm<CreateFamilyFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const { pending, submit } = useFormSubmit<CreateFamilyFormValues>({
    // 只管发请求和成功之后的事（刷新）；表单级的错误状态由它在这里清掉
    onSubmit: async (values) => {
      setFormError(null);
      const body: CreateFamilyRequest = {
        name: values.name.trim(),
        // 选填项不带：接口在正文没有 avatar 时落缺省的 default
        ...(values.avatar ? { avatar: values.avatar } : {}),
      };
      await createFamily(body);
      // 成功后刷新页面：家庭页和页头（切换器）都由服务端重新取数（设计 4.2）
      router.refresh();
    },
    // 失败时错误的落位
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
      if (error.code === "ACC_ALREADY_IN_FAMILY") {
        // 已属于家庭：说明显示在表单上方，同时刷新页面（设计 4.2）
        router.refresh();
      }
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
      <Form form={form} layout="vertical" onFinish={submit}>
        <Form.Item
          name="name"
          label="家庭名称"
          rules={[
            { required: true, whitespace: true, message: "请输入家庭名称" },
            {
              // 长度按去掉首尾空白后的算（WEB-U04：提交时正文里的名称也是去掉空白后的）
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
          创建
        </Button>
      </Form>
    </>
  );
}
