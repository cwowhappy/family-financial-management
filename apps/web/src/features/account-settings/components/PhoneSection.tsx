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

/** 手机号的格式：和接口请求对象上的正则同一条（服务端先 trim 再校验）。 */
const PHONE_PATTERN = /^1[3-9]\d{9}$/;

interface PhoneFormValues {
  phone: string;
  code: string;
}

/**
 * 未绑定的形态：“未绑定 + 绑定”一行和三步表单（输入手机号 → 发送验证码，
 * 发出后 60 秒倒计时不能重发 → 输入验证码提交）。表单和它的状态（展开、
 * 已发码、倒计时、提示、输入值）只属于“这一轮未绑定”：父组件以
 * `user.phone` 为 key 挂它，绑定成功后换到已绑定的形态把它卸载，解绑后
 * 重新挂载——输入和倒计时都是新的，上一轮的三步表单不留到解绑后的页面。
 */
function UnboundPhoneForm() {
  const router = useRouter();
  const [form] = Form.useForm();
  const [binding, setBinding] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [codeSent, setCodeSent] = useState(false);
  const [sending, setSending] = useState(false);
  const [countdown, setCountdown] = useState(0);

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

  // 对得上的明细落框下后返回 null，这时不落提示条（照 ChangePasswordForm）
  const toFormError = (error: unknown): string | null =>
    error instanceof ApiError
      ? applyApiErrorToForm(form, error, FIELDS)
      : "请求没有成功";

  const sendCode = async () => {
    // 手机号没填或格式不对先过一遍校验，提示落在输入框下，不发请求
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
      // 上一次的提示不挂着陪用户改输入重提（照 ChangePasswordForm 的先例）
      setFormError(null);
      await bindPhone({ phone: values.phone, code: values.code });
      router.refresh();
    },
    onError: (error) => {
      setFormError(toFormError(error));
      // 另一个会话刚把这个账号的手机号绑上了：服务端的数据已经变了，
      // 刷新拿最新状态；提示条照旧显示
      if (
        error instanceof ApiError &&
        error.code === "ACC_PHONE_ALREADY_BOUND"
      ) {
        router.refresh();
      }
    },
  });

  if (!binding) {
    return (
      <Flex justify="space-between" align="center">
        <Typography.Text>未绑定</Typography.Text>
        <Button onClick={() => setBinding(true)}>绑定</Button>
      </Flex>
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
      <Form<PhoneFormValues> form={form} layout="vertical" onFinish={submit}>
        <Form.Item
          name="phone"
          label="手机号"
          rules={[
            { required: true, whitespace: true, message: "请输入手机号" },
            {
              // 和服务端同一句文案；服务端对去空白的值校验（compact 构造器
              // 先 trim），这里用 transform 对去空白的值校验，提交的正文
              // 仍是用户输入的原样
              pattern: PHONE_PATTERN,
              transform: (value?: string) => value?.trim(),
              message: "请输入正确的手机号",
            },
          ]}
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
  );
}

/**
 * 账号安全页的手机号一项（设计 4.2）：未绑定时显示“未绑定”和“绑定”
 * （展开是三步表单），已绑定时显示去掉 `+86` 的号码和“解绑”。绑定成功
 * 后 `router.refresh()` 让页面重新取 `/users/me`，形态随 `user.phone`
 * 切换。
 */
export function PhoneSection({ user }: { user: UserResponse }) {
  const [unbindOpen, setUnbindOpen] = useState(false);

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
      ) : (
        <UnboundPhoneForm key={user.phone ?? "unbound"} />
      )}
    </Card>
  );
}
