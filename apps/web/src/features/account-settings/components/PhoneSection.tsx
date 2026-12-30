"use client";

import { Alert, Button, Card, Flex, Form, Input, Tag, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type { UserResponse } from "@/lib/api/types.gen";
import { bindPhone, sendPhoneCode, unbindPhone } from "../api";
import { phoneDisplay } from "../phone-display";
import { UnbindPasswordModal } from "./UnbindPasswordModal";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.2）。 */
const FIELDS = ["phone", "code"] as const;

/** 发出验证码后多少秒内不能重发（需求第 7 条）。 */
const RESEND_SECONDS = 60;

interface PhoneFormValues {
  phone: string;
  code: string;
}

/**
 * 账号安全页的手机号一项（设计 4.2）：未绑定时点“绑定”展开三步表单
 * （输入手机号 → 发送验证码，发出后 60 秒倒计时不能重发 → 输入验证码提交）；
 * 已绑定时显示去掉 `+86` 的号码和“解绑”。`VALIDATION_FAILED` 里对得上
 * 输入框的明细落在输入框下，业务错误码落在表单上方的提示条；绑定成功后
 * `router.refresh()` 让页面重新取 `/users/me`。
 */
export function PhoneSection({ user }: { user: UserResponse }) {
  const router = useRouter();
  const [form] = Form.useForm();
  const [binding, setBinding] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [codeSent, setCodeSent] = useState(false);
  const [sending, setSending] = useState(false);
  const [countdown, setCountdown] = useState(0);
  const [unbindOpen, setUnbindOpen] = useState(false);

  // 倒计时：每秒减一，到零把按钮还给用户
  const counting = countdown > 0;
  useEffect(() => {
    if (!counting) {
      return undefined;
    }
    const timer = setInterval(() => {
      setCountdown((current) => Math.max(current - 1, 0));
    }, 1000);
    return () => clearInterval(timer);
  }, [counting]);

  const toFormError = (error: unknown): string =>
    error instanceof ApiError
      ? (applyApiErrorToForm(form, error, FIELDS) ?? "请求没有成功")
      : "请求没有成功";

  const sendCode = async () => {
    // 手机号没填就先过一遍校验，提示落在输入框下，不发请求
    try {
      await form.validateFields(["phone"]);
    } catch {
      return;
    }
    setSending(true);
    setFormError(null);
    try {
      await sendPhoneCode({ phone: form.getFieldValue("phone") });
      setCodeSent(true);
      setCountdown(RESEND_SECONDS);
    } catch (error) {
      setFormError(toFormError(error));
    } finally {
      setSending(false);
    }
  };

  const { pending, submit } = useFormSubmit<PhoneFormValues>({
    onSubmit: async (values) => {
      await bindPhone({ phone: values.phone, code: values.code });
      router.refresh();
    },
    onError: (error) => {
      setFormError(toFormError(error));
    },
  });

  return (
    <Card title="手机号">
      {user.phone !== null ? (
        <>
          <Flex justify="space-between" align="center">
            <Flex align="center" gap={8}>
              <Tag color="processing">已绑定</Tag>
              <Typography.Text>{phoneDisplay(user.phone)}</Typography.Text>
            </Flex>
            <Button onClick={() => setUnbindOpen(true)}>解绑</Button>
          </Flex>
          <UnbindPasswordModal
            open={unbindOpen}
            title="解绑手机号"
            unbind={(currentPassword) => unbindPhone({ currentPassword })}
            onClose={() => setUnbindOpen(false)}
          />
        </>
      ) : binding ? (
        <>
          {formError && (
            <Alert
              type="error"
              showIcon
              title={formError}
              className={styles.hint}
            />
          )}
          <Form<PhoneFormValues>
            form={form}
            layout="vertical"
            onFinish={submit}
          >
            <Form.Item
              name="phone"
              label="手机号"
              rules={[{ required: true, message: "请输入手机号" }]}
            >
              <Input autoComplete="off" inputMode="numeric" maxLength={11} />
            </Form.Item>
            <Form.Item>
              <Button
                htmlType="button"
                loading={sending}
                disabled={sending || counting}
                onClick={() => void sendCode()}
              >
                {counting ? `${countdown}秒后可重新发送` : "发送验证码"}
              </Button>
            </Form.Item>
            {codeSent && (
              <>
                <Form.Item
                  name="code"
                  label="验证码"
                  rules={[{ required: true, message: "请输入验证码" }]}
                >
                  <Input
                    autoComplete="one-time-code"
                    inputMode="numeric"
                    maxLength={6}
                  />
                </Form.Item>
                <Button
                  type="primary"
                  htmlType="submit"
                  loading={pending}
                  disabled={pending}
                >
                  绑定
                </Button>
              </>
            )}
          </Form>
        </>
      ) : (
        <Flex justify="space-between" align="center">
          <Typography.Text>未绑定</Typography.Text>
          <Button onClick={() => setBinding(true)}>绑定</Button>
        </Flex>
      )}
    </Card>
  );
}
