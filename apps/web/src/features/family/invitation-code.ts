/**
 * 邀请码的规范化（设计 2.2 的口径，和接口服务一致）：去掉首尾空白、转成
 * 大写、去掉中间的连字符和空格。加粗性的格式核对（8 位、字符集）不在这里
 * 做——表单只提示，不通过的原因由加入页调 `POST /invitations/check` 后展示。
 *
 * 纯函数、不加 `"use client"`：凭邀请码加入的卡片和 Task 15 的加入页（服务端
 * 取数的页面，要读地址里的 `code`）都要用这一个口径，放在客户端组件文件里
 * 服务端拿到的是客户端引用、没法调用。
 */
export function normalizeInvitationCode(raw: string): string {
  return raw.replace(/[\s-]/g, "").toUpperCase();
}
