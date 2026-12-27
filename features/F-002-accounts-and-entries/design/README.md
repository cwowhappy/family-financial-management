# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.1 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-27） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做设计时比较过的做法和取舍记在[技术决策记录](../adr/README.md)里，这里不重复。环节的要求见[协作流程](../../../standards/协作流程.md)的 3.3 节，写法见 [feature 开发](../../README.md)。

## 1. 领域模型

### 1.1 涉及的模块

| 模块 | 这次负责什么 | 规格里的来源 |
|---|---|---|
| `bookkeeping` | 资金账户、交易；分类的只读查询（记账表单要用）；余额的计算；记账表单的默认值；清除已删除交易的定时任务；幂等键 | FS-ACT-01 到 04、FS-TXN-01、03、04、06、BR-06、BR-08 |
| `ledger` | F-002 的新功能不改它：复用 `LedgerAccessService` 的权限判定、账本的本位币和启用的币种（只读）。F-001 延后的三件事顺手改在这里（实体取时间的写法、权限判定和账本详情里多余的查询，计划 Task 9） | GR-05、GR-01 到 GR-03 |
| `currency` | 这个模块到现在还没有代码。这次加一个只读的查询：按代码取币种的小数位（`CurrencyQueryService`，读 V0005 已建的 `currencies` 表，M1 里只有人民币一行）。其余随 F-005 | FS-TXN-01 输入字段“金额”；决策 12 |
| `shared` | 不改代码：`Money`（已有）、`UuidV7Generator`、`MicrosecondClock`。账本时区（GR-26）的“今天”在 `bookkeeping` 里算 | — |

`Account` 这个类名指资金账户（CLAUDE.md），放 `bookkeeping/domain`；`account` 包是登录的账号，这次不动。

### 1.2 `bookkeeping`：资金账户

**`Account`（聚合根）**。字段：标识、账本、名称、类型、币种、图标、期初余额（`Money`）、期初日期、信用卡的条款（额度、账单日、还款日、最低还款额比例）、状态、排序、创建人、创建时间、修改时间。账户类别不存，由类型算出。规则都写在它的方法里：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `Account.create(…)` | 校验并保存各字段；状态正常；新建的账户排在最后（`sortOrder` 由应用服务算好传入：账本里现有最大值加 1，没有账户时是 0）；`icon` 为空时按类型填默认的键（3.3 节） | FS-ACT-01 处理逻辑第 1、2 步。类型是信用卡时条款必填，其余类型不能带条款；缺了归 `VALIDATION_FAILED`（2.3 节） |
| `category()` | `CASH` 或 `CREDIT`，由类型决定 | 处理逻辑第 2 步 |
| `isCash()`、`isActive()` | 查询 | — |
| `rename` 等归成一个 `updateDetails(name, icon, sortOrder, terms)` | 改名称、图标、排序、信用卡的条款；已归档的账户也可以改 | 处理逻辑第 3 步 |
| `changeTypeAndCurrency(type, currency, hasTransactions, terms)` | 没有交易时可以改类型（含和信用卡之间）和币种，改成信用卡时条款一起传入（缺了归 `VALIDATION_FAILED`），改出信用卡时条款清空；有交易时，改币种、改成信用卡或者从信用卡改成别的类型抛 `ACT_TYPE_OR_CURRENCY_LOCKED`，现金账户之间改类型（比如储蓄卡改成第三方支付）照常允许 | 处理逻辑第 4、5 步、ACT-R01、ACT-R02。有没有交易由应用服务查了告诉它 |
| `changeOpening(openingBalance, openingDate, today, earliestTransactionDate)` | 改期初余额和期初日期；日期晚于今天抛 `ACT_OPENING_DATE_IN_FUTURE`，晚于最早的一笔交易抛 `ACT_OPENING_DATE_AFTER_TRANSACTIONS`；账户已归档时不能改（传来的值和原有的一样才放行，否则抛 `ACT_ARCHIVED`） | FS-ACT-02 的前置条件（账户状态为正常）、处理逻辑第 2 步、异常第 1 条 |
| `archive()` | 状态改为已归档；信用卡的期初欠款不为 0 时抛 `ACT_CREDIT_OUTSTANDING` | FS-ACT-04。另外两个检查（周期账单或收益计划、贷款还款账户）到对应功能进来时再加参数 |
| `unarchive()` | 状态改回正常 | FS-ACT-04 第 5 步 |

值对象和领域服务：

