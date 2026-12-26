import type { ReactNode } from "react";
import { PublicLayout } from "@/components/PublicLayout";

/** 公开页面的外壳（设计 4.2）：居中的卡片，不带导航，页脚是接口服务的状态。 */
export default function PublicRouteLayout({
  children,
}: {
  children: ReactNode;
}) {
  return <PublicLayout>{children}</PublicLayout>;
}
