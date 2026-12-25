import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "家庭财务管理系统",
  description: "以家庭账本为核心，统一管理收支、资产、负债和保险。",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
