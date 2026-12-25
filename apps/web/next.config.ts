import type { NextConfig } from "next";

/** 服务端取数和转发请求用的接口服务地址。本机开发时接口服务跑在 8080（部署架构 4.1 节）。 */
const API_INTERNAL_URL =
  process.env.API_INTERNAL_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  // 产出一个不依赖 node_modules 的独立目录，镜像里只放它（部署架构第 2 章）
  output: "standalone",

  // 这个应用登录后才使用，页面以客户端渲染为主，数据按请求实时取（技术选型记录 T-04）。
  // 所以不用 Cache Components：它会让页面默认预渲染、数据默认缓存。
  cacheComponents: false,
  partialPrefetching: false,

  // 本机开发时没有反向代理，由 Next.js 把同源的 /api/v1 转给接口服务。
  // 测试环境里这件事由 Caddy 做，这里的转发用不到。
  async rewrites() {
    return [
      {
        source: "/api/v1/:path*",
        destination: `${API_INTERNAL_URL}/api/v1/:path*`,
      },
    ];
  },
};

export default nextConfig;