- `AccountType`：`CASH`、`DEBIT_CARD`、`THIRD_PARTY`、`STORED_VALUE`、`CREDIT_CARD`（接口的值用大写加下划线）。
- `AccountStatus`：`ACTIVE`、`ARCHIVED`。
- `CreditTerms`（值对象）：额度大于 0；账单日、还款日 1 到 28；最低还款额比例大于 0 且不大于 100%，默认 10%。
- `AccountBalanceDomainService`（领域服务，在 `domain/service`，纯函数）：现金账户的余额 = 期初余额 + 收入 − 支出 − 转出 + 转入；信用账户的欠款 = 期初欠款（本 feature 没有让欠款变化的交易，M2 加信用消费、退款、还款的项）。已用额度 = max(欠款, 0)，可用额度 = 额度 − 欠款。
- 名称 1 到 20 个字；账本内不重名由 `accounts` 上的唯一约束保证，违反时转成 `ACT_NAME_DUPLICATE`（和用户名重复的处理一样）。应用服务先查一遍，再在 `save` 外捕获兜底；仓储的 `save` 在 persist 或 merge 之后立即 flush，违例在 `save` 处抛出才接得住（事务在应用服务的方法上，和 `AuthService` 不加事务、内层服务自己提交的分工不同）。
- **时间**：实体里不存时钟，也不在 `@PostLoad` 里自建（F-001 遗留 5 说的就是这个缺陷）。创建时间和修改时间由调用方传入：工厂方法和每个修改方法都带 `now`，创建时两个时间都是 `now`，修改时更新修改时间；`@PrePersist`、`@PostLoad` 只补“已保存”的标记（照 `Session` 的写法），不用它们取时间。应用服务统一取 `Instant.now(clock)`。下面方法表里的签名省略了 `now`，完整的签名见计划 Task 1。`Transaction`（1.3 节）和计划 Task 9 里回改的五个 F-001 实体都是这个写法。
- 领域异常在 `bookkeeping/domain/exception`，每个对应规格里的一条“异常与边界”，错误码见 2.3 节。枚举按模块码分两个：`ACT` 开头的放 `FundAccountErrorCode`，`TXN` 开头的放 `TransactionErrorCode`（`account` 模块里已经有一个 `AccountErrorCode`，同名容易混）。

### 1.3 `bookkeeping`：交易

**`Transaction`（聚合根）**。字段：标识、账本、类型（`INCOME`、`EXPENSE`、`TRANSFER`）、原币金额（`Money`）、汇率、本位币金额、本金金额（可空）、交易日期、分类（收入、支出必填）、资金账户（收入的收款账户、支出的付款账户、转账的转出账户）、转入账户（只有转账有）、备注、来源（这次只有 `MANUAL`；枚举按规格列全，实现时定名并逐个对过规格——执行时补充：手动 `MANUAL`、周期账单 `RECURRING_BILL`、收益入账 `INVESTMENT_INCOME`、保费入账 `INSURANCE_PREMIUM`、贷款登记 `LOAN_REGISTRATION`、借款登记 `BORROWING_REGISTRATION`、导入 `IMPORT`、跨账本往来 `CROSS_LEDGER`、对冲还贷 `LOAN_REPAYMENT_OFFSET`，是接口里 `source` 的值和迁移 V0010 检查约束里的值）、记账人、记账时间、修改时间、删除的时间、删除人。成员档案到 F-004 用新的迁移加列；规格 02 §2.1 里这次同样不建的还有汇率来源、关联对象、收益方式、跨账本关联交易，随各自的功能（F-005、M2、M5）加列（决策 01）。规则：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `Transaction.record(…)` | 记一笔收入或支出：金额大于 0；本金金额等于金额（分类带本金往来标记时）或为空；本位币金额 = 金额 × 汇率，`HALF_UP` 保留两位 | FS-TXN-01 处理逻辑第 2、3、4 步；BR-12；GR-13 |
| `Transaction.transfer(…)` | 记一笔转账：转出和转入不能相同（`TXN_SAME_ACCOUNT`）；没有分类，本金金额为空；同币种时转入金额等于金额 | FS-TXN-03 处理逻辑第 1、4 步 |
| `change(…)` | 改金额、分类、账户（转账是两个账户）、日期、备注；类型不能改（`TXN_TYPE_IMMUTABLE`）；本金金额按新分类的标记重算 | FS-TXN-06 处理逻辑第 1、2 步；FS-TXN-04 第 5 步；TXN-R03 |
| `delete(now, userId)` | 逻辑删除：记删除的时间和删除人 | FS-TXN-06 第 4 步；GR-18 |
| `isDeleted()` | 查询 | — |

跨聚合的规则放在领域服务 **`TransactionPolicyDomainService`**（在 `domain/service`，纯函数，不依赖 Spring）：输入是交易所引用的账户的快照（类型、状态、期初日期、币种、所属账本）和分类的快照（类型、本金往来的标记、状态、所属账本），不满足时抛领域异常。这样规则在领域层，又不用把账户和分类的对象图拉进交易：

| 规则 | 错误码 | 规格 |
|---|---|---|
| 资金账户必须是本账本里状态正常的现金账户 | `TXN_ACCOUNT_NOT_USABLE` | FS-TXN-01 第 1 步、异常第 3 条；FS-TXN-03 异常第 3 条 |
| 分类必须是本账本的、没有隐藏的分类；收入只能选收入类，支出只能选支出类 | `TXN_CATEGORY_NOT_USABLE` | TXN-R02 |
| 交易的币种等于资金账户的币种，小数位不超过币种的规定 | `TXN_AMOUNT_SCALE_EXCEEDED` | FS-TXN-01 输入字段“金额” |
| 交易日期不晚于今天（账本时区） | `TXN_DATE_AFTER_TODAY` | TXN-R01 |
| 交易日期不早于资金账户的期初日期（转账是两个账户） | `TXN_DATE_BEFORE_OPENING` | TXN-R01、FS-ACT-02 第 3 步 |
| 转账的两个账户币种相同 | `TXN_CURRENCY_MISMATCH` | FS-TXN-03（跨币种随 F-005；本 feature 的账本只启用人民币，接口上触发不到） |

两个入口：新建用 `checkForRecord`，所有引用都要满足上表；编辑用 `checkForChange`，“能不能用”（状态、账户的类型、分类的类型和标记）只对**改动了的**账户或分类检查，没有改动的引用只查账本归属和期初日期。所以交易记下之后账户被归档、或者分类被隐藏（F-003），这一笔的金额、日期、备注仍然可以改，账户和分类保持原样（FS-TXN-06 第 1 步“其它字段都可以修改”；FS-TXN-14 恢复时的口径相同）。

