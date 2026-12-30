"use client";

import { Alert } from "antd";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useEffect } from "react";
import styles from "@/components/form.module.css";

/** 微信回调重定向带的 `?wechat=` 三个取值对应的提示（设计 4.2、5.3 节）。 */
const NOTICES: Record<
  string,
  { type: "success" | "error" | "warning"; message: string }
> = {
  bound: { type: "success", message: "微信已绑定" },
  taken: { type: "error", message: "这个微信已被其它账号使用" },
  failed: { type: "warning", message: "没有完成绑定，请重试" },
};

/**
 * 微信授权回到账号安全页时的提示条（设计 4.2、5.3 节）：回调是服务端
 * 处理的重定向，最后回到 `/settings/account?wechat=bound|taken|failed`。
 * 这里读参数显示对应的文案，随后 `router.replace` 把参数从地址里清掉，
 * 刷新不会重复弹。没有参数（正常的进入）什么都不显示。
 */
export function WechatCallbackNotice() {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const wechat = searchParams.get("wechat");
  const notice = wechat === null ? undefined : NOTICES[wechat];

  useEffect(() => {
    if (notice) {
      router.replace(pathname);
    }
  }, [notice, pathname, router]);

  if (!notice) {
    return null;
  }
  return (
    <Alert
      type={notice.type}
      showIcon
      title={notice.message}
      className={styles.hint}
    />
  );
}
