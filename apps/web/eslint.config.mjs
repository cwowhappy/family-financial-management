import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import prettier from "eslint-config-prettier";

// ESLint 只管代码的质量，格式交给 Prettier（代码规范 4.7）。最后一条关掉和 Prettier 冲突的规则。
const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  prettier,
  // 前端的生产构建不输出控制台的日志（安全设计第 7 章第 5 条）
  {
    files: ["src/**/*.{ts,tsx}"],
    rules: { "no-console": "error" },
  },
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
  ]),
]);

export default eslintConfig;
