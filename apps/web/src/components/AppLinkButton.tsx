"use client";

import { Button, type ButtonProps } from "antd";
import { useRouter } from "next/navigation";

type AppLinkButtonProps = Omit<ButtonProps, "href"> & {
  /** 站内的目标地址（交给客户端导航）。 */
  href: string;
};

/**
 * 站内的链接按钮（F-002 遗留第 11 条）：样子是 antd 的 `Button`（`href` 传
 * 给它渲染成原生的 `<a class="ant-btn …">`——antd 6.7.5 的 `Button` 带 `href`
 * 时就是锚点），行为像 `next/link`——普通的左键点击走客户端导航、不整页
 * 刷新，替换掉“`<Link>` 里包 `<Button>`”（渲染成 `<a>` 里包 `<button>`，
 * 两个可交互元素嵌套）的旧写法。
 *
 * 带修饰键的点击（Ctrl、Meta、Shift、Alt）、非左键（中键）和 `target="_blank"`
 * 不拦，交给浏览器自己处理（开新标签页）；`disabled` 时不导航（antd 已把
 * `href` 摘掉、加 `aria-disabled`）。鼠标移入时预取目标页，保留 `next/link`
 * 的预取习惯。
 */
export function AppLinkButton({
  href,
  onClick,
  onMouseEnter,
  ...buttonProps
}: AppLinkButtonProps) {
  const router = useRouter();
  return (
    <Button
      {...buttonProps}
      href={href}
      onClick={(event) => {
        onClick?.(event);
        if (event.defaultPrevented || buttonProps.disabled) {
          return;
        }
        const native =
          event.ctrlKey ||
          event.metaKey ||
          event.shiftKey ||
          event.altKey ||
          event.button !== 0 ||
          buttonProps.target !== undefined;
        if (!native) {
          event.preventDefault();
          router.push(href);
        }
      }}
      onMouseEnter={(event) => {
        onMouseEnter?.(event);
        router.prefetch(href);
      }}
    />
  );
}
