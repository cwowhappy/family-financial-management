"use client";

import { Alert, Button, Form, Select, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import {
  buildCategoryTree,
  descendantIds,
  flattenTree,
  indentLabel,
} from "../category-tree";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type { CategoryResponse } from "@/lib/api/types.gen";
import { mergeCategory } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = ["targetId"] as const;

/** 表单值：目标必选。 */
interface MergeFormValues {
  targetId: string;
}

/**
 * 目标的选项（设计 4.2、WEB-U16）：同类型、状态正常、不是来源自己和它的
 * 下级（已隐藏的也不行）的分类；一级的排在前面、下级缩进一级。
 */
function targetOptions(
  categories: CategoryResponse[],
  source: CategoryResponse,
) {
  const excluded = descendantIds(categories, [source.id]);
  const eligible = categories.filter(
    (category) =>
      category.type === source.type &&
      category.status === "ACTIVE" &&
      !excluded.has(category.id),
  );
  return flattenTree(buildCategoryTree(eligible, source.type))
    .sort((a, b) => a.depth - b.depth) // 一级的在前，同层保持原有次序
    .map((row) => ({
      value: row.category.id,
      label: indentLabel(row.depth, row.category.name),
    }));
}

/**
 * 合并分类的表单（设计 4.2、WEB-U16）：显示来源的名称和提示（来源名下的
 * 流水都会改归目标、来源变为已隐藏），选目标（必选，选项照 WEB-U16）。
 * 提交调合并的接口，成功回管理页；`CAT_MERGE_TARGET_INVALID` 落目标的
 * 输入框下面，其余落表单上方。
 */
export function MergeForm({
  source,
  categories,
}: {
  source: CategoryResponse;
  categories: CategoryResponse[];
}) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<MergeFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const { pending, submit } = useFormSubmit<MergeFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      await mergeCategory(ledger.id, source.id, { targetId: values.targetId });
      router.push("/settings/categories");
      router.refresh();
    },
    // 失败时错误的落位（WEB-U16）
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      if (error.code === "CAT_MERGE_TARGET_INVALID") {
        // WEB-U16：目标不合适的说明落在目标的输入框下面
        form.setFields([{ name: "targetId", errors: [error.message] }]);
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  return (
    <>
      <Typography.Paragraph>来源分类：{source.name}</Typography.Paragraph>
      <Alert
        type="warning"
        showIcon
        title={`${source.name}名下的流水都会改归目标，${source.name}变为已隐藏`}
        className={styles.hint}
      />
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
        initialValues={{ targetId: "" }}
      >
        <Form.Item
          name="targetId"
          label="目标分类"
          rules={[{ required: true, message: "请选择目标分类" }]}
        >
          <Select options={targetOptions(categories, source)} virtual={false} />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          确认合并
        </Button>
      </Form>
    </>
  );
}
