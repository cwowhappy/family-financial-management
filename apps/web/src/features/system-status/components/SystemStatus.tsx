"use client";

import { useEffect, useState } from "react";
import { fetchHealth, type Health } from "../api";

/** 显示接口服务的状态：页面打开后在浏览器里调用一次健康检查的接口。 */
export function SystemStatus() {
  const [health, setHealth] = useState<Health | null>(null);
  const [unreachable, setUnreachable] = useState(false);

  useEffect(() => {
    let cancelled = false;
    fetchHealth()
      .then((result) => {
        if (!cancelled) {
          setHealth(result);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setUnreachable(true);
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <p>
      {unreachable
        ? "接口服务：连接不上"
        : health
          ? `接口服务：正常（版本 ${health.version}）`
          : "接口服务：检查中"}
    </p>
  );
}
