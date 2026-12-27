# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.5 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-26） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做设计时比较过的做法和取舍记在[技术决策记录](../adr/README.md)里，这里不重复。环节的要求见[协作流程](../../../standards/协作流程.md)的 3.3 节，写法见 [feature 开发](../../README.md)。

## 1. 领域模型

### 1.1 涉及的模块

依据是[需求规格](../requirements/README.md)。四个模块有代码，另有共享内核里新增的几个接口层组件：

| 模块 | 这次负责什么 | 规格里的来源 |
|---|---|---|
| `account` | 用户、会话、审计日志；注册、登录、退出、修改密码、运维命令重置密码 | FS-ACC-01、安全设计 3.1、3.3、第 10 章 |
| `ledger` | 账本、启用的币种、当前选中的账本；账本访问权限的判定 | FS-ACC-02、FS-ACC-07、GR-05 |
| `bookkeeping` | 预置分类的种子表；创建账本时把预置分类复制进去 | FS-ACC-02 第 2 步、BR-09 |
| `currency` | 这次只有 `currencies` 表和人民币一行，没有代码。其余币种在 F-005 预置 | 数据模型 3.10 节 |
| `shared` | 跨站请求伪造的过滤器、当前用户的参数解析、UUIDv7 的生成器 | 安全设计 3.2、4.1、5.1 |

`family` 模块这次不出现：个人账本不使用成员档案（Q-17 第 2 条），家庭成员要到 F-004 才有。

### 1.2 `account`：用户、会话、审计日志

**`User`（聚合根）**。字段：标识、用户名、密码的散列值、昵称、状态、是否必须先改密码、连续失败的次数、锁定到什么时间、创建时间、修改时间。规则都写在它的方法里。口令的校验和散列一次要算几十毫秒，所以都由 `AuthService` 在事务**外面**做完，聚合只接收结果（代码规范 3.8 第 4 条）：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `User.register(…)` | 保存已经校验过的用户名、密码的散列值和昵称；昵称为空时取“用户”加标识的后四位；状态为正常 | FS-ACC-01 注册的第 3 步、Q-36 默认处理第 5 条 |
| `matches(raw, gateway)` | 由端口 `PasswordHashGateway` 校验口令 | 安全设计 3.3 |
| `recordLoginFailure(now)` | 连续失败加 1；到 5 次时锁定 15 分钟；锁定期里的失败不延长锁定，锁定期过去之后再次失败会重新锁定（整条分支评审发现原实现只锁一次，已修复） | FS-ACC-01 异常与边界第 5 条 |
| `isLockedAt(now)` | 是否在锁定期内 | 同上 |
| `recordLoginSuccess()` | 清零失败的计数，解除锁定 | 同上 |
| `changePassword(newHash)` | 换成新的散列值，取消“必须先改密码” | FS-ACC-01 账号安全第 6 步。校验当前密码和新密码在事务外，由 `AuthService` 做 |
| `resetPasswordByOperator(tempHash)` | 换成临时密码的散列值，标记必须先改密码，清零计数 | FS-ACC-01 找回密码第 11 步 |

值对象和领域服务：

- `Username`：转成小写保存和比较；字母、数字、下划线，以字母开头，3 到 32 个字符（Q-36 默认处理第 1 条）。
- `PasswordPolicyDomainService`（领域服务，在 `domain/service`）：密码 8 到 64 个字符（按码点数），不等于用户名（不分大小写），不在内置的常见弱口令清单里。清单放在 `account/domain` 的资源文件里，比较时两个都转成小写。
- `PasswordHashGateway`（端口，命名按代码规范 3.12）：`String hash(String raw)`、`boolean matches(String raw, String encoded)`。实现在基础设施层的 `Argon2PasswordHashAdapter`，用 Spring Security 的 `Argon2PasswordEncoder`（T-20）。
- 标识在构造时就生成（决策 13），所以默认昵称可以用得到。
- 领域层里的类都不加 Spring 的注解（ArchUnit 不允许）；两个领域服务由 `config/DomainConfig` 装配成 bean，应用服务才加 `@Service`。

领域异常在 `account/domain/exception` 下，每个对应规格里的一条“异常与边界”，错误码见 2.3 节。

**`Session`（聚合根，规格之外）**。字段：标识、用户、令牌的散列值、登录时间、最近使用时间、过期时间、撤销时间、登录的地址、登录的客户端。规则：

- 令牌是 32 字节的安全随机数；聚合里只保存它的 SHA-256。
- 有效期 30 天。每次被使用时顺延：上次记下的最近使用时间距今满 1 分钟，就在一条更新语句里把最近使用时间改成现在、过期时间改成“现在加 30 天”，同时让浏览器续上 Cookie；不满 1 分钟的不写库。所以会话列表里的最近使用时间最多偏差 1 分钟，每个会话每分钟至多写一次。
- `isUsableAt(now)`：没有撤销，也没有过期。
- `revoke(now)`：退出登录、被结束、改密码或重置密码之后的会话失效。

**登录失败的计数**：已注册的用户记在 `User` 上；输入的用户名不存在时，计数放在进程内的一张有上限的表里（最多 1 万个用户名，满了淘汰最早写入的）：领域层只有端口 `LoginFailureGateway`，有状态的实现 `InProcessLoginFailureAdapter` 在基础设施层（代码规范 3.7 第 8 条要求领域服务无状态），规则相同。这样输入了不存在的用户名时，响应和真实账号被锁定时一样。用户名不存在时也对一个固定的假散列值做一次口令的校验，耗时和存在时一样。

**`AuditLog`**（只追加的记录）。字段：标识、用户（可以为空）、动作、对象、结果、地址、发生的时间。M1 里会用到的动作：登录成功、登录失败、退出登录、修改密码、运维命令重置密码。由 `AuditLogService.record(…)` 统一写，用例在同一个事务里调用它（安全设计第 10 章）。

### 1.3 `ledger`：账本、权限、当前选中的账本

**`Ledger`（聚合根）**，聚合内部有 `EnabledCurrency`（账本启用的币种）。字段：标识、类型、名称、图标、本位币、状态、归属家庭、归属用户、创建时间、修改时间。规则：

