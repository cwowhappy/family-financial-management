"use client";

import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert,
  App,
  Button,
  Empty,
  Flex,
  Popconfirm,
  Spin,
  Tag,
  Typography,
} from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ApiError } from "@/lib/api-client";
import type { SessionResponse } from "@/lib/api/types.gen";
import { fetchSessions, revokeSession } from "../api";
import { FormattedDateTime, formatDateTime } from "../format-time";
import styles from "./SessionList.module.css";

/** 会话列表的缓存键：结束会话成功后用它让列表失效重取（设计 4.4）。 */
const SESSIONS_QUERY_KEY = ["sessions"] as const;

/**
 * 当前登录的会话列表（设计 4.3，验收 15）：用 TanStack Query 取数，每一项
 * 显示登录时间、最近使用、地址和客户端。当前的一项带“当前设备”的标记，
 * 按钮是“退出登录”，点了回到登录页；其它项的按钮是“结束会话”，套
 * Popconfirm 确认。结束成功后提示并让列表失效重取。
 *
 * 列表结构是语义化的 ul/li（任务说明写的 antd List 在 6.7.5 已弃用，会话
 * 只有几项，也用不上虚拟列表）；最外层是 antd 的 Flex：主题的 CSS 变量
 * 定义在 antd 组件根元素上，Module 里的分隔线颜色才取得到值（设计 4.5）。
 */
export function SessionList() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { message } = App.useApp();
  const [revokingId, setRevokingId] = useState<string | null>(null);
  const query = useQuery({
    queryKey: SESSIONS_QUERY_KEY,
    queryFn: fetchSessions,
  });

  const revoke = async (session: SessionResponse) => {
    setRevokingId(session.id);
    try {
      await revokeSession(session.id);
      if (session.isCurrent) {
        // 退出的是当前设备：这一页马上离开，列表不用再刷新。
        // 和登录成功路径一致：replace 之后刷新路由器的状态
        router.replace("/login");
        router.refresh();
        return;
      }
      message.success("会话已结束");
      await queryClient.invalidateQueries({ queryKey: SESSIONS_QUERY_KEY });
    } catch (error) {
      message.error(
        error instanceof ApiError
          ? error.message
          : "结束会话没有成功，请稍后再试",
      );
    } finally {
      setRevokingId(null);
    }
  };

  if (query.isError) {
    return (
      <Alert
        type="error"
        showIcon
        title={
          query.error instanceof ApiError
            ? query.error.message
            : "加载会话列表失败"
        }
      />
    );
  }

  const sessions = query.data?.items ?? [];

  return (
    <Flex vertical>
      {query.isPending ? (
        <Spin />
      ) : sessions.length === 0 ? (
        <Empty description="没有登录会话" />
      ) : (
        <ul className={styles.list}>
          {sessions.map((session) => {
            const revoking = revokingId === session.id;
            return (
              <li key={session.id} className={styles.item}>
                <Flex justify="space-between" align="flex-start" gap={16}>
                  <Flex vertical gap={4}>
                    <Flex align="center" gap={8}>
                      {session.isCurrent && (
                        <Tag color="processing">当前设备</Tag>
                      )}
                      <Typography.Text strong>
                        客户端：{session.userAgent ?? "—"}
                      </Typography.Text>
                    </Flex>
                    <Typography.Text type="secondary">
                      登录时间：
                      <FormattedDateTime
                        iso={session.createdAt}
                        format={formatDateTime}
                      />
                    </Typography.Text>
                    <Typography.Text type="secondary">
                      最近使用：
                      <FormattedDateTime
                        iso={session.lastUsedAt}
                        format={formatDateTime}
                      />
                    </Typography.Text>
                    <Typography.Text type="secondary">
                      地址：{session.ipAddress ?? "—"}
                    </Typography.Text>
                  </Flex>
                  {session.isCurrent ? (
                    <Button
                      danger
                      loading={revoking}
                      disabled={revoking}
                      onClick={() => void revoke(session)}
                    >
                      退出登录
                    </Button>
                  ) : (
                    <Popconfirm
                      title="确定要结束这个会话吗？"
                      onConfirm={() => void revoke(session)}
                    >
                      <Button danger loading={revoking} disabled={revoking}>
                        结束会话
                      </Button>
                    </Popconfirm>
                  )}
                </Flex>
              </li>
            );
          })}
        </ul>
      )}
    </Flex>
  );
}
