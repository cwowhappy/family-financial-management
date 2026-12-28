"use client";

import { Button, Form, Input } from "antd";
import { useRouter } from "next/navigation";

interface JoinByCodeFormValues {
  code: string;
}

/**
 * 邀请码的规范化（设计 2.2 的口径，和接口服务一致）：去掉首尾空白、转成
 * 大写、去掉中间的连字符和空格。加粗性的格式核对（8 位、字符集）不在这里
 * 做——表单只提示，不通过的原因由加入页调 `POST /invitations/check` 后展示。
 */
export function normalizeInvitationCode(raw: string): string {
  return raw.replace(/[\s-]/g, "").toUpperCase();
}

/**
 * 凭邀请码加入的卡片（设计 4.2）：邀请码的输入框（8 位，输入时不区分大小写、
 * 中间可以带连字符——只做提示和规范化，不做硬校验）和“查看邀请”按钮。
 * 没有填时提示、不跳转；填了就规范化后转到加入页，由它去核对邀请。
 */
export function JoinByCodeCard() {
  const router = useRouter();

  return (
    <Form<JoinByCodeFormValues>
      layout="vertical"
      onFinish={(values) => {
        router.push(`/join?code=${normalizeInvitationCode(values.code)}`);
      }}
    >
      <Form.Item
        name="code"
        label="邀请码"
        extra="8 位，不区分大小写，可以带连字符"
        rules={[{ required: true, whitespace: true, message: "请输入邀请码" }]}
      >
        <Input autoComplete="off" />
      </Form.Item>
      <Button type="primary" htmlType="submit">
        查看邀请
      </Button>
    </Form>
  );
}
