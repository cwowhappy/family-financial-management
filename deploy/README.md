# 部署

日常操作的步骤：本机的开发环境、测试环境的初始化、更新、回滚、备份与恢复、看日志。设计见[部署架构](../docs/technical/部署架构.md)，测试的要求见[测试规范](../standards/测试规范.md)第 5 章。

## 1. 这个目录里有什么

| 文件 | 用途 |
|---|---|
| [compose.yaml](compose.yaml) | 测试环境的编排：Caddy、前端、接口服务、PostgreSQL、备份 |
| [compose.dev.yaml](compose.dev.yaml) | 开发环境的编排：只起 PostgreSQL |
| [caddy/Caddyfile](caddy/Caddyfile) | 反向代理的配置 |
| [backup/backup.sh](backup/backup.sh) | 备份的脚本，在备份的容器里运行 |
| [deploy.sh](deploy.sh) | 在服务器上更新测试环境 |
| [.env.example](.env.example) | 配置的样例。真正的 `.env` 不进仓库 |

## 2. 开发环境

前端和接口服务直接在本机运行，只有 PostgreSQL 放在容器里（部署架构 1 章）。

**前置条件**：Docker 和 Compose；Node.js 26、pnpm 11；Java 21（Gradle 由包装器自己下载，不用单独安装）。

### 2.1 启动

1. 启动数据库。监听本机的 `127.0.0.1:5433`，库名、账号、密码默认都是 `familyfinance`，和接口服务的默认配置一致。

   ```sh
   docker compose -f deploy/compose.dev.yaml up -d
   ```

2. 启动接口服务，监听 8080。

   ```sh
   cd services/api && ./gradlew bootRun
   ```

3. 启动前端，监听 3000。同源的 `/api/v1` 会转给接口服务。

   ```sh
   cd apps/web && pnpm install --frozen-lockfile && pnpm dev
   ```

