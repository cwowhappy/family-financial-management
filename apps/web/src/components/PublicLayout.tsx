import type { ReactNode } from "react";
import { SystemStatus } from "@/features/system-status/components/SystemStatus";
import styles from "./PublicLayout.module.css";

/**
 * 公开页面（登录、注册、忘记密码）和改密码页共用的外壳（设计 4.2）：
 * 居中的卡片，不带导航；页脚是接口服务的状态，用来确认部署成功。
 */
export function PublicLayout({ children }: { children: ReactNode }) {
  return (
    <main className={styles.page}>
      <section className={styles.card}>{children}</section>
      <footer className={styles.footer}>
        <SystemStatus />
      </footer>
    </main>
  );
}
