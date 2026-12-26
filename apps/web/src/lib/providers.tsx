"use client";

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App, ConfigProvider } from "antd";
import zhCN from "antd/locale/zh_CN";
import { useState, type ReactNode } from "react";
import { antdComponentConfig, antdTheme } from "./antd-theme";

/**
 * 根布局下的客户端提供者（设计 4.5）：
 * TanStack Query 按请求实时取数，不重试、不持久化；Ant Design 的主题和
 * 中文语言包都在 ConfigProvider 上（locale 不配默认是英文，组件的内置
 * 文案会冒英文）。antd 的 App 让组件用 `App.useApp()` 弹 message 一类
 * 的提示（官方推荐，不用静态方法）。
 */
export function Providers({ children }: { children: ReactNode }) {
  const [queryClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: {
            retry: false,
            refetchOnWindowFocus: false,
            staleTime: 0,
            gcTime: 0,
          },
        },
      }),
  );

  return (
    <QueryClientProvider client={queryClient}>
      <ConfigProvider theme={antdTheme} locale={zhCN} {...antdComponentConfig}>
        <App>{children}</App>
      </ConfigProvider>
    </QueryClientProvider>
  );
}
