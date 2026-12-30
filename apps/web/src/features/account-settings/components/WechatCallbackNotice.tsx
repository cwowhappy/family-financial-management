"use client";

import { Alert } from "antd";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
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
 * 挂载时把参数对应的文案记进状态，随后 `router.replace` 把参数从地址里
 * 清掉——文案留在状态里，参数清掉之后提示仍在，看得见也关得掉；刷新
 * 之后地址已无参数，重新挂载不再弹。
 */
export function WechatCallbackNotice() {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  // 参数只读这一次：replace 清掉参数之后提示还要留着，不能跟着参数消失
  const [notice] = useState(() => {
    const wechat = searchParams.get("wechat");
    return wechat === null ? undefined : NOTICES[wechat];
  });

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
      closable
    />
  );
}