“今天”按账本的时区 `Asia/Shanghai` 算（GR-26），用注入的时钟：`LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")))`。

币种的小数位由应用服务从 `currency` 模块的 `CurrencyQueryService` 取（按代码查，决策 12），作为参数传给领域服务，领域服务自己不查库。

余额和“上次使用”都不落库（数据模型 3.6 节第 3 条；决策 02、07），由 `TransactionRepository` 的两个查询算：

- `summarizeByAccount(ledgerId, accountIds)`：按账户分组，汇总没有删除的交易里收入、支出、转出、转入的合计。账户列表一次查询算出所有账户的余额。
- `findLastRecorded(ledgerId, userId, type)`：这个用户在这个账本里最近记的一笔收入或支出，用来给出上次使用的账户和分类；转账没有分类，只给账户。

### 1.4 `bookkeeping`：分类的只读查询、定时任务、幂等

- `CategoryRepository` 加两个只读方法：按账本列出没有隐藏的分类（记账表单的选项）、按账本取一个分类（校验用）。分类的管理接口到 F-003。
- **清除已删除的交易**：`TransactionMaintenanceJobs.purgeDeleted()`，`@Scheduled(cron = "0 7 4 * * *", zone = "Asia/Shanghai")`，物理删除删除时间早于 30 天的交易，分批删。登记到总体架构第 5 章。
- **幂等**（决策 05、06）：领域层只有端口 `IdempotencyGateway`（`tryReserve`、`findStored`、`storeResponse`、`deleteOlderThan`，签名见计划 Task 4），实现在基础设施层的 `JdbcIdempotencyAdapter`（用 `JdbcTemplate`，没有 JPA 的接口），表是 `idempotency_keys`。记一笔和转账的接口要求带 `Idempotency-Key`（接口设计第 6 章）：
  1. 应用服务在业务事务里先插入键的行，用 `INSERT … ON CONFLICT DO NOTHING`（不能“先查再插”：唯一约束的异常会让 PostgreSQL 里的事务作废，后面什么都做不了）。另一个同样的请求同时到来时，它的插入等到第一个事务结束。2026-12-27 在 postgres:18-alpine 上按默认的 `READ COMMITTED` 核实过：事务一插入未提交时，事务二的 `INSERT … ON CONFLICT DO NOTHING` 被挡住，事务一提交后它返回 0 行，同一个事务里随后的 `SELECT` 能读到事务一的行；事务一回滚时事务二插入成功；唯一约束的异常之后，同一个事务里后面的语句不再执行。
  2. 没插进去（键已经存在）：指纹相同就返回第一次的结果。指纹是方法、路径和请求正文规范化之后的 SHA-256（路径里带着账本的标识）：这张表以后给别的接口复用，同一个键用到别的账本或别的接口上，不能被当成重复请求而拿到第一次的结果；不同就抛 `IDEMPOTENCY_KEY_REUSED`（409）。规范化的口径：正文解析成 JSON 的树，对象的键按键名排序（嵌套的也一样）后再序列化，空白和键的顺序不影响指纹，数组的顺序影响；数值的写法不做规范化（Jackson 3.1.9 把小数解析成双精度节点）——`12.50` 和 `12.5` 的指纹相同，`30` 和 `30.00`、`100` 和 `1e2` 的不同（2026-12-27 对着运行的接口用同一个键试过）。前端的金额按字符串原样提交，触发不到这一点。
  3. 业务失败时整个事务回滚，键的行也没了，客户端可以重试。
  4. 第一次的结果（状态码和响应正文）在同一个事务里写回键的行，所以提交了的键一定带着结果。清除超过 24 小时的行并到同一个定时任务里。

### 1.5 并发

余额不落库，没有“同时改余额”的问题。会冲突的是三种情况，都用“先锁账户的行”解决（数据库规范 7.3，决策 04）：记一笔、转账、改交易时，按标识从小到大 `SELECT … FOR UPDATE` 锁涉及的账户；改期初、改类型和币种、归档时也先锁这一行再检查。两种做法都是先拿到账户的锁再做检查，所以互相等得住。交易和账户不加 `version` 列：个人账本只有一个人改，编辑是后写的生效。

### 1.6 业务规则落在哪里

| 规则 | 落在哪 |
|---|---|
| FS-ACT-01 的类型决定类别、信用卡的条款、重名 | `Account.create`、`CreditTerms`、`accounts` 的唯一约束 |
| FS-ACT-01 有交易之后不能改币种和类型 | `Account.changeTypeAndCurrency`，有没有交易由应用服务查 |
| FS-ACT-02 期初余额和期初日期、交易不早于期初日期 | `Account.changeOpening`、`TransactionPolicyDomainService` |
| BR-06、BR-07 余额 | `AccountBalanceDomainService` + `TransactionRepository.summarizeByAccount` |
| FS-ACT-03 信用卡的已用额度和可用额度 | `AccountBalanceDomainService` |
| FS-ACT-04 归档的条件 | `Account.archive` |
| FS-TXN-01、FS-TXN-03 的字段规则 | `Transaction.record`、`Transaction.transfer`、`TransactionPolicyDomainService` |
| GR-10、FS-TXN-04 本金金额 | `Transaction` 的工厂方法和 `change` |
| TXN-R03 类型不能改 | `Transaction.change` |
| GR-18 逻辑删除、30 天后清除 | `Transaction.delete`、`TransactionMaintenanceJobs` |
| GR-05、GR-02、GR-03 权限 | `LedgerAccessService`（`ledger` 模块）每个接口都判；仓储方法都带账本的标识；复合外键 |
| GR-26 账本的时区 | `TransactionPolicyDomainService`、定时任务的 `zone` |