4. 打开 [http://localhost:3000](http://localhost:3000)，未登录会转到登录页，登录页的页脚显示“接口服务：正常”。

要换端口或密码，在启动数据库时用环境变量覆盖：`POSTGRES_PORT`、`POSTGRES_DB`、`POSTGRES_USER`、`POSTGRES_PASSWORD`。接口服务这边对应的是 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`，见[接口服务的说明](../services/api/README.md)。

### 2.2 停止

```sh
docker compose -f deploy/compose.dev.yaml down        # 停止，数据保留
docker compose -f deploy/compose.dev.yaml down -v     # 停止，并删除数据
```

### 2.3 跑测试时 Docker 的地址

接口服务的测试用 Testcontainers 起临时的 PostgreSQL，要能找到 Docker。多数环境不用配置。macOS 上用 colima 时，Testcontainers 不认 `docker context`，跑测试前要指明地址：

```sh
export DOCKER_HOST=unix:///$HOME/.colima/default/docker.sock
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

`pnpm audit` 用的是 npm 的审计接口。本机的 pnpm 如果配的是国内镜像，这个接口不存在，要指定官方的源：`pnpm audit --registry=https://registry.npmjs.org`。

### 2.4 在本机跑整套环境

想在本机验证和测试环境一样的整套服务（持续集成里做的就是这件事）：

1. 构建两个镜像：`docker build -t ffm-api:local -f services/api/Dockerfile services/api`，前端同理（`ffm-web:local`，`-f apps/web/Dockerfile apps/web`）。
   接口服务的镜像第一次构建要在容器里下载 Gradle 和全部的依赖，网络慢时可能要一个小时；之后再构建会复用缓存，只要几分钟。日常开发不需要构建镜像，直接从源码运行。
2. 把 [.env.example](.env.example) 复制成 `deploy/.env.local`，填上本机测试用的值：`IMAGE_TAG=local`、`WEB_IMAGE=ffm-web`、`API_IMAGE=ffm-api`，密码随便填一个 20 位以上的，端口用 `HTTP_PORT=8088`，`BACKUP_DIR` 填一个本机的目录。再填上 `REGISTRATION_INVITE_CODE`（本机随便填一个值）：缺了它编排起接口服务的容器时会报“请在 .env 里设置 REGISTRATION_INVITE_CODE”。再设 `APP_EXCHANGE_PROVIDER=fixed`（F-005 的汇率数据源，不设的话整套环境打真实的 Frankfurter 服务，和“自动化的测试不访问真实的外部服务”的口径对不上，见[测试规范](../standards/测试规范.md)第 3 章）。F-006 起还要三样：`APP_SMS_PROVIDER=fixed`、`APP_WECHAT_PROVIDER=fixed`（与缺省同值，写显式是为了和测试服务器的显式真实值对照）；`FIELD_ENCRYPTION_KEY=Y2ktb25seS1maWVsZC1rZXktMDAwMDAwMDAwMDAwMDA=`——这是公开的假值（解码是 `ci-only-field-key-00000000000000`，32 字节），性质同邀请码的假值，只让服务起得来，真实环境必须换成真实密钥；`FIELD_ENCRYPTION_KEY_VERSION=1`。`deploy/.env.local` 不进仓库。
3. `docker compose --env-file deploy/.env.local -f deploy/compose.yaml up -d --wait`
4. 端到端测试：`cd apps/web && E2E_BASE_URL=http://127.0.0.1:8088 pnpm exec playwright test`
5. 用完停掉：`docker compose --env-file deploy/.env.local -f deploy/compose.yaml down -v`

## 3. 测试环境

一台阿里云服务器上的五个容器：Caddy、前端、接口服务、PostgreSQL、备份（部署架构 3 章）。服务器上的布局：

```text
/opt/family-financial-management/
├── .env            配置，权限 600，不进仓库
├── deploy/         本目录的内容，由部署流程同步过去
└── backups/        数据库的备份。在 deploy/ 的外面，同步文件时不受影响
```

下面的命令里，`docker compose` 都带着 `--env-file /opt/family-financial-management/.env -f /opt/family-financial-management/deploy/compose.yaml` 这两个参数，简写成 `docker compose …`。

### 3.1 服务器

在环境阶段向产品负责人确认之后登记。

| 项目 | 内容 |
|---|---|
| 地域 | 环境阶段登记 |
| 操作系统 | 环境阶段登记 |
| CPU 架构 | 环境阶段登记。决定镜像按哪种架构构建（GitHub 变量 `DEPLOY_PLATFORM`） |
| 配置（CPU、内存、磁盘） | 环境阶段登记 |
| 域名 | 环境阶段登记。是否已经备案，决定现在用 IP 访问还是直接上域名和 HTTPS |

仓库是公开的，所以公网的地址和 SSH 的端口不登记在这里，只放在 GitHub Secrets 里（见 3.4）。

### 3.2 初始化（一次性）

1. **安全组**：只开 80 和 443。22 端口只对固定的地址开放。
2. **SSH**：只用密钥登录，禁止密码登录。
3. **安装 Docker Engine 和 Compose 的插件**。以 Ubuntu 24.04 为例：

   ```sh
   curl -fsSL https://get.docker.com | sh
   sudo usermod -aG docker "$USER"      # 重新登录后生效
   docker compose version
   ```

4. **建立目录，把本目录（`deploy/`）复制过去**。在自己的电脑上执行：

   ```sh
   ssh <用户>@<服务器> 'sudo mkdir -p /opt/family-financial-management && sudo chown $USER: /opt/family-financial-management'
   rsync -a deploy/ <用户>@<服务器>:/opt/family-financial-management/deploy/
   ```

5. **写配置**。在服务器上生成数据库的密码和注册的邀请码，填进去：

   ```sh
   cd /opt/family-financial-management
   cp deploy/.env.example .env && chmod 600 .env
   openssl rand -base64 24     # 填到 POSTGRES_PASSWORD
   openssl rand -base64 18     # 填到 REGISTRATION_INVITE_CODE
   vi .env
   ```

   `REGISTRATION_INVITE_CODE` 不配的话接口服务起不来。邀请码是注册用的，只给要注册的家人，不要发到公开的地方。F-006 起的几个键也在 `.env` 里：`APP_SMS_PROVIDER=aliyun`、`APP_WECHAT_PROVIDER=wechat`（真实网关，测试服务器显式设）、`ALIYUN_SMS_ACCESS_KEY_ID`、`ALIYUN_SMS_ACCESS_KEY_SECRET`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`（真实密钥由产品负责人自己配，不进仓库）、`FIELD_ENCRYPTION_KEY`（Base64 的 32 字节，`test` 配置下没有它接口服务起不来）、`FIELD_ENCRYPTION_KEY_VERSION=1`。

6. **让服务器能拉取镜像**。镜像在 GitHub Container Registry 里，默认是私有的，二选一：
   - 在 GitHub 上把两个镜像的仓库设成 Public（镜像的页面 → Package settings → Change visibility）。仓库是公开的，镜像里只有编译后的代码，没有密钥。
   - 或者在服务器上登录一次：`docker login ghcr.io`，用户名是 GitHub 的账号，密码是一个只有 `read:packages` 权限的令牌。
7. **配好 GitHub**（见 3.4），打开部署的开关，合并进 `main` 之后会自动完成第一次部署。也可以手动部署一次：从持续部署的运行记录里找到镜像的标签，`IMAGE_TAG=sha-8f3a2c1 /opt/family-financial-management/deploy/deploy.sh`。
8. **验证**：`curl http://<公网 IP>/api/v1/health` 返回 `{"status":"ok",…}`；浏览器打开 `http://<公网 IP>/` 会转到登录页，登录页的页脚显示接口服务的状态。

### 3.3 更新

- **自动**：合并进 `main` → 持续集成 → 构建并推送两个镜像（标签是提交的短哈希）→ 登录服务器执行 [deploy.sh](deploy.sh) → 从外部验证健康检查的接口和首页。任何一步失败，这次部署就标记为失败。
- **手动**：`IMAGE_TAG=sha-8f3a2c1 /opt/family-financial-management/deploy/deploy.sh`。不传 `IMAGE_TAG` 时用 `.env` 里的版本，用来在改了编排或反向代理的配置之后重新应用。

[deploy.sh](deploy.sh) 做的事：先拉取镜像，拉取成功才改 `.env` 里的 `IMAGE_TAG`，然后 `docker compose up -d --wait` 等健康检查通过，最后让 Caddy 重新加载配置。拉取失败时旧版本继续运行，`.env` 也不改。

### 3.4 GitHub 上的配置

仓库的 Settings → Secrets and variables → Actions。

| 类别 | 名称 | 内容 |
|---|---|---|
| Secret | `DEPLOY_HOST` | 服务器的公网 IP |
| Secret | `DEPLOY_USER` | 登录服务器的用户名，要能执行 `docker` |
| Secret | `DEPLOY_PORT` | SSH 的端口 |
| Secret | `DEPLOY_SSH_KEY` | 部署专用的 SSH 私钥。公钥放在服务器的 `~/.ssh/authorized_keys` 里 |
| Secret（可选） | `DEPLOY_KNOWN_HOSTS` | 服务器的公钥指纹，`ssh-keyscan -p <端口> <IP>` 的输出。配了之后只连接这一台服务器 |
| Variable | `DEPLOY_TEST_ENABLED` | `true` 时打开自动部署。凭据配好之前不要建它 |
| Variable（可选） | `DEPLOY_PLATFORM` | 服务器的架构，默认 `linux/amd64`；ARM 的服务器填 `linux/arm64` |
| Variable（可选） | `TEST_SITE_URL` | 从外部验证用的地址，默认 `http://<DEPLOY_HOST>`。启用域名之后填 `https://<域名>` |

私钥在本机生成：`ssh-keygen -t ed25519 -f ffm-deploy -C "github-actions-deploy"`。私钥的内容整个贴进 `DEPLOY_SSH_KEY`，`ffm-deploy.pub` 的内容追加到服务器的 `~/.ssh/authorized_keys`。

另外两处仓库设置：`main` 分支的保护规则（持续集成通过才能合并，只用 squash merge）见[分支与提交](../standards/分支与提交.md)；开启 Dependabot 的提醒见[安全与隐私规范](../standards/安全与隐私规范.md)。

### 3.5 状态和日志

```sh
docker compose … ps                      # 各个容器的状态和健康检查
docker compose … logs -f --tail 200 api  # 接口服务的日志。服务名可以换成 web、caddy、postgres、backup
docker compose … exec api curl -s http://127.0.0.1:8080/actuator/health   # 不带详情的健康状况
```

健康检查的地址只在容器网络里能访问，见部署架构 6 章。单文件的日志最大 20 MB，保留 5 个。

### 3.6 回滚

数据库的迁移是向前兼容的，回滚应用不用回滚数据。

1. 找到上一个版本的标签（`sha-` 加 7 位的提交哈希）：持续部署的运行记录，或者服务器上的 `docker images`。
2. 在服务器上改 `.env` 里的 `IMAGE_TAG`，再执行部署：

   ```sh
   cd /opt/family-financial-management
   sed -i 's/^IMAGE_TAG=.*/IMAGE_TAG=sha-旧版本/' .env
   ./deploy/deploy.sh
   ```

### 3.7 备份与恢复

**自动**：备份的容器常驻，每 24 小时执行一次 `pg_dump`（自定义格式），存在 `/opt/family-financial-management/backups`，保留 7 天。每次部署重启这个容器时，如果最近一次备份已经超过一天，会先备份一次。每次备份之后会读一遍备份，确认文件是好的。`docker compose … logs backup` 能看到每次的结果。

**手动备份一次**：

```sh
docker compose … run --rm backup backup
```

**恢复**。恢复会覆盖现在的数据，先确认要恢复的是哪一份备份：

```sh
ls -lt /opt/family-financial-management/backups
docker compose … stop web caddy api                        # 1. 停掉会写数据库的服务
docker compose … exec postgres psql -U familyfinance -d postgres \
  -c "DROP DATABASE familyfinance;" -c "CREATE DATABASE familyfinance OWNER familyfinance;"   # 2. 换成一个空的库
docker compose … run --rm backup restore /backups/familyfinance-20261225-031500.dump           # 3. 恢复
docker compose … up -d --wait                              # 4. 启动，等健康检查通过
```

账号和库名默认是 `familyfinance`，改过的话换成 `.env` 里的值。恢复之后接口服务启动时，会把它缺的迁移补上；如果备份比当前运行的版本新，先把应用回滚到对应的版本。

### 3.8 启用 HTTPS

域名备案之后：

1. 域名解析到服务器；安全组确认开了 443。
2. 改服务器上的 `.env`：`SITE_ADDRESS=<域名>`，`HTTPS_ENABLED=on`。
3. `./deploy/deploy.sh`（不传 `IMAGE_TAG`）。Caddy 自动申请证书，把 HTTP 跳转到 HTTPS，并加上 HSTS 的响应头。
4. 在 GitHub 上把 `TEST_SITE_URL` 改成 `https://<域名>`。

### 3.9 资源

[compose.yaml](compose.yaml) 给容器设了内存的上限：接口服务 1.5 GB（堆最多用到其中的 60%）、PostgreSQL 1 GB、前端 512 MB。服务器是 2 核 4 GB 的话够用；要调整就改编排里的 `mem_limit`。

### 3.10 运维命令：重置密码

用户没有绑定手机号、忘记密码时，由产品负责人在服务器上按用户名重置（FS-ACC-01 找回密码第 11 步，做法见 F-001 的决策 07）：

```sh
docker compose … exec -T api java -jar app.jar --spring.main.web-application-type=none \
  --app.command=reset-password --app.command.username=<用户名>
```

- 成功时标准输出恰好两行（冒号是全角的）：`用户名：<用户名>` 和 `临时密码：<16 位明文>`。要取临时密码，取第二行冒号后面的部分。失败时说明在标准错误里，退出码非 0（用户名不存在或格式不合法）。
- 临时密码是一次性的：这个账号被标成“必须先改密码”，用户用临时密码登录后不改密码做不了别的事，改完它就作废；重置时这个用户其它的登录会话全部失效。重置的动作记在审计日志里。
- 把临时密码转告用户时叮嘱两件事：登录后先改密码；不要把密码通过转告它的同一个渠道再发回来。
