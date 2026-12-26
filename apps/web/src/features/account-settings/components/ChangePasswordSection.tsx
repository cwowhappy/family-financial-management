"use client";

import { App } from "antd";
import { ChangePasswordForm } from "./ChangePasswordForm";

/**
 * 设置页里的修改密码（设计 4.3，验收 16）：设置页是服务端组件，成功后的
 * 回调传不进去，所以包成这个客户端组件。表单成功后留在本页（不传 `next`
 * 的跳转用法，见 `ChangePasswordForm`），提示“已修改、其它设备需要重新登录”。
 */
export function ChangePasswordSection() {
  const { message } = App.useApp();
  return (
    <ChangePasswordForm
      next="/settings/account"
      onSuccess={() => {
        // message.success 的返回值（消息关闭的 Promise）不往上交，
        // 表单的成功分支不用等它
        message.success("密码已修改，其它设备需要重新登录");
      }}
    />
  );
}