- `Ledger.createPersonal(ownerId)`：类型是个人账本，名称“我的账本”，本位币和启用的币种都是人民币，状态正常（FS-ACC-02 第 1 步，ACC-R03）。
- 类型是家庭账本时归属家庭必填，是个人账本时归属用户必填；用 `CHECK` 约束兜底。
- 一个用户最多有一个状态正常的个人账本；一个家庭最多有一个状态正常的家庭账本（BR-02）。两条都用带条件的唯一索引保证。

**账本访问权限的判定**（安全设计 4.1，决策 12）：

- `LedgerPermission`：权限矩阵（GR-05）里的操作，一个取值对应表里的一行或一组相同的行：`READ`、`RECORD_TRANSACTION`、`MODIFY_TRANSACTION`、`MANAGE_ACCOUNT`、`MANAGE_CATEGORY`、`MANAGE_ASSET`、`MANAGE_PLAN`、`IMPORT_EXPORT`、`VIEW_REPORT`、`MANAGE_MEMBER_PROFILE`、`MANAGE_LEDGER_SETTINGS`。
- `LedgerRole`：`OWNER`、`ADMIN`、`MEMBER`、`READ_ONLY`。
- `PermissionMatrixDomainService`（领域服务，在 `domain/service`）：`allows(ledgerType, role, permission)`，GR-05 的表逐格照抄。个人账本只有所有者可以访问；家庭账本按角色；示例账本（SAMPLE）按“个人账本的所有者”一列取值。纯函数，用表驱动的测试逐格验证。矩阵里标“不适用”的格子按含义取值：增改成员档案对个人账本是 false（没有成员档案）；修改账本设置对个人账本的所有者是 true（FS-SET-01：本人可以改自己账本的名称、图标、本位币和启用的币种）。查看操作日志（P2）到做的时候再加；邀请和移除成员、转让管理员、解散家庭归 `family` 模块，不是账本的权限。
- `LedgerAccessService`（应用服务，判定的唯一入口）：`requireAccess(userId, ledgerId, permission)`。账本不存在和不属于这个用户时都抛同一个 `LedgerAccessDeniedException`（`FORBIDDEN`，403），不区分，也不返回数据。
- 角色怎么来：个人账本和示例账本的所有者是 `OWNER`（示例账本按矩阵里“个人账本的所有者”一列取值），别人没有角色。家庭账本要查家庭成员关系，`family` 模块到 F-004 才有，所以这次家庭账本一律没有角色。F-004 在 `ledger` 里定义一个查询成员角色的端口，由 `family` 提供，避免 `ledger` 和 `family` 互相依赖。

**`LedgerSelection`**（聚合根，规格之外）：每个用户一行，记上次选中的账本（决策 05）。`LedgerSelectionService`：`select(userId, ledgerId)` 先校验对目标账本有 `READ` 权限再记下；`current(userId)` 返回记住的账本，记下的账本已经访问不了时退回个人的账本。

### 1.4 `bookkeeping`：预置分类的复制

`CategorySetupService.copyPresetCategories(ledgerId)`：读出种子表 `category_templates` 的 53 行，在应用里逐行生成标识（决策 13），一次批量写入这个账本的分类，标记为预置。由 `LedgerService.createPersonalLedger` 在同一个事务里调用，所以注册、建账本、复制分类要么都成功，要么都不发生（BR-09）。

`categories` 表按规格 02 的 2.4 节把列一次建全，F-003 做分类管理时只加索引和接口。聚合根 `Category` 的行为（新增、编辑、隐藏、合并）到 F-003 再写，这次只有实体映射和批量复制、按账本查询两个仓储方法。

### 1.5 `shared` 里新增的接口层组件

| 组件 | 做什么 |
|---|---|
| `SameOriginRequestFilter` | 跨站请求伪造的防护，见 2.4 节 |
| `CurrentUser` 和它的参数解析器 | 从认证结果里取出当前用户的标识，交给 Controller |
| `shared/domain` 里的 `UuidV7Generator` | 生成 UUIDv7 的标识。聚合在构造时就向它要标识，不靠 Hibernate 在保存时生成（决策 13） |
| `OpenApiConfig` 里补充的定制 | OpenAPI 文档里 `BigDecimal` 的类型是 `string`（接口设计 2.2 第 6 条），响应按键排序（5.4 节） |

### 1.6 业务规则落在哪里

| 规则 | 落在哪 |
|---|---|
| FS-ACC-01 注册、登录、修改密码、找回密码的处理逻辑 | `User` 的方法、`PasswordPolicyDomainService`、`Username`；校验和散列在事务外，编排和事务在 `AuthService` |
| FS-ACC-01 锁定 15 分钟 | `User.recordLoginFailure`、`isLockedAt`；不存在的用户名记在 `LoginFailureGateway` 的实现里 |
| FS-ACC-01 限流 | `RateLimitFilter` 里的 `InProcessRateLimiter`。它是接口边上的技术设施，领域层和应用层都不知道它 |
| 会话 30 天、顺延、失效（安全设计 3.1） | `Session`；失效的动作在 `SessionService` 里编排 |
| 审计日志（安全与隐私规范第 7 章） | `AuditLogService` |
| FS-ACC-02 个人账本的默认值 | `Ledger.createPersonal` |
| FS-ACC-07 记住当前账本 | `LedgerSelectionService` |
| GR-05 权限矩阵 | `PermissionMatrixDomainService`、`LedgerAccessService` |
| GR-02、GR-03、SEC-R01、SEC-R02、SEC-R03 | `LedgerAccessService` 每次请求都判；标识不可预测靠 UUIDv7；测试里每个接口的越权用例 |
| BR-02、ACC-R03 | `ledgers` 上的两个带条件的唯一索引 |

### 1.7 包结构

