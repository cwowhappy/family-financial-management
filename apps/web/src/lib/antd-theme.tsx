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