### 1.7 包结构

```text
bookkeeping/
├── api/            AccountController、TransactionController、CategoryController、
│                   RawBodyCachingAdvice（记一笔的原始正文留给指纹）、RecordRawBody
├── application/    AccountService、TransactionService、TransactionDefaultsService、
│                   TransactionMaintenanceJobs（清除已删除的交易和过期的幂等键）、dto/（含 RecordTransactionResult）
├── domain/         Account、CreditTerms、Transaction、AccountType、AccountStatus、
│                   TransactionType、TransactionSource、Category（已有）、*Repository、
│                   IdempotencyGateway、RequestFingerprint、exception/
│   └── service/    TransactionPolicyDomainService、AccountBalanceDomainService
└── infrastructure/
    ├── persistence/   Jpa*、*RepositoryImpl、JdbcIdempotencyAdapter、JacksonRequestFingerprint、事务汇总的查询
    └── （没有别的）
currency/           这次只有只读查询：application/CurrencyQueryService、domain/Currency、CurrencyRepository、
                    infrastructure/persistence/JpaCurrencies、CurrencyRepositoryImpl
config/             DomainConfig 里多装配两个领域服务
```

## 2. 接口

基地址 `/api/v1`，账本下的资源把账本的标识放在路径里（接口设计 2.1 节第 3 条）。都要登录、不在“必须先改密码”的状态。小数一律是字符串。账本的标识只从路径里取。

### 2.1 资金账户

| 方法 | 路径（都在 `/ledgers/{ledgerId}` 下） | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/accounts` | `READ` | 查询参数 `includeArchived`（默认 `false`） | 200：`{ items: [账户], totals: { cashBalance, creditOutstanding } }`。按 `sortOrder` 升序、创建时间升序、标识升序 | `FORBIDDEN` |
| `POST` | `/accounts` | `MANAGE_ACCOUNT` | `{ name, type?（缺省 `DEBIT_CARD`）, currency?, icon?, openingBalance?, openingDate?, creditLimit?, statementDay?, dueDay?, minPaymentRatio? }` | 201：账户。新建的账户排在最后 | `ACT_NAME_DUPLICATE`、`ACT_CURRENCY_NOT_ENABLED`；格式的问题和条件必填走 `VALIDATION_FAILED` |
| `GET` | `/accounts/{accountId}` | `READ` | 无 | 200：账户 | `FORBIDDEN`、`NOT_FOUND` |
| `PUT` | `/accounts/{accountId}` | `MANAGE_ACCOUNT` | 同新建，多一个 `sortOrder`；类型和币种必填（不改就是原值） | 200：账户 | 同上，加 `ACT_TYPE_OR_CURRENCY_LOCKED`、`ACT_OPENING_DATE_IN_FUTURE`、`ACT_OPENING_DATE_AFTER_TRANSACTIONS`、`ACT_ARCHIVED` |
| `POST` | `/accounts/{accountId}/archive` | `MANAGE_ACCOUNT` | 无 | 204 | `ACT_CREDIT_OUTSTANDING`、`NOT_FOUND` |
| `POST` | `/accounts/{accountId}/unarchive` | `MANAGE_ACCOUNT` | 无 | 204 | `NOT_FOUND` |

账户对象：`{ id, ledgerId, name, type, category, currency, icon, openingBalance, openingDate, creditLimit, statementDay, dueDay, minPaymentRatio, status, sortOrder, hasTransactions, balance, outstanding, usedCredit, availableCredit, createdAt, updatedAt }`。`category` 是 `CASH` 或 `CREDIT`；信用卡的四个条款和 `outstanding`、`usedCredit`、`availableCredit` 只在信用卡上有，其余账户上是 `null`（响应里带 `null`，类型里标可空）；`balance` 只在现金账户上有。`hasTransactions` 告诉编辑页能不能改类型和币种。`totals` 的两项是账本里全部账户（含已归档）的合计，都是十进制的字符串。

### 2.2 交易

| 方法 | 路径（都在 `/ledgers/{ledgerId}` 下） | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/transactions` | `READ` | 查询参数：`page`、`pageSize`（默认 20，最大 100）、`accountId`（点开账户时带） | 200：`{ items: [交易], page, pageSize, total }`。按交易日期倒序、记账时间倒序、标识倒序 | `FORBIDDEN` |
| `POST` | `/transactions` | `RECORD_TRANSACTION` | 请求头 `Idempotency-Key`（必填，UUID）。收入、支出：`{ type, amount, accountId, categoryId, transactionDate, note? }`；转账：`{ type: "TRANSFER", amount, fromAccountId, toAccountId, transactionDate, note? }` | 201：交易。带过幂等键的重复请求返回第一次的结果 | `IDEMPOTENCY_KEY_REUSED`（409）、`TXN_ACCOUNT_NOT_USABLE`、`TXN_CATEGORY_NOT_USABLE`、`TXN_SAME_ACCOUNT`、`TXN_CURRENCY_MISMATCH`、`TXN_AMOUNT_SCALE_EXCEEDED`、`TXN_DATE_AFTER_TODAY`、`TXN_DATE_BEFORE_OPENING`；没带幂等键、金额不是正数、缺字段走 `VALIDATION_FAILED` |
| `GET` | `/transactions/{transactionId}` | `READ` | 无 | 200：交易。已删除的和不存在的一样是 404 | `FORBIDDEN`、`NOT_FOUND` |
| `PUT` | `/transactions/{transactionId}` | `MODIFY_TRANSACTION` | 同新建（类型必须和原来一样） | 200：交易 | 同新建（去掉幂等的两条），加 `TXN_TYPE_IMMUTABLE`、`NOT_FOUND` |
| `DELETE` | `/transactions/{transactionId}` | `MODIFY_TRANSACTION` | 无 | 204。逻辑删除 | `NOT_FOUND` |
| `GET` | `/categories` | `READ` | 无 | 200：`{ items: [{ id, type, parentId, name, icon, isPassiveIncome, isPrincipalFlow, sortOrder }] }`，只有没有隐藏的 | `FORBIDDEN` |
| `GET` | `/transaction-defaults` | `READ` | 无 | 200：`{ expense: { accountId, categoryId }, income: { accountId, categoryId }, transfer: { accountId } }`。每一项先取上次使用的（决策 07）；上次使用的账户现在不能用（已归档）、或者还没有记录时，账户退到排序最前的正常现金账户，分类是 `null`；账本里没有可用的现金账户时账户也是 `null` | `FORBIDDEN` |

