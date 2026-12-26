import { defineConfig } from "@hey-api/openapi-ts";

// 从接口服务的契约（Task 14 导出）只生成类型，不生成客户端（设计 4.5）。
// 生成的 src/lib/api/types.gen.ts 纳入版本管理，不格式化、不检查。
export default defineConfig({
  input: "../../services/api/openapi.json",
  // 页面只用类型，不需要入口文件再转发一遍（设计 4.5：产出目录下只有 types.gen.ts）
  output: { path: "src/lib/api", entryFile: false },
  plugins: ["@hey-api/typescript"],
});