```text
account/
├── api/            AuthController、UserController、SessionCookies（写 Cookie）、ClientRequests（读客户端信息）
├── application/    AuthService、SessionService、PasswordResetService、AuditLogService、
│                   AccountMaintenanceJobs（定时清理）、dto/
├── domain/         User、Session、AuditLog、Username、PasswordHashGateway、
│                   LoginFailureGateway、*Repository
│   ├── exception/  对应每条“异常与边界”
│   ├── service/    PasswordPolicyDomainService
│   └── （资源）      weak-passwords.txt，内置的常见弱口令清单，在 src/main/resources/account/ 下
└── infrastructure/
    ├── persistence/   Jpa*、*RepositoryImpl
    ├── ratelimit/     RateLimitFilter、InProcessRateLimiter
    └── security/      Argon2PasswordHashAdapter、InProcessLoginFailureAdapter、
                       SessionAuthenticationFilter、PasswordChangeRequiredFilter
ledger/
├── api/            LedgerController
├── application/    LedgerService、LedgerAccessService、LedgerSelectionService、dto/
├── domain/         Ledger、EnabledCurrency、LedgerSelection、LedgerType、LedgerRole、
│                   LedgerPermission、service/PermissionMatrixDomainService、*Repository、exception/
└── infrastructure/persistence/
bookkeeping/
├── application/    CategorySetupService
├── domain/         Category、CategoryRepository
└── infrastructure/persistence/
config/             SecurityConfig、DomainConfig（时钟、标识的生成器、领域服务的装配）、AccountConfig（散列的参数）、
                   SchedulingConfig、OpenApiConfig、WebConfig、OperatorCommandRunner（运维命令的入口，@Component 被组件扫描进来）
shared/api/         SameOriginRequestFilter、CurrentUser、CurrentUserArgumentResolver
shared/domain/      UuidV7Generator
```

`account/api` 里只有 Controller 和两个辅助类：写 Cookie 的 `SessionCookies`、把请求里的客户端信息读出来包成 `ClientInfo` 的 `ClientRequests`。会话的过滤器在基础设施层，续期时要写 Cookie，调用接口层的它是分层规则的一处例外——挪到基础设施层会让 Controller 反过来依赖它。过滤器和运维命令的入口都要用到基础设施层或应用层，所以不放接口层：限流和会话的过滤器在基础设施层，由 `SecurityConfig` 按名字装配；运维命令的入口在 `config`，是 `@Component`、被组件扫描进来，引用应用层的 `PasswordResetService`，不需要装配。`bookkeeping` 这次没有 `api` 层，因为分类还没有接口，F-003 补上。

## 2. 接口

基地址 `/api/v1`，约定见[接口设计](../../../standards/接口设计.md)。时间戳是 UTC 的 ISO 8601，小数一律是字符串。没有分页的接口（账本最多三项，会话的数量是个位数）直接返回数组所在的对象。

### 2.1 公开的接口

| 方法 | 路径 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|
| `POST` | `/auth/register` | `{ inviteCode, username, password, nickname? }` | 201：`{ id, username, nickname, mustChangePassword, createdAt }`，并设置 Cookie | `ACC_INVITE_CODE_INVALID`、`ACC_USERNAME_TAKEN`、`ACC_PASSWORD_WEAK`、`ACC_PASSWORD_EQUALS_USERNAME`、`RATE_LIMITED`；格式的问题走 `VALIDATION_FAILED` |
| `POST` | `/auth/login` | `{ username, password }` | 200：同上，并设置 Cookie | `ACC_INVALID_CREDENTIALS`、`ACC_ACCOUNT_LOCKED`、`RATE_LIMITED` |
| `POST` | `/auth/logout` | 无 | 200：`{}`，清除 Cookie。带着有效的会话时结束它；没带或已失效也返回 200 | — |

注册成功就是登录：创建会话，写“登录成功”的审计日志，进入个人账本（安全设计 3.3）。

### 2.2 需要登录的接口

| 方法 | 路径 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|
| `GET` | `/users/me` | 无 | `{ id, username, nickname, mustChangePassword, createdAt }` | — |
| `PUT` | `/users/me/password` | `{ currentPassword, newPassword }` | 200：同 `GET /users/me` 的对象，其中 `mustChangePassword` 已是 `false` | `ACC_WRONG_CURRENT_PASSWORD`、`ACC_PASSWORD_WEAK`、`ACC_PASSWORD_EQUALS_USERNAME` |
| `GET` | `/auth/sessions` | 无 | `{ items: [{ id, createdAt, lastUsedAt, expiresAt, ipAddress, userAgent, isCurrent }] }` | — |
| `DELETE` | `/auth/sessions/{sessionId}` | 无 | 204。结束的是当前会话时同时清除 Cookie，等同退出登录 | `NOT_FOUND` |
| `GET` | `/ledgers` | 无 | `{ currentLedgerId, items: [{ id, name, type, icon, baseCurrency, enabledCurrencies, status, createdAt }] }` | — |
| `GET` | `/ledgers/{ledgerId}` | 无 | 账本的一项，同上 | `FORBIDDEN` |
| `PUT` | `/users/me/current-ledger` | `{ ledgerId }` | 200：`{ currentLedgerId }` | `FORBIDDEN` |

处在“必须先改密码”的状态时，只放行 `GET /users/me`、`PUT /users/me/password`、`POST /auth/logout`；其余接口（包括这张表剩下的）返回 403 和 `ACC_PASSWORD_CHANGE_REQUIRED`（需求规格的补充说明第 3 条）。

`GET /v3/api-docs/**` 在 `test` 配置下要登录，这个状态也按上面的规则处理。

### 2.3 业务规则的错误码

都是 422，除了标了 403 的两个。

| 错误码 | 给人看的说明 | 规格 |
|---|---|---|
| `ACC_INVITE_CODE_INVALID` | 注册邀请码不正确 | FS-ACC-01 异常与边界第 1 条 |
| `ACC_USERNAME_TAKEN` | 这个用户名已经被占用了 | 第 2 条 |
| `ACC_PASSWORD_WEAK` | 这个密码太常见，请换一个 | 第 3 条 |
| `ACC_PASSWORD_EQUALS_USERNAME` | 密码不能和用户名相同 | 第 3 条 |
| `ACC_INVALID_CREDENTIALS` | 用户名或密码错误 | 第 4 条 |
| `ACC_ACCOUNT_LOCKED` | 尝试的次数太多，请 N 分钟后再试 | 第 5 条 |
| `ACC_WRONG_CURRENT_PASSWORD` | 当前密码不对 | FS-ACC-01 账号安全第 6 步 |
| `ACC_PASSWORD_CHANGE_REQUIRED` | 请先修改密码 | 403。FS-ACC-01 找回密码第 11 步 |
| `FORBIDDEN` | 没有权限做这个操作 | 403。接口设计 4.3 节 |

用户名和密码的长度、字符这些格式问题，响应是 `VALIDATION_FAILED`，`details` 里每一项的 `message` 写明原因。用户名的由 Bean Validation 拦；密码的长度按码点数算，由 `PasswordPolicyDomainService` 拦（Bean Validation 的 `@Size` 数的是 UTF-16 的单元，一个表情会被数成两个），请求对象上只留 `@NotBlank` 和一个宽松的上限。