交易对象：`{ id, ledgerId, type, amount, currency, exchangeRate, baseAmount, principalAmount, transactionDate, accountId, accountName, toAccountId, toAccountName, categoryId, categoryName, isPrincipalFlow, note, source, createdAt, updatedAt }`。列表和详情都要显示账户名和分类名，所以响应里带上，免得前端再查；`toAccountId`、`toAccountName`、`categoryId`、`categoryName` 在不是那一种类型时是 `null`。`principalAmount` 为空表示不是本金往来。

### 2.3 业务规则的错误码

都是 422，除了标了 403、404、409 的。

| 错误码 | 给人看的说明 | 规格 |
|---|---|---|
| `ACT_NAME_DUPLICATE` | 这个名称已经有账户在用了 | FS-ACT-01 异常第 1 条 |
| `ACT_CURRENCY_NOT_ENABLED` | 账本还没有启用这个币种 | FS-ACT-01 输入字段“币种” |
| `ACT_TYPE_OR_CURRENCY_LOCKED` | 这个账户已经有交易，不能再改币种，也不能改成或改出信用卡 | FS-ACT-01 处理逻辑第 4、5 步 |
| `ACT_OPENING_DATE_IN_FUTURE` | 期初日期不能晚于今天 | FS-ACT-02 输入字段“期初日期” |
| `ACT_OPENING_DATE_AFTER_TRANSACTIONS` | 期初日期不能晚于已有的交易 | FS-ACT-02 异常第 1 条。`details` 里列出受影响的交易（日期、金额、分类），最多 5 条 |
| `ACT_ARCHIVED` | 账户已归档，先取消归档再改期初 | FS-ACT-02 的前置条件 |
| `ACT_CREDIT_OUTSTANDING` | 这张信用卡还有欠款，结清之后才能归档 | FS-ACT-04 处理逻辑第 2 步 |
| `TXN_ACCOUNT_NOT_USABLE` | 要选本账本里状态正常的现金账户 | FS-TXN-01 第 1 步、异常第 3 条；FS-TXN-03 异常第 3 条 |
| `TXN_CATEGORY_NOT_USABLE` | 分类和交易的类型对不上，或者已经隐藏了 | TXN-R02；FS-TXN-01 输入字段“分类” |
| `TXN_SAME_ACCOUNT` | 转出和转入不能是同一个账户 | FS-TXN-03 异常第 1 条 |
| `TXN_CURRENCY_MISMATCH` | 转账的两个账户币种不一样 | FS-TXN-03（跨币种随 F-005） |
| `TXN_AMOUNT_SCALE_EXCEEDED` | 金额的小数位超过了币种的规定 | FS-TXN-01 输入字段“金额” |
| `TXN_DATE_AFTER_TODAY` | 交易日期不能晚于今天 | TXN-R01 |
| `TXN_DATE_BEFORE_OPENING` | 交易日期不能早于账户的期初日期 | TXN-R01、FS-ACT-02 第 3 步 |
| `TXN_TYPE_IMMUTABLE` | 交易的类型不能修改 | TXN-R03 |
| `IDEMPOTENCY_KEY_REUSED` | 这个请求之前提交过，内容不一样 | 409。接口设计第 6 章 |
| `NOT_FOUND` | 没有这一项 | 404 |
| `FORBIDDEN` | 没有权限做这个操作 | 403。接口设计 4.3 节 |

名称的长度、金额不是正数、日期缺字段这些格式问题，响应是 `VALIDATION_FAILED`，`details` 里每一项写明字段和原因，`code` 用约束的名字（`NOT_BLANK`、`SIZE`、`POSITIVE`、`NOT_NULL`，和 F-001 一致）。条件必填（信用卡要有额度、账单日和还款日；转账要有两个账户；收入支出要有分类）和缺幂等键也归到 `VALIDATION_FAILED`，`details` 里每一项的 `field` 是缺的字段、`code` 是 `REQUIRED`（和口令不合规则时由领域层抛 `VALIDATION_FAILED` 带明细的写法一样）。同为“缺了必填项”只用这一种响应，不另设业务码。类型用不到的引用字段带了也拒（新建和编辑相同：收入、支出带 `fromAccountId` 或 `toAccountId`，转账带 `accountId` 或 `categoryId`），同样是 `VALIDATION_FAILED`，`field` 是多带的那个、`code` 是 `UNEXPECTED`（和“不是信用卡却带了条款”同一个码）；小数超出列的精度时在接口边缘拦下，`code` 是 `DIGITS`——期初余额、额度整数部分最多 15 位、小数部分最多 4 位，最低还款额比例小数部分最多 6 位，交易的金额只限整数部分 15 位（小数位仍由领域服务按币种核，是 `TXN_AMOUNT_SCALE_EXCEEDED`）。这两条是整条分支评审之后补的（2026-12-27，对着运行的接口试出来的）：之前多余的字段被静默丢掉，整数部分超位的金额一个是 500、一个被翻成“名称重复”，小数位超位的被数据库悄悄舍入、返回的和存下的不一致。正文里的小数、日期解析不了时是 400 `BAD_REQUEST`（现有的处理，和 F-001 相同）。

