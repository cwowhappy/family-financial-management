"use client";

import { Alert, Button, Form, Input, Flex } from "antd";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { safeNextPath } from "@/lib/routing";
import { login } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（设计 4.4）。 */
const FIELDS = ["username", "password"] as const;

/** 登录表单（设计 4.3）：成功后回到 `next` 指的站内页面，页面上方显示接口返回的说明。 */
export function LoginForm({ next }: { next: string }) {
  const router = useRouter();
  const [form] = Form.useForm();
  const [pending, setPending] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const submit = async (values: { username: string; password: string }) => {
    setPending(true);
    setFormError(null);
    try {
      const user = await login(values);
      if (user.mustChangePassword) {
        // 必须先改密码的用户直接去改密码页（E2E-05 发现）：先去首页再靠布局
        // 重定向的话，软导航的 307 链路在浏览器里会失败，页面停在不完整的状态
        router.replace(
          `/change-password?next=${encodeURIComponent(safeNextPath(next))}`,
        );
        router.refresh();
        return;
      }
      // 只接受站内的相对路径，别的东西都回退到首页（设计 4.3）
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
          name="username"
          label="用户名"
          rules={[{ required: true, message: "请输入用户名" }]}
        >
          <Input autoComplete="username" />
        </Form.Item>
        <Form.Item
          name="password"
          label="密码"
          rules={[{ required: true, message: "请输入密码" }]}
        >
          <Input.Password autoComplete="current-password" />
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
          block
        >
          登录
        </Button>
        <Flex justify="space-between" style={{ marginTop: 16 }}>
          <Link href="/forgot-password">忘记密码</Link>
          {/* 注册页也认 next（设计 4.7）：没注册的被邀请人注册之后还要回到
              加入页，链接带上同一个 next */}
          <Link
            href={
              next ? `/register?next=${encodeURIComponent(next)}` : "/register"
            }
          >
            注册
          </Link>
        </Flex>
      </Form>
    </>
  );
}
