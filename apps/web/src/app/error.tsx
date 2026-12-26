"use client";

import { Alert, Button, Flex, Typography } from "antd";
import { PublicLayout } from "@/components/PublicLayout";

/**
 * 服务端抛出的错误不带原始信息（生产环境被 Next 换成了通用说明），只留
 * Next 自动生成的 `digest`，用户报障时用它到服务端日志里找对应的记录。
 */
function digestOf(error: unknown): string | undefined {
  if (
    error instanceof Error &&
    "digest" in error &&
    typeof error.digest === "string"
  ) {
    return error.digest;
  }
  return undefined;
}

/**
 * 根级的错误页（设计 4.4）：登录后的布局（`(app)/layout.tsx`）每次渲染都有
 * 服务端取数，失败时落到这里，给一句说明和重试的入口。
 *
 * 必须放在 `src/app/` 这一级：React 的错误边界只接住子段抛出的错误，接不住
 * 同一段 `layout.tsx` 抛出的，放进 `(app)/` 里没用（Next 文件的层级规则）。
 * 重试用 Next 16 的 `retry`（内部刷新路由器，重新取服务端的 RSC 数据）：
 * `reset` 只重渲染边界内的缓存内容，取数失败靠它恢复不了。
 *
 * 根布局的提供者（ConfigProvider、antd App）包着错误边界，所以这里能用
 * antd 的组件；外壳用公开页面的居中卡片（和改密码页一样），页脚的接口
 * 服务状态不显示，出错时不值得再发一次请求。
 */
export default function ErrorPage({
  error,
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  const digest = digestOf(error);
  return (
    <PublicLayout showFooter={false}>
      <Flex vertical gap={16}>
        <Alert
          type="error"
          showIcon
          title="页面没有加载出来"
          description="页面渲染时出了错，可能是服务暂时不可用。可以重试，如果一直出现请联系产品负责人。"
        />
        <Button block onClick={retry}>
          重试
        </Button>
        {digest && (
          <Typography.Text type="secondary">错误标识：{digest}</Typography.Text>
        )}
      </Flex>
    </PublicLayout>
  );
}