### 2.4 认证、授权和跨站请求伪造

不改过滤链。新接口都在 `/api/v1/ledgers/**` 下：没登录由 `SessionAuthenticationFilter` 和授权规则返回 401；处在“必须先改密码”的状态时由 `PasswordChangeRequiredFilter` 返回 403；写接口的同源校验和“只接受 JSON”由 `SameOriginRequestFilter` 做。已登录的接口不限流（安全设计第 11 章，这个 feature 的设计不要求）。

### 2.5 每个接口的权限和账本隔离

| 接口 | 怎么校验权限 | 怎么保证不越界 |
|---|---|---|
| `GET /accounts`、`GET /transactions`、`GET /categories`、`GET /transaction-defaults` | `requireAccess(userId, ledgerId, READ)` | 只按路径里的账本查；仓储方法都带账本的标识 |
| `POST /accounts` | `MANAGE_ACCOUNT` | 账本的标识取路径里的，不信正文；币种要是这个账本启用的 |
| `GET`、`PUT`、`archive`、`unarchive` 一个账户 | 同上（读是 `READ`） | 查询条件带账本的标识和账户的标识；账户不在路径里的账本时返回 404，响应里没有数据 |
| `POST /transactions` | `RECORD_TRANSACTION` | 账本取路径里的；账户和分类必须属于这个账本（领域服务比对快照里的账本）；数据库再用复合外键兜底 |
| `GET`、`PUT`、`DELETE` 一个交易 | 读 `READ`，写 `MODIFY_TRANSACTION` | 查询条件带账本的标识和交易的标识；不在的返回 404 |

权限的枚举 `LedgerPermission` 在 `ledger.domain`，`bookkeeping` 的应用服务不能引用它（架构规则：模块只对外暴露应用层）。所以每一档权限在 `LedgerAccessService` 上固定一个方法：读 `requireRead`，管理账户 `requireManageAccount`，记一笔 `requireRecordTransaction`，改和删流水 `requireModifyTransaction`；表里写的 `requireAccess(…)` 只在 `ledger` 模块内部用。

个人账本只有所有者有角色（`OWNER`），别的用户请求这些接口都是 403，响应里没有任何数据。测试规范第 2 章要求的四种用例每个接口都有。

## 3. 数据

迁移放在 `services/api/src/main/resources/db/migration`，序号从 `V0009` 开始，文件开头的注释写明属于 F-002。每张表都有 `id`（`uuid`，UUIDv7）、`created_at`、`updated_at`，下面不再重复。

### 3.1 迁移文件

| 文件 | 建什么 |
|---|---|
| `V0009__create_accounts.sql` | `accounts` |
| `V0010__create_transactions.sql` | `transactions` |
| `V0011__create_idempotency_keys.sql` | `idempotency_keys` |

### 3.2 各表

**`accounts`**：`ledger_id`（外键到 `ledgers`，`ix_accounts_ledger_id`）；`name varchar(20)`；`type text` 加 `CHECK`（五个取值）；`currency_code varchar(3)`（外键到 `currencies.code`，`ix_accounts_currency_code`）；`icon varchar(64)` 非空（预置图标集里的键）；`opening_balance numeric(19,4)`；`opening_date date`；`credit_limit numeric(19,4)` 可空；`statement_day smallint` 可空；`due_day smallint` 可空；`min_payment_ratio numeric(9,6)` 可空；`status text` 加 `CHECK`（`ACTIVE`、`ARCHIVED`）；`sort_order integer`；`created_by uuid` 可空（外键到 `users`，`ix_accounts_created_by`；系统生成的示例账本为空）。约束：

- `UNIQUE (id, ledger_id)`，交易用复合外键 `(account_id, ledger_id)` 引用它（数据库规范 3.3）。
- `ux_accounts_ledger_id_name (ledger_id, name)`：账本内不重名，含已归档的。
- `ck_accounts_credit_terms`：类型是信用卡时四个条款都非空，其余类型都为空。
- `ck_accounts_credit_limit`（大于 0）、`ck_accounts_statement_day`、`ck_accounts_due_day`（1 到 28）、`ck_accounts_min_payment_ratio`（大于 0 且不大于 1）。

**`transactions`**：`ledger_id`（外键，`ix_transactions_ledger_id_transaction_date`：列表按账本和日期查）；`type text` 加 `CHECK`；`amount numeric(19,4)`；`currency_code varchar(3)`（外键，`ix_transactions_currency_code`）；`exchange_rate numeric(24,10)`；`base_amount numeric(19,2)`；`principal_amount numeric(19,4)` 可空（不是本金往来时为空）；`transaction_date date`；`category_id uuid` 可空（转账时为空）；`account_id uuid`（收入的收款账户、支出的付款账户、转账的转出账户）；`to_account_id uuid` 可空（只有转账有）；`note varchar(200)` 可空；`source text` 加 `CHECK`（规格里的九个取值）；`created_by uuid` 可空（记账人；系统生成的交易为空；外键到 `users`，`ix_transactions_created_by`）；`deleted_at timestamptz` 可空、`deleted_by uuid` 可空（逻辑删除时才有，外键到 `users`，`ix_transactions_deleted_by`）。约束和索引：