### 2.4 认证、授权和跨站请求伪造

过滤链在 `config/SecurityConfig` 里装配，顺序如下：

1. `RateLimitFilter`（`account/infrastructure/ratelimit`）：按客户端地址给注册和登录限流，超限时由过滤器自己写出 429、`Retry-After` 和统一的错误正文。阈值的数值见 5.2 节。
2. `SameOriginRequestFilter`（`shared/api`，决策 04）：`POST`、`PUT`、`PATCH`、`DELETE` 的请求必须来自本站。先看 `Sec-Fetch-Site`，值是 `same-origin` 或 `none` 时放行；没有这个请求头（旧的浏览器、本机的测试工具）时，要求 `Origin` 和请求自己的协议、主机、端口一致——协议和地址由反向代理的转发头还原，端口却是还原后协议的默认端口（http 是 80、https 是 443；Caddy 不发 `X-Forwarded-Port`、接口服务也没有配置去读它，`X-Forwarded-Host` 里带的端口不采用，核实的过程见安全设计 3.2 节），既不是对外访问的端口，也不是接口服务监听的 8080，所以对外的端口不是默认端口时 `Origin` 里带着它就和它比不上：反向代理后面，不带 `Sec-Fetch-Site` 又带 `Origin` 的请求会被拒绝（持续集成第一次跑“准备重置密码账号”就撞上了，改成不带 `Origin` 之后通过），F-006 把这个比较加固成按 `Host` 请求头做。两个请求头都不带的请求（例如 curl）照常放行，浏览器发出的跨站请求一定带着 `Origin`。不满足的由过滤器自己写出 403。过了这一关再看内容类型：请求带了 `Content-Type` 时必须是 `application/json`（忽略参数），否则也是 403；没有正文的请求（例如退出登录）不带 `Content-Type`，照常放行。它排在认证之前，没有登录的请求也照样检查。
3. `SessionAuthenticationFilter`（`account/infrastructure/security`，决策 01）：从 Cookie `ffm_session` 里取出令牌，算出 SHA-256 去查会话。会话可用时把 `{ 用户标识, 会话标识, 是否必须先改密码 }` 放进安全上下文，顺延有效期，需要时续 Cookie；不可用时什么都不放，后面的授权返回 401。Spring Security 7 默认要求显式保存安全上下文，过滤器把认证结果同时存进请求的属性（`RequestAttributeSecurityContextRepository`）。
4. 授权规则：公开的路径放行；`/users/me`、修改密码、退出登录只要登录；其余的还要求不在“必须先改密码”的状态。后一条由认证之后的 `PasswordChangeRequiredFilter` 做：不满足时由过滤器自己写出 403 和 `ACC_PASSWORD_CHANGE_REQUIRED`。它在 `ExceptionTranslationFilter` 的上游，抛出的异常没有人处理，所以不能靠拒绝处理器。

其余的要点：

- **Cookie**：`ffm_session=令牌`，`HttpOnly`、`SameSite=Lax`、`Path=/`、`Max-Age=30` 天。请求是 HTTPS 时加 `Secure`，按请求自己的协议判断（`request.isSecure()`），所以不用再配一个开关。
- **不用 HttpSession**：会话管理仍是 `STATELESS`，每次请求都由上面的过滤器重新认证。
- **写接口只接受 JSON**：安全设计 3.2 节的第 3 条，由 `SameOriginRequestFilter` 拦，返回 403（验收标准第 14 条）。Controller 上仍声明 `consumes = application/json`：它写进 OpenAPI 的契约，也是第二道保险。以后出现上传文件的接口时，在这个过滤器里按路径登记例外。
- **客户端地址**：反向代理把原始地址放在 `X-Forwarded-For` 里。Spring Boot 的 `server.forward-headers-strategy` 默认是 `none`，所以要显式设成 `native`，由 Tomcat 把它还原成 `request.getRemoteAddr()`，也据 `X-Forwarded-Proto` 判断是不是 HTTPS。它只信任来自内网地址的转发请求头，接口服务的端口又只在容器网络里开放，外面进来的请求头不会被当成 Caddy 的。Tomcat 11 默认信任的内网地址包含 10、172.16 到 172.31、192.168 三段私网地址和环回地址，Docker 编排的网段在其中（2026-12-26 对照 tomcat-embed-core 11.0.30 核实过），所以不另外配置信任的范围；端到端的 E2E-10 在整套环境上核对记下的客户端地址。
- **Controller 怎么拿到当前用户和客户端的信息**：`CurrentUser` 由参数解析器从认证结果里取；地址和客户端由 Controller 读请求后作为参数交给应用服务。应用服务不碰 `SecurityContextHolder` 和 `HttpServletRequest`。
- **过滤器里出的错由过滤器自己写响应**：安全过滤链在 `DispatcherServlet` 之前，那里抛的异常到不了 `GlobalExceptionHandler`，所以这两个过滤器都调用 `RestApiErrorWriter` 直接写出统一的错误格式。
- **`config` 不引用基础设施层**：这一条约束的是 `SecurityConfig` 对过滤器的引用方式——用 `@Qualifier` 按名字拿到过滤器，类型写 Spring 的 `OncePerRequestFilter`。`config` 里的其它装配不受这条约束：`AccountConfig` 装配基础设施层的网关和过滤器的实现；`OperatorCommandRunner` 在 `config` 里、引用应用层的 `PasswordResetService`。

### 2.5 每个接口的权限和账本隔离

| 接口 | 怎么校验权限 | 怎么保证不越界 |
|---|---|---|
| 注册、登录、退出 | 公开，限流 | — |
| `GET /users/me`、修改密码 | 过滤器已认证，用户取自认证结果 | 只读写当前用户自己的数据 |
| 会话列表、结束会话 | 同上 | 查询和删除都带当前用户的标识；会话属于别的用户或不存在时都返回 404 |
| `GET /ledgers` | 同上 | 只查当前用户自己的账本 |
| `GET /ledgers/{ledgerId}` | `LedgerAccessService.requireAccess(userId, ledgerId, READ)` | 不存在和无权都是 403，响应里没有任何数据 |
| `PUT /users/me/current-ledger` | 同上，对目标账本要有 `READ` | 同上 |

账本的标识只从路径里取，不从正文里取。`PUT /users/me/current-ledger` 的正文里有 `ledgerId`，它是这个接口要操作的对象本身，使用前先过 `requireAccess`。

