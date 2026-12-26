import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import prettier from "eslint-config-prettier";

// ESLint 只管代码的质量，格式交给 Prettier（代码规范 4.7）。最后一条关掉和 Prettier 冲突的规则。
const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  prettier,
  // 前端的生产构建不输出控制台的日志（安全设计第 7 章第 5 条）；
  // 不使用浏览器的本地存储，数据一律放在服务端（安全与隐私规范第 5 章第 5 条）
  {
    files: ["src/**/*.{ts,tsx}"],
    rules: {
      "no-console": "error",
      "no-restricted-globals": [
        "error",
        {
          name: "localStorage",
          message:
            "不把数据存进浏览器（安全与隐私规范第 5 章第 5 条），数据一律放在服务端。",
        },
        {
          name: "sessionStorage",
          message:
            "不把数据存进浏览器（安全与隐私规范第 5 章第 5 条），数据一律放在服务端。",
        },
        {
          name: "indexedDB",
          message:
            "不把数据存进浏览器（安全与隐私规范第 5 章第 5 条），数据一律放在服务端。",
        },
      ],
      "no-restricted-properties": [
        "error",
        ...["window", "globalThis"].flatMap((object) =>
          ["localStorage", "sessionStorage", "indexedDB"].map((property) => ({
            object,
            property,
            message:
              "不把数据存进浏览器（安全与隐私规范第 5 章第 5 条），数据一律放在服务端。",
          })),
        ),
      ],
      // 拦从 window / globalThis 解构出存储对象的写法（const { localStorage } = window）；
      // 只匹配存储的键名，其它的解构（如 location）不属于这条规则的意图
      "no-restricted-syntax": [
        "error",
        {
          selector:
            "VariableDeclarator[init.name=/^(window|globalThis)$/] > ObjectPattern > Property[key.name=/^(localStorage|sessionStorage|indexedDB)$/]",
          message:
            "不把数据存进浏览器（安全与隐私规范第 5 章第 5 条）：不要从 window 或 globalThis 解构 localStorage、sessionStorage、indexedDB，数据一律放在服务端。",
        },
      ],
    },
  },
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // 生成的接口类型，保持工具的输出原样
    "src/lib/api/types.gen.ts",
  ]),
]);

export default eslintConfig;
