"use client";

import { Alert, Form, Input, Modal } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.2）。 */
const FIELDS = ["currentPassword"] as const;

interface UnbindPasswordModalProps {
  /** 对话框开着没有：由调用的组件（手机号、微信两项）控制 */
  open: boolean;
  /** 对话框的标题（“解绑手机号”“解绑微信”） */
  title: string;
  /** 解绑要调的接口，输入的当前密码作为参数（手机号、微信的解绑共用这个对话框） */
  unbind: (currentPassword: string) => Promise<unknown>;
  /** 关闭对话框（取消，或解绑成功之后） */
  onClose: () => void;
}

/**
 * 解绑共用的对话框（设计 4.2）：手机号和微信的“解绑”都弹它，输入当前
 * 密码后提交，接哪个解绑接口由 `unbind` 属性传进来。密码错误
 * （`ACC_WRONG_CURRENT_PASSWORD`）的说明落在密码输入框下——接口对这个
 * 错误码不带字段明细，这里按码对到 `currentPassword` 上；其它对得上
 * 输入框的明细照 `applyApiErrorToForm` 的口径，对不上的显示在表单上方。
 * 成功后关闭对话框并 `router.refresh()`，页面重新取 `/users/me`。
 */
export function UnbindPasswordModal({
  open,
  title,
  unbind,
  onClose,
}: UnbindPasswordModalProps) {
  const router = useRouter();
  const [form] = Form.useForm();
  const [formError, setFormError] = useState<string | null>(null);

  // 关掉（取消或解绑成功）都清掉上一次的输入和错误，下一次打开是新的
  const closeAndReset = () => {
    form.resetFields();
    setFormError(null);
    onClose();
  };

  const toFormError = (error: unknown): string | null => {
    if (!(error instanceof ApiError)) {
      return "请求没有成功";
    }
    // 接口对密码错误不带字段明细，按错误码对到 currentPassword 上
    if (error.code === "ACC_WRONG_CURRENT_PASSWORD") {
      form.setFields([{ name: "currentPassword", errors: [error.message] }]);
      return null;
    }
    // 明细都对上了字段（返回 null）就不落提示条（照 ChangePasswordForm）
    return applyApiErrorToForm(form, error, FIELDS);
  };

  const { pending, submit } = useFormSubmit<{ currentPassword: string }>({
    onSubmit: async (values) => {
      await unbind(values.currentPassword);
      closeAndReset();
      router.refresh();
    },
    onError: (error) => {
      setFormError(toFormError(error));
    },
  });

  return (
    <Modal
      title={title}
      open={open}
      onOk={() => form.submit()}
      onCancel={closeAndReset}
      okText="解绑"
      cancelText="取消"
      confirmLoading={pending}
      okButtonProps={{ disabled: pending }}
    >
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
      </Form>
    </Modal>
  );
}
