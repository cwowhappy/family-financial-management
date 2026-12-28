"use client";

import { Button, Form, Input } from "antd";
import { useRouter } from "next/navigation";
import { normalizeInvitationCode } from "../invitation-code";

interface JoinByCodeFormValues {
  code: string;
}

/**
 * 凭邀请码加入的卡片（设计 4.2）：邀请码的输入框（8 位，输入时不区分大小写、
 * 中间可以带连字符——只做提示和规范化，不做硬校验）和“查看邀请”按钮。
 * 没有填时提示、不跳转；填了就规范化后转到加入页，由它去核对邀请。地址里的
 * `code` 过一遍编码：合法的 8 位码不含特殊字符，输入里混进别的字符时查询串
 * 不会被拆坏。
 */
export function JoinByCodeCard() {
  const router = useRouter();

  return (
    <Form<JoinByCodeFormValues>
      layout="vertical"
      onFinish={(values) => {
        router.push(
          `/join?code=${encodeURIComponent(normalizeInvitationCode(values.code))}`,
        );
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
