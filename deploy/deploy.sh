#!/bin/sh
# 更新测试环境（部署架构 5 章）：拉取镜像 → 启动 → 等健康检查通过。
# 持续部署和手动部署都用这一个脚本，在服务器上执行：
#
#   IMAGE_TAG=sha-8f3a2c1 /opt/family-financial-management/deploy/deploy.sh
#
# IMAGE_TAG 不传时，沿用 .env 里的值。回滚就是把 .env 里的 IMAGE_TAG 改回上一个版本，再执行本脚本。
set -eu

BASE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${BASE_DIR}/.env"

if [ ! -f "${ENV_FILE}" ]; then
  echo "找不到 ${ENV_FILE}。先按 deploy/README.md 完成服务器的初始化" >&2
  exit 1
fi

# shellcheck disable=SC2086
compose="docker compose --env-file ${ENV_FILE} -f ${BASE_DIR}/deploy/compose.yaml"

# 防止拿 .env.example 里的占位值直接上线
password="$(grep '^POSTGRES_PASSWORD=' "${ENV_FILE}" | head -n 1 | cut -d= -f2-)"
if [ "${#password}" -lt 20 ]; then
  echo "POSTGRES_PASSWORD 太短或还没有填。用 openssl rand -base64 24 生成一个，写进 ${ENV_FILE}" >&2
  exit 1
fi

# 注册的邀请码非空：缺了它接口服务的容器起不来，编排的插值报错没有这一条好懂
invite_code="$(grep '^REGISTRATION_INVITE_CODE=' "${ENV_FILE}" | head -n 1 | cut -d= -f2-)"
if [ -z "${invite_code}" ]; then
  echo "REGISTRATION_INVITE_CODE 还没有填。用 openssl rand -base64 18 生成一个，写进 ${ENV_FILE}" >&2
  exit 1
fi

echo "==> 拉取镜像 ${IMAGE_TAG:-（.env 里的版本）}"
# 先拉取再切换：拉取失败时，旧版本继续运行，.env 也不改。
# 传了 IMAGE_TAG 时，它来自环境变量，优先于 .env 里的值
${compose} pull

if [ -n "${IMAGE_TAG:-}" ]; then
  # 拉取成功，才把标签写回 .env：之后在这台服务器上手动执行 docker compose 时，用的还是同一个版本
  if grep -q '^IMAGE_TAG=' "${ENV_FILE}"; then
    sed -i.bak "s|^IMAGE_TAG=.*|IMAGE_TAG=${IMAGE_TAG}|" "${ENV_FILE}" && rm -f "${ENV_FILE}.bak"
  else
    printf '\nIMAGE_TAG=%s\n' "${IMAGE_TAG}" >> "${ENV_FILE}"
  fi
fi

echo "==> 启动，等健康检查通过（最多 5 分钟）"
${compose} up -d --remove-orphans --wait --wait-timeout 300

echo "==> 让反向代理重新加载配置"
# 只改了 Caddyfile 时容器不会重启，要让 Caddy 重新加载。新配置不合法时它继续用旧的配置，这一步会报错
${compose} exec -T caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile

echo "==> 当前运行的状态"
${compose} ps

echo "更新完成。从外部验证：健康检查的接口和首页，见 deploy/README.md"