## 3. 数据

迁移放在 `services/api/src/main/resources/db/migration`，序号从 `V0002` 开始，一个文件一张表（或一组只能一起建的表），文件开头的注释写明属于 F-001。约定见[数据库规范](../../../standards/数据库规范.md)。序号按开发的先后排，中途取走代码的人不会遇到乱序的迁移。

### 3.1 迁移文件

| 文件 | 建什么 |
|---|---|
| `V0002__create_users.sql` | `users` |
| `V0003__create_sessions.sql` | `sessions` |
| `V0004__create_audit_logs.sql` | `audit_logs` |
| `V0005__create_currencies.sql` | `currencies`，预置人民币一行 |
| `V0006__create_ledgers.sql` | `ledgers`、`ledger_currencies`、`ledger_selections` |
| `V0007__create_category_templates.sql` | `category_templates` 和 53 行预置数据 |
| `V0008__create_categories.sql` | `categories` |

### 3.2 各表

只列关键的列和约束，类型按数据库规范第 4 章。每张表都有 `id`（`uuid`，UUIDv7）、`created_at`、`updated_at`，下面不再重复。

**`currencies`**：`code varchar(3)`，`ux_currencies_code` 唯一、非空；`numeric_code varchar(3)`；`name varchar(50)`；`decimals integer`（0 到 4）；`symbol varchar(10)` 可空。别的表引用币种时外键指向 `code`。主键按规范仍是 `id`，代码里不用到它。

**`users`**：`username varchar(32)`，`ux_users_username` 唯一；`password_hash varchar(255)`；`nickname varchar(20)`；`status text`（`ACTIVE`、`DELETED`）；`is_password_change_required boolean`；`failed_login_count integer`（不小于 0）；`locked_until timestamptz` 可空（没锁定时为空）。`CHECK (username = lower(username))` 兜住“不区分大小写”。规格 2.1 节里这次不建的列，到各自的 feature 里再用新的迁移加上：手机号和微信标识（F-006）、应用锁开关（FS-SEC-03，M4）、隐私模式开关（FS-SEC-06，M5）。

**`sessions`**：`user_id`（外键，`ix_sessions_user_id`）；`token_hash bytea`，`ux_sessions_token_hash` 唯一；`last_used_at timestamptz` 就是 `updated_at`，接口里叫 `lastUsedAt`；`expires_at`（`ix_sessions_expires_at`，清理时按它删）；`revoked_at timestamptz` 可空（没有撤销时为空）；`ip_address varchar(45)` 可空（取不到地址时为空）；`user_agent varchar(255)` 可空（请求没带时为空，超过的截断）。

**`audit_logs`**：`user_id` 可空（登录失败时输入的用户名不存在就为空），外键，`ix_audit_logs_user_id`；`action text` 加 `CHECK`；`target varchar(64)`（用户名）；`result text`（`SUCCESS`、`FAILURE`）加 `CHECK`；`ip_address varchar(45)` 可空（取不到地址时为空，例如运维命令写的那些）。`created_at` 就是发生的时间，清理时按它删，`ix_audit_logs_created_at`。没有修改它的接口。

**`ledgers`**：`type text`（`PERSONAL`、`FAMILY`、`SAMPLE`）；`name varchar(20)`；`icon varchar(64)`（预置图标集里的键，这次只有 `default`）；`base_currency`（外键到 `currencies.code`，`ix_ledgers_base_currency`）；`status text`（`ACTIVE`、`DELETED`）；`family_id uuid` 可空（F-004 建了 `families` 之后补外键）；`owner_user_id`（外键到 `users`，`ix_ledgers_owner_user_id`），个人账本才有；`created_by uuid` 可空（外键到 `users`，`ix_ledgers_created_by`）：个人账本是注册的用户自己，系统生成的示例账本（M5）为空。`CHECK`：家庭账本的 `family_id` 非空且 `owner_user_id` 为空，其余相反。两个带条件的唯一索引：`ux_ledgers_owner_user_id_active`——`(owner_user_id) WHERE type = 'PERSONAL' AND status = 'ACTIVE'`；`ux_ledgers_family_id_active`——`(family_id) WHERE type = 'FAMILY' AND status = 'ACTIVE'`。

**`ledger_currencies`**（账本的从表）：`ledger_id`（外键）；`currency_code`（外键到 `currencies.code`，`ix_ledger_currencies_currency_code`）；`ux_ledger_currencies_ledger_id_currency_code` 唯一，它同时覆盖了 `ledger_id` 这个外键。本位币必须在启用的币种里，由 `Ledger` 聚合保证。从表不单独记 `created_by`：它随账本一起创建和保存，操作人就是账本的（对数据模型 3.7 节的补充，列在第 6 章）。

**`ledger_selections`**（用户级的表，归属用户）：`user_id`（外键到 `users`，`ux_ledger_selections_user_id` 唯一，每个用户一行）；`ledger_id`（外键，`ix_ledger_selections_ledger_id`）。

**`category_templates`**：`type text`（`INCOME`、`EXPENSE`）；`name varchar(10)`；`is_passive_income boolean`；`is_principal_flow boolean`；`sort_order integer`；`ux_category_templates_type_name`（`UNIQUE (type, name)`）。预置分类都是一级的，所以没有父分类。

**`categories`**：`ledger_id`（外键，`ix_categories_ledger_id`）；`type`；`parent_id` 可空；`name varchar(10)`；`icon varchar(64)` 可空；`is_passive_income`、`is_principal_flow`、`is_preset`；`status text`（`ACTIVE`、`HIDDEN`）；`sort_order`；`created_by` 可空（外键到 `users`，`ix_categories_created_by`；复制预置分类时为空）。不跨账本和防重名：

- `ux_categories_id_ledger_id`（`UNIQUE (id, ledger_id)`），父分类用复合外键 `(parent_id, ledger_id)` 引用它；这个外键靠 `ix_categories_parent_id_ledger_id`，按父分类查子分类也用它。
- 同一账本、同一类型、同一父分类下不重名：`ux_categories_ledger_id_type_parent_id_name`，唯一索引 `(ledger_id, type, COALESCE(parent_id, '00000000-0000-0000-0000-000000000000'), name)`。
- `CHECK (NOT is_passive_income OR type = 'INCOME')`。

### 3.3 预置数据