- `fk_transactions_account_ledger FOREIGN KEY (account_id, ledger_id) REFERENCES accounts (id, ledger_id)`，靠 `ix_transactions_account_id`；转入账户同样：`fk_transactions_to_account_ledger FOREIGN KEY (to_account_id, ledger_id)`，靠 `ix_transactions_to_account_id`。
- `fk_transactions_category_ledger FOREIGN KEY (category_id, ledger_id) REFERENCES categories (id, ledger_id)`，靠 `ix_transactions_category_id`。分类的复合外键到 F-003 做分类管理（隐藏、合并）之前不会被违反。
- `UNIQUE (id, ledger_id)`：以后退款、报销、跨账本往来关联交易时用。
- `ck_transactions_amount`（大于 0）、`ck_transactions_exchange_rate`（大于 0）、`ck_transactions_principal`（本金金额不大于金额）。
- `ck_transactions_by_type`：转账时 `to_account_id` 非空、`category_id` 和 `principal_amount` 为空；收入和支出时相反。
- `ck_transactions_deleted`：`deleted_at` 和 `deleted_by` 同时为空或同时非空。
- `ix_transactions_deleted_at`：清除任务按它找。

**`idempotency_keys`**（用户级的表，归属用户）：`user_id`（外键到 `users`）；`idempotency_key varchar(64)`；`request_fingerprint varchar(64)`（方法、路径和请求正文规范化之后的 SHA-256）；`response_status integer` 可空、`response_body jsonb` 可空（第一次的结果，处理完才有）；`created_at` 就是发生的时间，`ix_idempotency_keys_created_at`（清除时按它删）。`ux_idempotency_keys_user_id_key (user_id, idempotency_key)` 唯一。

### 3.3 预置数据

没有新的预置数据。预置图标集是前端代码里的常量，不进数据库；服务端只认键，其中按类型的默认键是 `cash`、`debit-card`、`third-party`、`stored-value`、`credit-card`（类型名转小写、下划线变连字符），`Account.create` 在 `icon` 为空时按这个规则填，所以 `icon` 的列保持非空、接口的调用方不带图标也能建账户。

## 4. 页面与交互

### 4.1 路由

| 路由 | 页面 | 渲染 |
|---|---|---|
| `/` | 首页：账本的名称等（已有）、两项合计、账户列表、记一笔和转账的入口 | 服务端组件取数 |
| `/accounts` | 账户管理：正常的账户、已归档的账户 | 服务端组件取数 |
| `/accounts/new` | 添加账户 | 服务端组件取默认值，表单是客户端组件 |
| `/accounts/{accountId}/edit` | 编辑账户 | 同上 |
| `/transactions` | 流水列表（可以带 `?accountId=` 看一个账户的流水） | 服务端组件取数，分页是客户端组件 |
| `/transactions/new` | 记一笔，`?type=expense`（默认）或 `income` | 服务端组件取选项，表单是客户端组件 |
| `/transfers/new` | 转账 | 同上 |
| `/transactions/{transactionId}` | 一笔流水的详情、编辑和删除 | 同上 |

都要登录，都在应用外壳里。页面内容放 `src/features/` 下新的两个目录：`accounts`（列表、表单）和 `transactions`（列表、记一笔、转账、详情）。首页的概览在 `features/ledger` 里改。外壳的导航加“流水”和“账户”。

### 4.2 各页面和各种状态

| 页面 | 内容 | 状态 |
|---|---|---|
| 首页 | 账本的名称、类型、本位币（已有）；现金账户余额合计、信用账户欠款合计；账户列表（图标、名称、类型、余额；信用卡是欠款、已用额度、可用额度）；按钮：记一笔、转账、管理账户、全部流水 | 没有账户时提示“先添加资金账户”，带添加的按钮，这时不显示合计；账户都在、只是都已归档时提示“没有状态正常的资金账户”，同样带添加的按钮、不显示合计（首页取账户时带上已归档的，列表和合计只用状态正常的）；现金账户余额为负标红，合计下方提示“有账户的余额为负”；信用卡超限提示“已超限”；取数失败由根级的错误页接住 |
| 账户管理 | 正常的账户（同首页的列表，每项可以编辑、归档）；已归档的一栏（折叠，每项可以取消归档、看流水；不提供编辑，要改名称先取消归档——接口本身允许）；“添加账户” | 归档信用卡失败时显示接口的说明 |
| 添加、编辑账户 | 名称、类型（有交易时不能改成或改出信用卡）、币种（账本启用的币种；有交易时禁用）、图标（从预置的图标集里选）、期初余额、期初日期（账户已归档时这两项只读）、排序；类型是信用卡时多出额度、账单日、还款日、最低还款额比例 | 提交时按钮转圈并禁用；字段级的错误落在输入框下；`ACT_OPENING_DATE_AFTER_TRANSACTIONS` 的受影响交易显示在表单上方；成功后回到账户管理 |
| 流水列表 | 每页 50 条；每行：日期、类型、分类（转账显示“账户 A → 账户 B”）、账户、金额（收入是正数绿色，支出和转出是负数，转入的那一行也在）、备注、“本金”标记；点一行进详情 | 空列表提示“还没有流水”，带记一笔的入口；翻页 |
| 记一笔 | 支出或收入的切换、金额、分类（按类型列出一级的分类，可以展开下级）、资金账户（只列正常的现金账户）、日期（默认今天）、备注 | 账户和分类默认选上次使用的；提交带 `Idempotency-Key`（每次进入表单生成一个，提交失败留在表单时不变）；保存后回到首页或来之前的页面，余额已更新；余额为负时保存成功并提示 |
| 转账 | 转出账户、转入账户（只列正常的现金账户）、金额、日期、备注；同币种时不显示转入金额 | 同上 |
| 流水详情 | 这一笔的字段；编辑（类型不能改）和删除（要确认） | 保存后回到流水列表；删除后这一笔从列表消失 |

