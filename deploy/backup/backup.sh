#!/bin/sh
# 备份数据库（部署架构 7 章）。
#
# 以容器的方式常驻：启动时，如果最近一次备份已经是一天以前的，先备份一次；之后每 24 小时备份一次。
# 每次部署都会重启这个容器，所以每次部署时都会检查一遍，不会因为部署频繁而一直不备份。
#
# 手动备份一次：docker compose run --rm backup backup
set -eu

BACKUP_DIR="${BACKUP_DIR:-/backups}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-7}"
INTERVAL_SECONDS="${BACKUP_INTERVAL_SECONDS:-86400}"

backup() {
  mkdir -p "${BACKUP_DIR}"
  file="${BACKUP_DIR}/familyfinance-$(date +%Y%m%d-%H%M%S).dump"

  echo "开始备份：${file}"
  # 自定义格式：压缩，恢复时可以只选一部分表。
  # 先写成 .part，成功之后才改成正式的文件名，免得失败的备份看起来像好的
  pg_dump --host=postgres --username="${POSTGRES_USER}" --dbname="${POSTGRES_DB}" \
    --format=custom --file="${file}.part"
  mv "${file}.part" "${file}"

  # 读一遍备份的目录，确认文件是好的
  pg_restore --list "${file}" > /dev/null

  # 保留最近 N 天：-mtime +6 删掉 7 天及更早的文件
  find "${BACKUP_DIR}" -name 'familyfinance-*.dump' -mtime "+$((RETENTION_DAYS - 1))" -delete
  # 备份中途被打断时留下的临时文件
  find "${BACKUP_DIR}" -name 'familyfinance-*.dump.part' -mtime +1 -delete

  echo "备份完成：$(du -h "${file}" | cut -f1)，保留 ${RETENTION_DAYS} 天"
}

if [ "${1:-}" = "backup" ]; then
  backup
  exit 0
fi

if [ "${1:-}" = "restore" ]; then
  # 恢复到一个空的库：docker compose run --rm backup restore <备份文件>
  # 步骤和注意事项见 deploy/README.md
  pg_restore --host=postgres --username="${POSTGRES_USER}" --dbname="${POSTGRES_DB}" \
    --clean --if-exists --no-owner "${2:?要指定备份文件，例如 /backups/familyfinance-20261225-031500.dump}"
  exit 0
fi

# 这个脚本是容器里的 1 号进程：收到停止信号时自己退出，不然会被强制终止
trap 'exit 0' TERM INT

while true; do
  newest="$(ls -1t "${BACKUP_DIR}"/familyfinance-*.dump 2>/dev/null | head -n 1 || true)"
  if [ -z "${newest}" ]; then
    due=1
  else
    age=$(( $(date +%s) - $(stat -c %Y "${newest}") ))
    due=0
    [ "${age}" -ge "${INTERVAL_SECONDS}" ] && due=1
  fi

  if [ "${due}" = 1 ]; then
    backup || echo "备份失败。查看上面的原因，下一轮会再试"
  else
    echo "最近一次备份是 $(date -d "@$(stat -c %Y "${newest}")" '+%Y-%m-%d %H:%M:%S')，还不到下一轮"
  fi

  # 在后台睡眠、在这里等待：等待能被停止信号打断，前台睡眠不能
  sleep "${INTERVAL_SECONDS}" &
  wait $!
done