- `currencies`：`CNY`、`156`、人民币、2 位小数、`¥`。
- `category_templates`：功能规格总览 5.1 节的两张表，收入 24 行、支出 29 行，按表里的顺序排。标记照表：被动收入 7 项（利息收入、租金收入、年金领取、保单分红、养老金、其他投资收益、投资转回）；本金往来收入里 6 项（投资转回、公积金提取、收回借款、借入款项、贷款放款、资产处置回款），支出里 5 项（投资转入、借出款、归还借款、购置资产、公积金养老金缴存）。
- 弱口令的清单不是表，是 `account/domain/weak-passwords.txt`，实现时取 SecLists 里最常见的一万个口令（MIT 许可），去掉不足 8 位的。

## 4. 页面与交互

### 4.1 路由

| 路由 | 页面 | 要不要登录 | 渲染 |
|---|---|---|---|
| `/login` | 登录 | 不要 | 客户端组件（表单） |
| `/register` | 注册 | 不要 | 客户端组件 |
| `/forgot-password` | 忘记密码 | 不要 | 客户端组件 |
| `/` | 首页（当前账本的概览） | 要 | 服务端组件取数 |
| `/settings/account` | 设置：账号安全 | 要 | 服务端组件取数，表单是客户端组件 |
| `/change-password` | 被要求先改密码时来的页 | 要。处在“必须先改密码”的状态时也放行 | 客户端组件 |

`src/app/` 里的文件只负责路由，页面内容在 `src/features/` 下：`auth`（登录、注册、忘记密码）、`account-settings`（修改密码、会话列表）、`ledger`（账本概览、账本切换）、`app-shell`（页头、导航、用户菜单）。现有的 `system-status` 留着，放在登录页的页脚，用来确认部署成功。

### 4.2 应用外壳

处在“必须先改密码”状态时，`/change-password` 不带这个布局，用公开页面那种居中的卡片，但页脚的接口服务状态不显示：健康检查接口对这个状态的用户也是 403（安全设计 4.2 节），页脚会一直显示“连接不上”。公开的三个页面照常显示页脚。登录后的其余页面共用一个布局：左边或顶上是产品名和导航（这次只有“首页”和“设置”，其余随 feature 加进来），右边是账本切换器和用户菜单。账本只有一个时切换器只显示名称；用户菜单里是“设置”和“退出登录”。公开的三个页面用居中的卡片，不带导航。

### 4.3 各页面和各种状态

| 页面 | 内容 | 状态 |
|---|---|---|
| 登录 | 用户名、密码、“忘记密码”和“注册”的链接；页脚是接口服务的状态 | 提交时按钮转圈并禁用；失败时在表单上方显示接口返回的说明；成功后回到来之前要去的页面（`?next=`），只接受站内的相对路径——响应里 `mustChangePassword` 为真时直接去改密码页（软导航“先去首页、靠布局重定向”的链路在 Next 16.5.3 的浏览器里会失败；服务端的保护不变） |
| 注册 | 注册邀请码、用户名、密码、确认密码、昵称（选填） | 同上；字段级的错误显示在对应的输入框下；成功后进入首页 |
| 忘记密码 | 用户名 | 提交后显示：这个账号还没有绑定手机号，请联系产品负责人（搭建这个系统的人）重置。F-006 换成 F-18 的完整流程 |
| 首页 | 当前账本的名称、类型、本位币；还没有资金账户时提示“先添加资金账户” | 没有账本（不应该发生）时显示说明和退出的入口 |
| 设置：账号安全 | 标题“账号安全”（包进客户端组件 `AccountSettingsHeading`：antd 6 的模块都标了 `"use client"`，服务端组件不能对 `Typography.Title` 取属性）；当前登录的会话列表（登录时间、最近使用、地址、客户端，当前的一项有标记；时间用 `format-time.ts` 格式化——`Intl.DateTimeFormat`，解析不出显示“—”）；修改密码的表单 | 每一项都能结束：结束其它设备上的会话后列表刷新；当前这一项的按钮是“退出登录”，点了回到登录页；修改密码成功后提示，其它设备被退出 |
| 改密码 | 修改密码的表单，顶上说明为什么要先改（只对 `mustChangePassword` 为真的用户显示：普通用户从设置页来，“密码被重置过”对他们是假话） | 成功后回到来之前要去的页面 |

### 4.4 登录态和错误的处理

- **页面在服务端组件里保护**（决策 11）：`src/lib/auth.ts` 的 `requireUser()` 用 `serverRequest` 取当前用户，401 时 `redirect('/login?next=…')`；用户必须先改密码（看用户对象里的 `mustChangePassword`，因为 `GET /users/me` 对这类用户是放行的）而当前的路径不是 `/change-password` 时，转到 `/change-password`。登录后的布局先调它，没登录看不到任何内容；布局取账本时遇到 `ACC_PASSWORD_CHANGE_REQUIRED` 也转到 `/change-password`，作为兜底。
- **浏览器里的请求**照旧走 `api-client.ts`，不改。401 时页面跳到登录页；其它错误显示 `ApiError.message`。
- **字段级的错误**：表单把 `details` 里每一项按 `field` 落到输入框上，没有对应字段的显示在表单上方。
- **防重复提交**：提交期间按钮禁用。
- **改数之后刷新**：会话列表用 TanStack Query 取（决策见 T-25），结束会话成功后让它失效重取；首页的数据在服务端取，不需要它。
- **不在浏览器里存东西**：不用 `localStorage`、`sessionStorage`、IndexedDB（安全与隐私规范第 5 章第 5 条）。

### 4.5 前端的选型怎么落地

选型的依据和版本在[技术选型记录](../../../docs/technical/技术选型记录.md)的 T-22 起。

