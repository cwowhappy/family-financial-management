"use client";

import { App, Button, Flex, Popconfirm, Typography } from "antd";
import { QRCodeSVG } from "qrcode.react";
import { useSyncExternalStore } from "react";
import type { FamilyResponse, InvitationResponse } from "@/lib/api/types.gen";
import { FormattedDateTime } from "@/features/account-settings/format-time";
import { useItemAction } from "@/lib/use-item-action";
import { issueInvitation } from "../api";

/** 生成/重新生成是同一张邀请上的一个动作：`useItemAction` 的 pendingId、错误落位都用这个键。 */
const INVITATION_ACTION_ID = "invitation";

/** 邀请码 4 位一组显示（WEB-U10）：接口给的是 8 位连排，`ABCD-EFGH` 这样折开。 */
export function formatInvitationCode(code: string): string {
  return `${code.slice(0, 4)}-${code.slice(4)}`;
}

const EXPIRY_PARTS = new Intl.DateTimeFormat("en-CA", {
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** 邀请的有效期至（`YYYY-MM-DD HH:mm`），时区取浏览器的设置，不在代码里写死。 */
export function formatInvitationExpiry(isoDateTime: string): string {
  const date = new Date(isoDateTime);
  if (Number.isNaN(date.getTime())) {
    return "—";
  }
  const part = (type: Intl.DateTimeFormatPartTypes): string =>
    EXPIRY_PARTS.formatToParts(date).find((p) => p.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")} ${part("hour")}:${part("minute")}`;
}

/** 本站的源：只在客户端有，服务端渲染时给空串（渲染成相对地址），水合之后换成完整地址。 */
function useOrigin(): string {
  return useSyncExternalStore(
    // 源在一次页面的生命周期里不会变，不需要订阅任何东西
    () => () => {},
    () => window.location.origin,
    () => "",
  );
}

/**
 * 邀请（设计 4.3 的第三块，只有管理员看到，WEB-U10 到 WEB-U13）：没有有效
 * 邀请时是说明文字和“生成邀请”（家庭满 10 人时不能点，旁边写明家庭已满）；
 * 有有效邀请时是邀请码（4 位一组）、复制邀请码、邀请链接、复制链接、二维码
 * （256 像素，扫码打开邀请链接）、有效期至和“重新生成”（先确认，旧邀请随之
 * 失效）。复制走 `navigator.clipboard`，失败（不支持或被拒绝）时提示“请手动
 * 复制”，码和链接仍显示着。生成/重新生成成功后刷新服务端的取数，失败时把
 * 接口的说明显示在按钮旁边。
 */
export function InvitationPanel({
  family,
  invitation,
}: {
  family: FamilyResponse;
  invitation: InvitationResponse | null;
}) {
  const { message } = App.useApp();
  const { pendingId, actionError, run } = useItemAction();
  const origin = useOrigin();

  const familyFull = family.memberCount >= 10;
  const inviteUrl = invitation ? `${origin}/join?code=${invitation.code}` : "";
  const inviteLinkText = invitation ? `/join?code=${invitation.code}` : "";

  const copyText = async (text: string) => {
    try {
      if (!navigator.clipboard?.writeText) {
        throw new Error("浏览器不支持剪贴板");
      }
      await navigator.clipboard.writeText(text);
    } catch {
      // 复制失败（不支持或被拒绝）时码和链接都还在页面上，照着抄就行
      message.error("请手动复制");
    }
  };

  const issue = () => run(INVITATION_ACTION_ID, () => issueInvitation());

  if (!invitation) {
    return (
      <Flex vertical gap={12}>
        <Typography.Text>
          还没有有效的邀请，生成一条给家人加入。
        </Typography.Text>
        <Flex align="center" gap={12}>
          {actionError?.id === INVITATION_ACTION_ID && (
            <Typography.Text type="danger">
              {actionError.message}
            </Typography.Text>
          )}
          <Button
            type="primary"
            loading={pendingId === INVITATION_ACTION_ID}
            disabled={familyFull || pendingId === INVITATION_ACTION_ID}
            onClick={() => void issue()}
          >
            生成邀请
          </Button>
          {familyFull && (
            <Typography.Text type="warning">
              家庭已满，不能再加成员，也就不需要新的邀请
            </Typography.Text>
          )}
        </Flex>
      </Flex>
    );
  }

  return (
    <Flex vertical gap={16}>
      <Flex align="center" gap={12}>
        <Typography.Text strong style={{ fontSize: 20 }}>
          {formatInvitationCode(invitation.code)}
        </Typography.Text>
        <Button onClick={() => void copyText(invitation.code)}>
          复制邀请码
        </Button>
      </Flex>
      <Flex align="center" gap={12}>
        <Typography.Text>{inviteUrl || inviteLinkText}</Typography.Text>
        <Button onClick={() => void copyText(inviteUrl || inviteLinkText)}>
          复制链接
        </Button>
      </Flex>
      {origin !== "" && (
        <Flex align="center" gap={16}>
          <QRCodeSVG value={inviteUrl} size={256} />
          <Typography.Text type="secondary">扫码打开邀请链接</Typography.Text>
        </Flex>
      )}
      <Typography.Text>
        {`有效期至：`}
        <FormattedDateTime
          iso={invitation.expiresAt}
          format={formatInvitationExpiry}
        />
      </Typography.Text>
      <Flex align="center" gap={12}>
        {actionError?.id === INVITATION_ACTION_ID && (
          <Typography.Text type="danger">{actionError.message}</Typography.Text>
        )}
        <Popconfirm
          title="重新生成后，现在的邀请码会失效。确定重新生成吗？"
          okText="确认重新生成"
          cancelText="取消"
          onConfirm={() => void issue()}
        >
          <Button loading={pendingId === INVITATION_ACTION_ID}>重新生成</Button>
        </Popconfirm>
      </Flex>
    </Flex>
  );
}
