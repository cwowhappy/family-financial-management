"use client";

import { Typography } from "antd";

/**
 * 账号安全页的标题（设计 4.1）。单独包成客户端组件：antd 的模块都标了
 * "use client"，服务端组件里 `Typography.Title` 这种属性访问拿到的是
 * undefined，生产模式整页报错（E2E-04 发现）。
 */
export function AccountSettingsHeading() {
  return <Typography.Title level={3}>账号安全</Typography.Title>;
}
