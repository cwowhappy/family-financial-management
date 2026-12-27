"use client";

import { Alert, Button, Form, Input } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { safeNextPath } from "@/lib/routing";
import { changePassword } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.4）。 */
const FIELDS = ["currentPassword", "newPassword"] as const;

/** 密码的长度按码点数（FS-ACC-01），弱口令和与用户名相同的检查在接口服务里。 */
function passwordLength(value: string): number {
  return [...value].length;
}

/**
 * 修改密码表单（设计 4.3）。默认用在改密码页（验收 18）：成功后回到 `next`
 * 指的站内页面，刷新后布局重新判断登录态；设置页（Task 19）传 `onSuccess`
 * 时改为留在当前页，由调用方提示结果。
 */
export function ChangePasswordForm({
  next,
  onSuccess,
}: {
  next: string;
  onSuccess?: () => void | Promise<void>;
}) {
  const router = useRouter();
  const [form] = Form.useForm();
  const [pending, setPending] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const submit = async (values: {
    currentPassword: string;
    newPassword: string;
  }) => {
    setPending(true);
    setFormError(null);
    try {
      await changePassword({
        currentPassword: values.currentPassword,
        newPassword: values.newPassword,
      });
      if (onSuccess) {
        // 留在当前页，成功的表现交给调用方（设置页提示“已修改、其它设备需要重新登录”）；
        // 旧密码和新密码不留在表单里，改完可以接着改下一次
        setPending(false);
        form.resetFields();
        await onSuccess();
        return;
      }
      // 改密码页的用法：回到 next 指的页面，其它设备的会话已经失效，
      // 刷新让服务端布局重新判断登录态
      router.replace(safeNextPath(next));
      router.refresh();
    } catch (error) {
      setPending(false);
      setFormError(
        error instanceof ApiError
          ? applyApiErrorToForm(form, error, FIELDS)
          : "请求没有成功",
      );
    }
  };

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
          name="currentPassword"
          label="当前密码"
          rules={[{ required: true, message: "请输入当前密码" }]}
        >
          <Input.Password autoComplete="current-password" />
        </Form.Item>
        <Form.Item
          name="newPassword"
          label="新密码"
          rules={[
            { required: true, message: "请输入新密码" },
            {
              validator: (_rule, value?: string) =>
                !value ||
                (passwordLength(value) >= 8 && passwordLength(value) <= 64)
                  ? Promise.resolve()
                  : Promise.reject(new Error("密码要 8 到 64 个字符")),
            },
          ]}
        >
          <Input.Password autoComplete="new-password" />
        </Form.Item>
        <Form.Item
          name="confirm"
          label="确认密码"
          dependencies={["newPassword"]}
          rules={[
            { required: true, message: "请再次输入密码" },
            {
              validator: (_rule, value?: string) =>
                !value || value === form.getFieldValue("newPassword")
                  ? Promise.resolve()
                  : Promise.reject(new Error("两次输入的密码不一致")),
            },
          ]}
        >
          <Input.Password autoComplete="new-password" />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
          block
        >
          修改密码
        </Button>
      </Form>
    </>
  );
}
