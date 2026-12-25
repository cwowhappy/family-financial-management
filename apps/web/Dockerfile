# Web 前端的镜像。在容器里完成构建，本机只需要 Docker。
# 分三步：依赖、构建、运行。源码和 node_modules 都不进最终的镜像（安全设计 12 章）。
#
#   docker build -t family-finance-web -f apps/web/Dockerfile apps/web
#
# 构建上下文是 apps/web 目录。

# syntax=docker/dockerfile:1

# ---- 第一步：安装依赖 ----
FROM node:26-alpine AS deps
WORKDIR /app

# Node.js 26 不再自带 corepack，按 package.json 里 packageManager 的版本安装 pnpm
RUN npm install --global pnpm@11.22.0

COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile

# ---- 第二步：构建 ----
FROM node:26-alpine AS build
WORKDIR /app

RUN npm install --global pnpm@11.22.0

COPY --from=deps /app/node_modules ./node_modules
COPY . .

# 容器里接口服务的地址（部署架构 4.1 节）。构建时写进转发的规则里。
ARG API_INTERNAL_URL=http://api:8080
ENV API_INTERNAL_URL=${API_INTERNAL_URL}

ENV NEXT_TELEMETRY_DISABLED=1
RUN pnpm build

# ---- 第三步：运行 ----
FROM node:26-alpine AS runtime
WORKDIR /app

ENV NODE_ENV=production
ENV NEXT_TELEMETRY_DISABLED=1
ENV PORT=3000
# 监听所有的网卡，编排里的其它容器才访问得到
ENV HOSTNAME=0.0.0.0
# 服务端取数用的接口服务地址
ARG API_INTERNAL_URL=http://api:8080
ENV API_INTERNAL_URL=${API_INTERNAL_URL}

# 用专门的普通用户运行，不用 root（安全设计 12 章）
RUN addgroup --system --gid 1001 nodejs \
  && adduser --system --uid 1001 nextjs

# standalone 的产物里已经带了运行需要的那部分 node_modules
COPY --from=build --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build --chown=nextjs:nodejs /app/.next/static ./.next/static

USER nextjs
EXPOSE 3000

CMD ["node", "server.js"]
