"use client";

import { Alert, Button, Form, Input } from "antd";
import { useState } from "react";
import styles from "@/components/form.module.css";

/**
 * 忘记密码表单（设计 4.3）。F-18 的完整流程要先检查账号有没有绑定手机号，
 * 而绑定在 F-006 才有，所以现在提交后一律提示联系产品负责人重置
 * （需求规格补充说明第 2 条），不调用接口。
 */
export function ForgotPasswordForm() {
  const [form] = Form.useForm();
  const [hint, setHint] = useState<string | null>(null);

  const submit = () => {
    setHint(
      "这个账号还没有绑定手机号，请联系产品负责人（搭建这个系统的人）重置。",
    );
  };

  return (
    <>
      {hint && (
        <Alert type="info" showIcon title={hint} className={styles.hint} />
      )}
      <Form form={form} layout="vertical" onFinish={submit}>
        <Form.Item
          name="username"
          label="用户名"
          rules={[{ required: true, message: "请输入用户名" }]}
        >
          <Input autoComplete="username" />
        </Form.Item>
        <Button type="primary" htmlType="submit" block>
          提交
        </Button>
      </Form>
    </>
  );
}
