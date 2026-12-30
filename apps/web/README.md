# Web 前端

家庭财务管理系统的 Web 前端代码库。Next.js 16.5（App Router）、React 19、TypeScript 6.0，Node.js 26 上运行，pnpm 11 管理依赖（[技术选型记录](../../docs/technical/技术选型记录.md)的 T-04、T-05）。

## 定位

Web 端面向家庭的日常使用：记账、资产负债和保险的管理、报表、导入和设置。

产品的规划是移动 App 加 Web 端，手机端负责日常记账和查看，Web 端负责资产管理、批量导入和复杂报表。当前阶段移动端暂不考虑，所以面向用户的功能先由 Web 端提供。其中 App 专属的功能点（App 推送、应用锁等）怎么处理，等产品文档同步时再定，见[问题与澄清记录](../../docs/product/问题与澄清记录.md)的 Q-30。

## 开始开发

前置条件：Node.js 26、pnpm 11（版本固定在 `package.json` 的 `packageManager` 里）；接口服务在本机的 8080 运行，见[接口服务的说明](../../services/api/README.md)。

1. 安装依赖：`cd apps/web && pnpm install --frozen-lockfile`
2. 启动：`pnpm dev`，监听 3000。同源的 `/api/v1` 由 Next.js 转给接口服务，不用自己配反向代理。
3. 打开 [http://localhost:3000](http://localhost:3000)，未登录会转到登录页，登录页的页脚显示“接口服务：正常”。

要改接口服务的地址，把 [.env.example](.env.example) 复制成 `.env.local` 再改 `API_INTERNAL_URL`。`.env.local` 不进仓库。

### 命令

| 命令 | 作用 |
|---|---|
| `pnpm dev` | 本机开发，改了代码自动刷新 |
| `pnpm build`、`pnpm start` | 生产构建，运行 standalone 产物（`start` 脚本把静态资源拷进 `.next/standalone` 再启动它的服务） |
| `pnpm lint` | 代码质量的检查（ESLint） |
| `pnpm format`、`pnpm format:check` | 自动格式化（Prettier）；只检查不修改 |
| `pnpm typecheck` | 类型检查 |
| `pnpm gen:api` | 从接口服务导出的 `services/api/openapi.json` 重新生成类型到 `src/lib/api/types.gen.ts`（接口变了先跑这个） |
| `pnpm gen:api:check` | 重新生成并和仓库里的比对，有差异就失败；持续集成里跑的就是它 |
| `pnpm test`、`pnpm test:watch` | 单元测试（Vitest）；改了代码自动重跑 |
| `pnpm test:e2e` | 端到端测试（Playwright），见下面的“测试” |

提交之前 `format`、`lint`、`typecheck`、`test` 四样都要跑通（[代码规范](../../standards/代码规范.md)的 4.7 节）。格式以 Prettier 的结果为准，文档（Markdown）不在它的范围内。

`pnpm audit` 查依赖的已知漏洞。本机的 pnpm 如果配的是国内镜像，要加 `--registry=https://registry.npmjs.org`，见[部署](../../deploy/README.md)的 2.3 节。

## 代码结构

```text
apps/web/
├── src/
│   ├── app/                        路由：页面的入口和布局，尽量薄
│   │   └── error.tsx               根级的错误页：取数失败时显示重试的入口
│   ├── features/                   业务功能，每个功能一个目录
│   │   ├── auth/                   登录、注册、忘记密码的表单
│   │   ├── account-settings/       账号安全：手机号和微信的绑定、修改密码、会话列表（format-time.tsx 是时间在客户端水合后格式化的钩子 `useFormattedDateTime` 与元素形态）
│   │   ├── ledger/                 账本概览、账本切换、账本设置（启用的币种）、首页的账户总览
│   │   ├── accounts/               资金账户：合计、列表、添加和编辑的表单
│   │   ├── categories/             分类与标签的管理页，新增、编辑、合并分类的页面
│   │   ├── currency/               币种清单与汇率的取数封装（缓存、小数位的查找）
│   │   ├── tags/                   标签的管理
│   │   ├── transactions/           流水：带筛选的列表、详情、记一笔、转账（带幂等键）；家庭账本里带成员
│   │   ├── family/                 家庭：创建和编辑家庭、成员、邀请（含二维码）、成员档案、退出与解散，加入页的表单
│   │   ├── app-shell/              登录后的页头、导航、用户菜单、账本的切换器和回退的提示
│   │   └── system-status/          登录页页脚的接口服务状态
│   ├── components/                 多个功能共用的组件（按需新建）：站内跳转的链接按钮 `AppLinkButton`
│   ├── lib/                        基础设施：接口的客户端、公共的工具函数
│   │   ├── api-client.ts           浏览器里的请求都从这里走
│   │   ├── server-request.ts       服务端渲染时取数用，带上用户的 Cookie
│   │   ├── providers.tsx           全局的提供者：主题、语言包
│   │   ├── antd-theme.tsx          Ant Design 的主题 token，集中调整
│   │   ├── auth.ts                 页面的登录保护（只在服务端用）
│   │   ├── routing.ts              站内跳转地址（`?next=`）的校验
│   │   ├── api-errors.ts           接口的错误到表单字段的映射
│   │   ├── api-form-error.ts       把接口的错误落回 antd 的表单
│   │   ├── amount-rules.ts         金额的格式和校验，各表单共用一份
│   │   ├── format-amount.ts        金额的显示格式（千分位，小数位按币种，外币带币种代码）
│   │   ├── ledger-date.ts          账本时区（Asia/Shanghai）的“今天”
│   │   ├── query-params.ts         地址栏参数的读法（只该有一个值的取第一个，可重复的全收）
│   │   ├── use-form-submit.ts      表单提交的骨架：提交中不再提交，成功失败都复位
│   │   ├── use-item-action.ts      列表上单项动作的失败状态
│   │   ├── test-utils.ts           测试用的公共辅助：等宏任务的 `flushMacrotask`（只在测试里用）
│   │   └── api/types.gen.ts        从 OpenAPI 生成的类型（纳入版本管理，不手改）
│   └── proxy.ts                    内容安全策略：每个请求生成 nonce
├── e2e/                            端到端测试：登录、冒烟、记第一笔账、日常记账、转账、分类与流水查找、家庭与成员、多币种、账号安全的用例和公共的辅助
├── Dockerfile                      镜像的构建，见[部署](../../deploy/README.md)
├── next.config.ts
├── eslint.config.mjs
├── vitest.config.mts
└── playwright.config.ts
```

### 约定

详细的见[代码规范](../../standards/代码规范.md)第 4 章。最容易用错的几条：

- 一个功能的代码放在它自己的目录里；`app/` 里的文件只负责路由，页面内容写在功能的组件里。
- 默认是服务端组件。需要状态、事件或者浏览器的接口时才写 `'use client'`，并尽量放在组件树的叶子节点上。
- 页面里不直接写 `fetch`，一律走 `src/lib/api-client.ts`：同源的 `/api/v1`、Cookie、超时、错误的转换都在那里。接口返回的错误会转换成 `ApiError`，它的 `message` 可以直接展示给用户。
- 服务端渲染时要取数，用 `src/lib/server-request.ts`：它走容器网络里的内部地址，并带上用户的 Cookie。
- 金额在接口里是字符串，原样接收，不用浮点数；输入用文本框加共用的校验规则（`src/lib/amount-rules.ts` 的 `amountRulesForDecimals` 工厂：整数最多 15 位、小数最多币种规定的位数、要大于 0——可以为负的期初余额不带最后一条），显示用 `src/lib/format-amount.ts`（`formatAmount` 按币种的小数位显示，`formatWithCurrency` 外币在金额后面带币种代码）。业务日期的“今天”按账本的时区（Asia/Shanghai）算（`src/lib/ledger-date.ts`），不用浏览器本机的日期。
- 读地址栏的参数统一用 `src/lib/query-params.ts`（只该有一个值的取第一个、可重复的全收），不各写一份。
- 不写 `console`：生产构建不输出控制台的日志，ESLint 会拦下（[安全设计](../../docs/technical/安全设计.md)第 7 章）。

### 组件库、表单和数据请求

- 组件库是 Ant Design 6：根布局用 `<AntdRegistry>` 包住内容，首屏的样式才会在服务端注入；主题（颜色、圆角、字体）和中文语言包集中在 `src/lib/providers.tsx` 的 `ConfigProvider` 上，布局性的自定义样式用 CSS Modules。
- 表单用 antd 的 `Form`，校验规则和规格里“输入字段”的一致；服务端返回的字段级错误（`details` 里的 `field`）落到对应的输入框上，没有对应字段的显示在表单上方。
- 服务端状态的缓存和失效交给 TanStack Query：默认不重试、不在窗口获得焦点时重取，数据按请求实时取；改数成功后让相关的查询失效重取（例如结束会话后刷新列表）。服务端组件取数仍走 `server-request.ts`，不经过它。
- 接口的类型不手写：`pnpm gen:api` 从 `services/api/openapi.json` 生成到 `src/lib/api/types.gen.ts`，页面里直接用生成的类型。

### 渲染方式

这是登录后使用的应用，页面以客户端渲染为主，数据按请求实时取（技术选型记录 T-04）。所以 `next.config.ts` 里关闭了 Next.js 16 默认开启的 Cache Components：它会让页面默认预渲染、取数默认缓存，对财务数据不合适。

## 测试

**单元测试**用 Vitest 和 Testing Library。测试文件和被测的文件在同一个目录，名字加 `.test`。接口的调用一律用替身，不访问真实的接口服务。测试按目录和被测代码对应（每行举代表性的例子，不逐个列）：

| 目录 | 测什么 |
|---|---|
| `src/lib/` | 基础设施：请求的地址、Cookie、超时和失败的转换（`api-client.test.ts`），服务端取数（`server-request.test.ts`），站内跳转的校验（`routing.test.ts`），登录态（`auth.test.ts`），ESLint 的护栏（`eslint-rules.test.ts`），逐请求的 CSP（`src/proxy.test.ts`） |
| `src/features/<功能>/components/` | 各功能的组件，按用户能看到和操作到的东西断言。例如登录表单（`auth/components/LoginForm.test.tsx`）、会话列表（`account-settings/components/SessionList.test.tsx`） |
| `src/app/` | 布局和页面：登录后的布局（`(app)/layout.test.tsx`）、根级的错误页（`error.test.tsx`） |

**端到端测试**用 Playwright，放在 `e2e/`，跑在整套环境上（[测试规范](../../standards/测试规范.md)的 4.3 节）：

- 本机：先启动接口服务，再 `pnpm test:e2e`，它会自己构建并启动前端。
- 整套环境：`E2E_BASE_URL=http://127.0.0.1:8088 pnpm exec playwright test`。持续集成里就是这样跑的；PR 里只跑标了 `@smoke` 的用例，合并进 `main` 之后跑全部。

第一次跑之前要装浏览器：`pnpm exec playwright install chromium`。

## 镜像

[Dockerfile](Dockerfile) 从源码构建，分三步：安装依赖、构建、运行。最终镜像里只有 Next.js 的 standalone 产物，用普通的用户运行，监听 3000。构建和运行的方法见[部署](../../deploy/README.md)。

## 功能范围

按功能规格的 13 个模块，逐个模块读对应的规格：

| 模块 | 规格文档 |
|---|---|
| 01 账号、家庭与账本 | [01-账号家庭与账本](../../docs/product/specs/01-账号家庭与账本.md) |
| 02 收支管理 | [02-收支管理](../../docs/product/specs/02-收支管理.md) |
| 03 资金账户 | [03-资金账户](../../docs/product/specs/03-资金账户.md) |
| 04 多币种 | [04-多币种](../../docs/product/specs/04-多币种.md) |
| 05 资产管理 | [05-资产管理](../../docs/product/specs/05-资产管理.md) |
| 06 负债管理 | [06-负债管理](../../docs/product/specs/06-负债管理.md) |
| 07 保险管理 | [07-保险管理](../../docs/product/specs/07-保险管理.md) |
| 08 资产收益与被动收入 | [08-资产收益与被动收入](../../docs/product/specs/08-资产收益与被动收入.md) |
| 09 报表与分析 | [09-报表与分析](../../docs/product/specs/09-报表与分析.md) |
| 10 数据导入 | [10-数据导入](../../docs/product/specs/10-数据导入.md) |
| 11 提醒与通知 | [11-提醒与通知](../../docs/product/specs/11-提醒与通知.md) |
| 12 安全与隐私 | [12-安全与隐私](../../docs/product/specs/12-安全与隐私.md) |
| 13 通用与设置 | [13-通用与设置](../../docs/product/specs/13-通用与设置.md) |

规格不包含页面和交互设计。页面的结构、路由和组件在各个 feature 的设计文档里定，约定见 [feature 开发](../../features/README.md)。

## 关联文档

- 需求：[用户故事与操作流程](../../docs/product/用户故事与操作流程.md)
- 全局规则：[功能规格总览](../../docs/product/specs/00-总览.md)的第 3、4 章
- 规范：[代码规范、接口设计、测试规范等](../../standards/README.md)
- 技术文档：[总体架构、接口契约等](../../docs/technical/README.md)
- 部署和日常操作：[部署](../../deploy/README.md)
- 上级目录：[前端应用](../README.md)