- **Ant Design**：根布局里用官方的 `<AntdRegistry>` 包住内容，首屏的样式才会在服务端注入。主题和中文语言包都在 `ConfigProvider` 上（token 定颜色、圆角、字体，品牌色和深浅模式的调整集中在这一个地方；`locale={zhCN}`，不配的话组件的内置文案冒英文），提供者再包一层 antd 的 `App`，弹提示用 `App.useApp().message`（官方推荐，不用静态方法）。antd 的模块都标了 `"use client"`，服务端组件要用它的组件时包进一个客户端组件——设置页标题的 `AccountSettingsHeading` 就是这么来的。布局性的自定义样式继续用 CSS Modules。
- **表单**用 antd 的 `Form`，校验规则和规格的“输入字段”一致，服务端的错误按 4.4 节落回表单。
- **TanStack Query**：`QueryClientProvider` 放在一个客户端组件里，挂在根布局下。默认不重试、不在窗口获得焦点时重取、`staleTime` 和 `gcTime` 都是 0，也不接任何持久化的插件：数据按请求实时取（T-04、T-25）。
- **接口的类型**：`pnpm gen:api` 用 `@hey-api/openapi-ts` 从 `services/api/openapi.json` 只生成类型到 `src/lib/api/types.gen.ts`，不生成客户端。生成的文件纳入版本管理，不格式化、不检查；持续集成里重新生成后比对，不一致就失败。生成器导出的就是具名类型，页面里具名导入再用：`import type { UserResponse } from "@/lib/api/types.gen"`，然后 `apiClient.put<UserResponse>(…)` 这样的写法。
- **十进制**：decimal.js 10.6.0（T-26）。这个 feature 的页面没有金额，F-002 记账时第一个用到。
- **CSP**（决策 08）：`src/proxy.ts` 给每个请求生成 nonce，响应头是 `script-src 'self' 'nonce-…' 'strict-dynamic'`，开发模式下另加 `'unsafe-eval'`；`style-src 'self' 'unsafe-inline'`；`connect-src 'self'`；`frame-ancestors 'none'`。根布局声明 `dynamic = 'force-dynamic'`，所有页面都按请求渲染。Caddy 不再设置这个响应头，只给 `/api/` 的响应加一条 `default-src 'none'; frame-ancestors 'none'`。

## 5. 横切的技术事项

### 5.1 配置项

| 配置 | 环境变量 | 开发的默认值 | 说明 |
|---|---|---|---|
| `app.registration.invite-code` | `REGISTRATION_INVITE_CODE` | `local-dev-invite-code` | 注册邀请码。`test` 配置下必须由环境变量提供，没有默认值；比较时用恒定时间 |
| `app.security.password.argon2.*` | — | 见 5.6 节 | Argon2id 的参数；测试里换成很小的值 |
| `app.security.login.*`、`app.security.rate-limit.*` | — | 见 5.2 节 | 锁定和限流的阈值，写成配置便于调整 |
| `server.forward-headers-strategy` | — | `native` | 由反向代理的请求头还原客户端的地址和协议，见 2.4 节 |

### 5.2 锁定和限流的阈值

| 规则 | 数值 | 来源 |
|---|---|---|
| 连续登录失败 | 5 次后锁定 15 分钟；登录成功后清零 | FS-ACC-01 |
| 登录、注册的限流 | 同一个客户端地址：登录每分钟 20 次，注册每分钟 5 次；超出返回 429 和 `Retry-After` | 安全设计第 11 章要求必须限流，数值是这次定的 |
| 会话 | 30 天，有活动就顺延；最近使用时间和过期时间一起更新，每个会话每分钟至多写一次 | 安全设计 3.1 |
| 临时密码 | 16 位，字符集去掉 0、O、1、l、I | 这次定的 |
| 审计日志、已结束的会话 | 每天清理一次：审计日志保留 12 个月；过期或撤销超过 7 天的会话删除 | 安全与隐私规范第 7 章第 3 条 |

限流是进程内的固定窗口计数，按“地址加接口”计；窗口从该地址对这个接口的第一次请求起算 60 秒，过了再从第一次请求重新起算。服务只有一个实例，先用进程内的实现（安全设计第 11 章）。忘记密码在这个 feature 里没有接口（4.3 节只是一句提示），验收标准第 20 条里它的限流随 F-006 的短信接口一起做，到时登记到同一张表里。

### 5.3 定时任务

`config/SchedulingConfig` 打开调度。`account/application/AccountMaintenanceJobs` 里两个任务，都用 `@Scheduled(cron = …, zone = "Asia/Shanghai")`，在凌晨执行：清审计日志、清会话。时区要显式写，默认跟的是 JVM 的时区，容器里是 UTC；调度线程池默认只有 1 个线程，设成 2（GR-26）。两个任务登记到[总体架构](../../../docs/technical/总体架构.md)第 5 章的表里。

### 5.4 OpenAPI 文件

- 文件是 `services/api/openapi.json`，纳入版本管理（接口契约第 4 章）。
- 导出和比对用同一个集成测试 `OpenApiContractTest`（决策 09）：启动服务，取 `/v3/api-docs`，解析成 JSON 后按键排序、两格缩进，再和文件比。不一致时测试失败，提示运行 `./gradlew exportOpenApi` 重新导出。`exportOpenApi` 是一个只跑这个测试的任务，带上系统属性后它写文件而不是比对。
- 输出要稳定：配置 `springdoc.writer-with-order-by-keys=true`；`test` 配置下文档要登录才能取，这个测试单独放开。
- 接口里小数是字符串，文档里也要是。springdoc 默认把 `BigDecimal` 生成 `"type": "number"`，按官方的办法在 `OpenApiConfig` 里换成 `string`（`SpringDocUtils.getConfig().replaceWithSchema(BigDecimal.class, new StringSchema())`），生成的类型才是 `string`。
- 前端类型的生成和比对见 4.5 节，在前端的持续集成任务里跑。

### 5.5 接口服务依赖的漏洞扫描

安全设计第 13 章把这件事排在 M1。做法（决策 10）：

1. **打开 Gradle 的依赖锁定**：在 `build.gradle.kts` 里给 `annotationProcessor`、`compileClasspath`、`runtimeClasspath` 打开锁定，`gradle.lockfile` 纳入版本管理。以后升级依赖时运行 `./gradlew dependencies --write-locks` 更新它；锁文件和解析结果不一致时构建直接失败，所以它不会悄悄过时。扫描工具只认解析过的锁文件，这是前提。
2. **持续集成里扫描**：接口服务的任务在 `./gradlew check` 之后，用 `google/osv-scanner-action`（2.8.1）扫这个锁文件，输出 JSON。
3. **判断的口径和前端一致**：只拦高危及以上。OSV-Scanner 自己没有按严重程度过滤的参数，由 `scripts/check-vulns.py` 读它的 JSON：每一条漏洞取公告自带的评级，没有评级时按 CVSS 的向量算出基础分，7.0 及以上算高危。两样都没有的列出来提醒，不拦截。有高危及以上时这一步失败，持续集成不能合并。
4. 要暂时放过某一条时，在 `services/api/osv-scanner.toml` 里写上编号、理由和到期时间。