### 4.3 数据怎么取、怎么改

- 列表和详情在服务端组件里用 `serverRequest` 取（和 F-001 的首页一致），按请求实时取，不用浏览器里的存储。
- 表单是客户端组件，用 `apiClient` 提交；成功后 `router.refresh()` 让服务端组件重新取数。流水列表的分页用查询参数（`?page=`），也是服务端取数。
- 记账表单的选项（账户、分类、默认值）在服务端组件里并行取三个接口，作为属性交给表单。
- **金额**：输入框用文本框，校验 `^\d{1,15}(\.\d{1,2})?$`（人民币两位小数），提交时原样作为字符串；编辑已有的一笔或一个账户时，接口读出来的金额带着数据库列的小数位（例如 `"12.5000"`、`"1000.0000"`），预填进输入框之前先去掉末尾多余的 0（`src/lib/amount-rules.ts` 的 `plainAmount`），不然会被这里的规则拦下；显示用公共的 `format-amount.ts`（`decimal.js` 转成千分位、保留两位，解析不了的显示占位符；不加币种的符号——币种随多币种（F-005）才有，到时再加）。合计不在前端算，用接口给的 `totals`。
- **图标**：预置的图标集是前端的一个常量表（键到组件库图标的映射）；五个默认键的名字见 3.3 节，每种类型下其余可选的键在实现时定、写进这个常量表；接口只存键，新建时不带 `icon` 由服务端填默认的键，前端只在表单里做预览时按同一个规则取。组件库 antd 6.7.5 自己依赖 `@ant-design/icons` 6.3.4（2026-08-31 发布，MIT），但它不是前端的直接依赖，从 `apps/web` 解析不到（2026-12-27 核实）；要把它显式加进 `package.json`，版本钉在 6.3.4，和组件库解析到的是同一份，不会多装。
- **日期的“今天”**：按账本的时区（`Asia/Shanghai`）算，不在浏览器里用本机的日期，出差时才不会记错天。

## 5. 横切的技术事项

| 事项 | 做法 |
|---|---|
| 定时任务 | `TransactionMaintenanceJobs`：每天凌晨（`Asia/Shanghai`）清除删除满 30 天的交易和超过 24 小时的幂等键。调度线程池保持 2 个。登记到总体架构第 5 章 |
| OpenAPI 文件 | 新增 13 个接口，`./gradlew exportOpenApi` 重新导出；前端 `pnpm gen:api` 重新生成类型 |
| 契约测试 | `OpenApiContractTest` 的接口清单加上这 13 个；`expected-columns.csv`、`expected-indexes.csv` 加三张表 |
| 测试用的数据 | `TestAccounts` 建的账号自带个人账本和预置分类；加建账户、记一笔的辅助方法（直接走仓储，不经接口），供接口服务的集成测试用。端到端测试的辅助方法在前端的 `e2e/support.ts`（经接口建账户） |
| 端到端 | 新增操作流程 F-01 后半、F-03、F-04 的用例，本机跑生产构建加 jar 就能执行；F-01 后半标 `@smoke` |
| 配置 | 没有新的配置项 |

## 6. 对全局设计的影响

下面是技术文档和规范要跟着改的地方。它们是已确认的文档，产品负责人已在 2026-12-27 同意这份清单，随这个 feature 一起改（计划 Task 16），改动记入问题与澄清记录。

| 文档 | 改什么 |
|---|---|
| 总体架构 | 3.3 节写明 `currency` 模块这次只有一个只读查询；3.8 节 `shared` 不变；第 5 章的定时任务表登记清除任务；3.7 节“记一笔”的走法按实现核对 |
| 数据模型 | 3.4 节用户级的表加上 `idempotency_keys`；3.7 节写明交易的逻辑删除另带 `deleted_by`；3.9 节写明账户和交易在个人账本下用行锁、不加 `version`（F-004 再评估，决策 04）；第 4 章后面的说明加上这张表；第 5 章的索引登记 F-002 涉及的表 |
| 接口契约 | 第 3 章补上 F-002 的接口；第 5 章的索引登记 F-002 |
| 安全设计 | 第 11 章写明已登录的记账接口不限流、靠幂等键防重复；第 5 章补复合外键用在交易上的例子 |
| 技术选型记录 | T-22（组件库）补一句：图标用组件库带的 `@ant-design/icons` 6.3.4，是前端的直接依赖 |
| 代码规范（前端部分） | 4.5 节补金额的输入和显示的做法（文本框加公共的格式化函数） |
| 两个代码库的 README、CLAUDE.md | 目录、命令和“还没有资金账户”的说法跟着实现更新 |

没有涉及接口的删除或不兼容的变更；迁移全是新建表。F-001 合并之后列出的 45 条文档更正不在本表里，产品负责人已另行确认，由单独的提交处理。
