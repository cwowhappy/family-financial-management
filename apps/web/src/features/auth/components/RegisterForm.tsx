"use client";

import { Alert, Button, Form, Input } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { safeNextPath } from "@/lib/routing";
import { register } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.4）。 */
const FIELDS = ["inviteCode", "username", "password", "nickname"] as const;

/** 用户名的规则（FS-ACC-01）：字母开头，3 到 32 个字母、数字或下划线，不区分大小写地唯一。 */
const USERNAME_PATTERN = /^[a-zA-Z][a-zA-Z0-9_]{2,31}$/;

/** 密码的长度按码点数（FS-ACC-01），弱口令和与用户名相同的检查在接口服务里。 */
function passwordLength(value: string): number {
  return [...value].length;
}

/** 注册表单（设计 4.3、4.7）：成功后自动登录，回到 `next` 指的站内页面，缺省进个人账本的首页。 */
export function RegisterForm({ next = "" }: { next?: string }) {
  const router = useRouter();
  const [form] = Form.useForm();
  const [pending, setPending] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const submit = async (values: {
    inviteCode: string;
    username: string;
    password: string;
    nickname?: string;
  }) => {
    setPending(true);
    setFormError(null);
    // 确认密码只在前端比对，不发给接口
    const { inviteCode, username, password, nickname } = values;
    try {
      await register({ inviteCode, username, password, nickname });
      // 只接受站内的相对路径，别的东西都回退到首页（照 LoginForm）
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
          name="inviteCode"
          label="注册邀请码"
          rules={[{ required: true, message: "请输入注册邀请码" }]}
        >
          <Input autoComplete="off" />
        </Form.Item>
        <Form.Item
          name="username"
          label="用户名"
          rules={[
            { required: true, message: "请输入用户名" },
            {
              pattern: USERNAME_PATTERN,
              message:
                "用户名要以字母开头，3 到 32 个字符，只能包含字母、数字和下划线",
            },
          ]}
        >
          <Input autoComplete="username" />
        </Form.Item>
        <Form.Item
          name="password"
          label="密码"
          rules={[
            { required: true, message: "请输入密码" },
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
          dependencies={["password"]}
          rules={[
            { required: true, message: "请再次输入密码" },
            {
              validator: (_rule, value?: string) =>
                !value || value === form.getFieldValue("password")
                  ? Promise.resolve()
                  : Promise.reject(new Error("两次输入的密码不一致")),
            },
          ]}
        >
          <Input.Password autoComplete="new-password" />
        </Form.Item>
        <Form.Item
          name="nickname"
          label="昵称（选填）"
          rules={[
            {
              validator: (_rule, value?: string) =>
                !value || [...value].length <= 20
                  ? Promise.resolve()
                  : Promise.reject(new Error("昵称最多 20 个字符")),
            },
          ]}
        >
          <Input autoComplete="nickname" />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
          block
        >
          注册
        </Button>
      </Form>
    </>
  );
}
