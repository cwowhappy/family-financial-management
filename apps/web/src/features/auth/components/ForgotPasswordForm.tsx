"use client";

import { Alert, Button, Form, Input, Typography } from "antd";
import Link from "next/link";
import { useEffect, useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import { resetPassword, sendPasswordResetCode } from "../api";

/** 第一步表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.4）。 */
const USERNAME_FIELDS = ["username"] as const;

/** 第二步表单里有的字段：用户名在第二步没有输入框，它的明细对不上、自然落到提示条（设计 4.3）。 */
const RESET_FIELDS = ["code", "newPassword"] as const;

/** 发出验证码后多少秒内不能重发（需求第 7 条）；第一条已在第一步发出，进第二步就在倒计时里。 */
const RESEND_SECONDS = 60;

/** 验证码的格式：和接口请求对象上的正则同一条（服务端先去前后空白再校验）。 */
const CODE_PATTERN = /^\d{6}$/;

/** 密码的长度按码点数（FS-ACC-01），弱口令和与用户名相同的检查在接口服务里。 */
function passwordLength(value: string): number {
  return [...value].length;
}

interface UsernameFormValues {
  username: string;
}

interface ResetFormValues {
  code: string;
  newPassword: string;
  confirm: string;
}

/**
 * 忘记密码表单的三步找回流程（设计 4.3、决策 02）：输入用户名发码 →
 * `phoneMasked` 非空进第二步（掩码、60 秒倒计时、验证码与新密码含确认，
 * 确认照注册表单只在前端比对）；为空显示“这个账号没有绑定手机号，请
 * 联系产品负责人重置”（用户名不存在是同一个响应，页面不区分）→ 成功后
 * 提示用新密码登录并给出去登录的链接，不自动登录。三个状态都在组件里，
 * 不引入路由状态（设计 4.4）。
 */
export function ForgotPasswordForm() {
  const [usernameForm] = Form.useForm<UsernameFormValues>();
  const [resetForm] = Form.useForm<ResetFormValues>();
  const [step, setStep] = useState<"username" | "reset" | "done">("username");
  // 第一步提交后记住的用户名：第二步的提交和重发都从状态里带，不依赖输入框还在
  const [username, setUsername] = useState("");
  // 最近一次发码响应的掩码：非空是第二步显示的号码；为空是没绑定或用户名不存在的同形响应
  const [phoneMasked, setPhoneMasked] = useState<string | null>(null);
  const [noPhone, setNoPhone] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [resending, setResending] = useState(false);
  const [countdown, setCountdown] = useState(0);

  // 倒计时：每秒减一，到零把按钮还给用户（照账号安全页手机号的写法）；
  // 卸载时随 effect 的清理函数停掉定时器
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

  // 对得上的明细落框下后返回 null，这时不落提示条（照账号安全页手机号的写法）
  const toUsernameFormError = (error: unknown): string | null =>
    error instanceof ApiError
      ? applyApiErrorToForm(usernameForm, error, USERNAME_FIELDS)
      : "请求没有成功";

  const toResetFormError = (error: unknown): string | null =>
    error instanceof ApiError
      ? applyApiErrorToForm(resetForm, error, RESET_FIELDS)
      : "请求没有成功";

  // 第一步：发码。掩码非空进第二步并开始倒计时；为空留在第一步显示提示
  const { pending: sending, submit: submitUsername } =
    useFormSubmit<UsernameFormValues>({
      onSubmit: async (values) => {
        // 上一次的提示不挂着陪用户改输入重提（照 ChangePasswordForm 的先例）；
        // “没有绑定手机号”指着上一个用户名，换账号提交也一并收掉
        setFormError(null);
        setNoPhone(false);
        const response = await sendPasswordResetCode({
          username: values.username,
        });
        setNoPhone(response.phoneMasked === null);
        if (response.phoneMasked !== null) {
          setUsername(values.username);
          setPhoneMasked(response.phoneMasked);
          // 上一轮留在第二步的验证码和密码不回填（重发为空折返后再进去，
          // 旧码多半已失效；antd 默认 preserve，不重置会原样回填）
          resetForm.resetFields();
          setCountdown(RESEND_SECONDS);
          setStep("reset");
        }
      },
      onError: (error) => setFormError(toUsernameFormError(error)),
    });

  // 第二步里的重发：掩码还在就重新倒计时；为空（这期间解绑了手机号）
  // 回到第一步“没有绑定手机号”的形态
  const resend = async () => {
    setResending(true);
    setFormError(null);
    try {
      const response = await sendPasswordResetCode({ username });
      if (response.phoneMasked !== null) {
        setPhoneMasked(response.phoneMasked);
        setCountdown(RESEND_SECONDS);
      } else {
        setPhoneMasked(null);
        setNoPhone(true);
        setCountdown(0);
        setStep("username");
      }
    } catch (error) {
      // 发码的错误落提示条，第二步已填的输入不清
      setFormError(toResetFormError(error));
    } finally {
      setResending(false);
    }
  };

  // 第二步：提交验证码和新密码。确认密码只在前端比对，不发给接口（照注册表单）
  const { pending, submit: submitReset } = useFormSubmit<ResetFormValues>({
    onSubmit: async (values) => {
      setFormError(null);
      await resetPassword({
        username,
        code: values.code,
        newPassword: values.newPassword,
      });
      // 停掉还没走完的倒计时，别让 interval 在完成视图里空转到 0
      setCountdown(0);
      setStep("done");
    },
    onError: (error) => setFormError(toResetFormError(error)),
  });

  if (step === "done") {
    return (
      <>
        <Alert
          type="success"
          showIcon
          title="密码已重置，请用新密码登录"
          className={styles.hint}
        />
        <Link href="/login">去登录</Link>
      </>
    );
  }

  if (step === "reset" && phoneMasked !== null) {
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
        <Typography.Text>{`验证码将发送到 ${phoneMasked}`}</Typography.Text>
        {/* 两步的条件渲染在同一位置都有 Form：不加重挂的 key，React 会把
            第一步的 Form 原样复用给第二步，`form` 换实例不被承认，字段还
            挂在旧实例的 store 上，确认密码的比对读不到新密码的值 */}
        <Form<ResetFormValues>
          key="reset"
          form={resetForm}
          layout="vertical"
          onFinish={submitReset}
        >
          <Form.Item>
            <Button
              htmlType="button"
              loading={resending}
              disabled={resending || counting}
              onClick={() => void resend()}
            >
              {counting ? `${countdown}秒后可重新发送` : "发送验证码"}
            </Button>
          </Form.Item>
          <Form.Item
            name="code"
            label="验证码"
            rules={[
              { required: true, whitespace: true, message: "请输入验证码" },
              {
                // 和服务端同一句文案；服务端对去空白的值校验（请求对象先
                // trim），这里用 transform 对去空白的值校验，提交的正文
                // 仍是用户输入的原样
                pattern: CODE_PATTERN,
                transform: (value?: string) => value?.trim(),
                message: "请输入 6 位数字的验证码",
              },
            ]}
          >
            <Input
              autoComplete="one-time-code"
              inputMode="numeric"
              maxLength={6}
            />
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
                  !value || value === resetForm.getFieldValue("newPassword")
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
            提交
          </Button>
        </Form>
      </>
    );
  }

  // 第一步（也是 phoneMasked 为空时的停留处）
  return (
    <>
      {noPhone && (
        <Alert
          type="info"
          showIcon
          title="这个账号没有绑定手机号，请联系产品负责人重置"
          className={styles.hint}
        />
      )}
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      {/* 同上：换一步就换一个 Form，加重挂的 key（见第二步 Form 的注释） */}
      <Form<UsernameFormValues>
        key="username"
        form={usernameForm}
        layout="vertical"
        onFinish={submitUsername}
      >
        <Form.Item
          name="username"
          label="用户名"
          rules={[{ required: true, message: "请输入用户名" }]}
        >
          <Input autoComplete="username" />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={sending}
          disabled={sending}
          block
        >
          提交
        </Button>
      </Form>
    </>
  );
}