不这么做的后果：GitHub 的依赖图现在不解析 Gradle 的清单，Dependabot 的安全提醒不会自己产生，只能在持续集成里自己扫。Dependabot 的版本更新认 `build.gradle.kts` 和 `gradle.lockfile`，以后要用可以直接配。

### 5.6 口令散列的参数

Argon2id（T-20），用 Spring Security 的 `Argon2PasswordEncoder`。它只有带全部参数的构造方法，参数放在配置里，以后可以调高：

| 参数 | 取值 | 依据 |
|---|---|---|
| 盐的长度 | 16 字节 | Spring Security 自己的默认值 |
| 散列的长度 | 32 字节 | 同上 |
| 内存 | 19456 KiB（19 MiB） | OWASP 口令存储速查表当前的建议：至少 19 MiB |
| 迭代次数 | 2 | 同上 |
| 并行度 | 1 | 同上 |

参数编码在散列值里（PHC 的字符串格式），以后调高参数，旧的散列值照样能校验。测试里换成最小的值（内存 256 KiB、迭代 1 次），否则每个用例都要多等几百毫秒。

`Argon2PasswordEncoder` 依赖 Bouncy Castle 的 `org.bouncycastle:bcprov-jdk18on`。Spring Boot 4.1.4 的 BOM 不管它的版本，构建文件里要自己写：1.87（2026-12-26 向 Maven Central 核实，2026-11-11 发布）。

### 5.7 持续集成和编排

| 位置 | 改什么 |
|---|---|
| `deploy/compose.yaml`、`deploy/.env.example` | 接口服务的容器加上 `REGISTRATION_INVITE_CODE`，没有配置时启动就报错，不给它默认值 |
| `.github/workflows/ci.yml` 的端到端任务 | 起整套环境的 `.env.ci` 里填一个只在持续集成里用的邀请码，同一个值通过 `E2E_REGISTRATION_INVITE_CODE` 交给端到端测试；注册限流调到 20（一轮注册共 6 次，见“端到端测试”一行） |
| `.github/workflows/ci.yml` 的前端任务 | 安装依赖之后先运行 `pnpm gen:api`，再比对生成的类型有没有变化，有变化就失败 |
| `.github/workflows/ci.yml` 的接口服务任务 | `./gradlew check` 会顺带校验锁文件；之后按 5.5 节扫描漏洞 |
| `deploy/caddy/Caddyfile` | 去掉 Content-Security-Policy 那一行；`/api/` 的响应加 `default-src 'none'; frame-ancestors 'none'` |
| 端到端测试 | 现有的冒烟测试里“页面上能看到接口服务正常”改成在登录页上看到；新增操作流程 F-01 前半的用例，标上 `@smoke`。经反向代理的两条用例（E2E-09、E2E-10）用专门的“接口用”账号：globalSetup 只在设了 `E2E_BASE_URL` 时注册它，和浏览器用例共用的账号分开——同一个账号经接口登录会留下活会话，“结束会话”的用例就会数错。整套环境里一轮注册 6 次（globalSetup 的两个账号、E2E-02 一次、E2E-03 两次、持续集成准备的 `e2e_reset` 一次），所以持续集成里把注册限流调到 20 |

## 6. 对全局设计的影响

下面是技术文档和规范要跟着改的地方。它们是已确认的文档，先列在这里，产品负责人同意之后随这个 feature 一起改，改动记入[问题与澄清记录](../../../docs/product/问题与澄清记录.md)。

| 文档 | 改什么 |
|---|---|
| 技术选型记录 | 新增 T-22 到 T-28：组件库、表单、样式方案、数据请求与状态管理、十进制库、从 OpenAPI 生成类型、CSP 的做法。第 4 章把“图表”挪到 M3，删掉已定的五项 |
| 总体架构 | 3.3 节 `account` 负责的实体加上审计日志，`ledger` 加上当前选中的账本；3.5 节的聚合表同样补两处；3.8 节 `shared` 里补上这次新增的接口层组件；第 5 章的定时任务表登记两个清理任务 |
| 数据模型 | 3.4 节全局的字典加上 `category_templates`，用户级的表加上 `ledger_selections`；3.7 节写明从表不单独记 `created_by`（`ledger_currencies` 是第一张）；第 4 章后面的说明里把审计日志归到 `account`；第 5 章的索引登记 F-001 涉及的表 |
| 接口契约 | 第 3 章补上 F-001 的接口；第 4 章写明文件的位置和比对的做法；第 5 章的索引登记 F-001 |
| 安全设计 | 3.1 节补顺延的规则和 Cookie 的 `Secure` 怎么判断；3.2 节写明过滤器的做法；第 8 章 CSP 的做法改为 4.5 节的；第 9 章加 `REGISTRATION_INVITE_CODE`；第 10 章写明表在 `account` 模块；第 11 章写入限流的阈值；各处的“M0 已有”改成实现到哪一步；第 13 章去掉漏洞扫描这一项 |
| 安全与隐私规范 | 第 7 章第 1 条的审计清单，第一行加上修改密码和重置密码（FS-ACC-01 找回密码第 11 步已经要求重置要记审计） |
| 部署架构 | 4.1 节的环境变量加 `REGISTRATION_INVITE_CODE` |
| 代码规范 | 4.3 节第 3 条的“样式目前用全局的 CSS 和 CSS Modules”改为 antd 的主题加 CSS Modules；4.5 节补类型生成的做法；4.2 节的目录补 `proxy.ts` |
| deploy | `.env.example`、`compose.yaml` 加注册邀请码；`Caddyfile` 按 4.5 节调整；README 补注册邀请码怎么配、运维命令怎么执行，3.2 节第 8 步的验证改成打开登录页 |
| 问题与澄清记录 | 新增一条澄清记录：Q-34 第 7 条的调整（CSP 的脚本用 nonce，样式保留内联）；会话接口对不属于自己的会话返回 404 的理由（测试规范第 2 章的“访问别人的 403”在这里不适用）；请求正文里缺少字段和空串是同一个校验（`NOT_BLANK`）；GR-05 里“不适用”的格子怎么取值 |
| 两个代码库的 README、CLAUDE.md | 命令、目录、环境变量和“现在还没有登录”的说法跟着实现更新 |

没有涉及接口的删除或不兼容的变更；迁移全是新建表。
