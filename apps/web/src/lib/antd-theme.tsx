import type { ThemeConfig } from "antd";

// 主题 token 集中在这一个文件：调整品牌色、圆角、字体只改这里（设计 4.5）。
// 字体和 src/app/globals.css 的字体栈保持一致。
export const antdTheme: ThemeConfig = {
  token: {
    colorPrimary: "#1677ff",
    borderRadius: 6,
    fontFamily:
      "system-ui, -apple-system, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif",
  },
};

/**
 * 全局的组件级配置，展开在根提供者的 ConfigProvider 上：`autoInsertSpace`
 * 是组件的 prop，不是设计令牌，`theme.components.Button` 收不了（antd 6.7.5
 * 里这个位置只收组件令牌，写在这里不生效），要走 ConfigProvider 的
 * `button` prop。关掉两字按钮中间自动插的空格，单测和生产渲染的 DOM 一致
 * （端到端的按钮选择器是 /登\s*录/ 这样的正则，两种 DOM 都匹配，不受影响）。
 */
export const antdComponentConfig = {
  button: { autoInsertSpace: false },
} as const;
