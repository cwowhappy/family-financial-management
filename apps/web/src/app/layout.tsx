import { AntdRegistry } from "@ant-design/nextjs-registry";
import type { Metadata } from "next";
import { Providers } from "@/lib/providers";
import "./globals.css";

// 页面一律按请求渲染：登录态是每个请求的 Cookie，不预渲染（决策 08）
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "家庭财务管理系统",
  description: "以家庭账本为核心，统一管理收支、资产、负债和保险。",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="zh-CN">
      <body>
        {/* AntdRegistry 让 Ant Design 的首屏样式在服务端注入 */}
        <AntdRegistry>
          <Providers>{children}</Providers>
        </AntdRegistry>
      </body>
    </html>
  );
}
