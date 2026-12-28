# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.7 |
| 日期 | 2026-12-29 |
| 状态 | 已通过（2026-12-27） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做设计时比较过的做法和取舍记在[技术决策记录](../adr/README.md)里，这里不重复。

## 1. 领域模型

### 1.1 涉及的模块

| 模块 | 这次做什么 |
|---|---|
| `bookkeeping` | 分类的聚合补上修改的方法，新增分类的领域服务和应用服务；标签是新聚合；交易的仓储补上查找、合并和重算的批量更新 |
| `ledger` | `LedgerAccessService` 加一档 `requireManageCategory`（权限 `MANAGE_CATEGORY` 已在 `LedgerPermission` 里，个人账本的所有者有这一档） |

`currency` 和 `shared` 不动。

### 1.2 `bookkeeping`：分类

`Category` 现在只有从预置分类复制的工厂，没有修改的方法。这次加上：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `Category.create(id, ledgerId, type, name, parentId, icon, passiveIncome, principalFlow, createdBy, sortOrder, now)` | 新增一个自定义分类：预置标记为假，状态正常，创建人是当前的用户 | FS-TXN-02 处理逻辑第 2 步；名称去掉首尾空白后 1 到 10 个字；支出分类不能带被动收入标记 |
| `change(parentId, sortOrder, name, icon, passiveIncome, principalFlow, now)` | 改名称、图标、父分类和两个标记；类型和状态不改；排序值由应用服务算好传进来（换了父分类就排新父分类的最后） | FS-TXN-02 处理逻辑第 3 步；SET-R01 |
| `hide(now)`、`unhide(now)` | 状态在正常和已隐藏之间切换；已经是目标状态时不做任何事 | FS-TXN-02 处理逻辑第 4 步；FS-SET-02 第 5 步 |

只看一个分类判不了的规则放在领域服务 `CategoryPolicyDomainService` 里，做法照 `TransactionPolicyDomainService`：账本的分类由应用服务一次读出来，整份传进来，不在领域服务里查库。

| 方法 | 检查什么 | 不满足时 |
|---|---|---|
| `checkParent(category, newParentId, categories)` | 父分类在这个账本里、类型和本分类一致、状态是正常的（决策 17）；不是本分类自己或它的下级；挂上去之后不超过三级 | `CAT_PARENT_NOT_USABLE`、`CAT_PARENT_CYCLE`、`CAT_DEPTH_EXCEEDED` |
| `checkName(category, categories)` | 同一个父分类下不重名，不分状态 | `CAT_NAME_DUPLICATE` |
| `checkNoActiveChildren(category, categories)` | 隐藏和合并之前：没有状态正常的下级 | `CAT_HAS_CHILDREN` |
| `checkNoChildren(category, categories)` | 删除之前：没有下级 | `CAT_HAS_CHILDREN` |
| `checkParentActive(category, categories)` | 取消隐藏之前：父分类是状态正常的（一级分类不看） | `CAT_PARENT_HIDDEN` |
| `checkMergeTarget(source, target, categories)` | 合并的目标在这个账本里、类型一致、状态正常，不是来源自己或它的下级 | `CAT_MERGE_TARGET_INVALID` |
| `withDescendants(selected, categories)` | 流水筛选时把选中的分类展开成它和它的全部下级，已隐藏的下级也算 | — |
| `depthOf(categoryId, categoriesById)`、`nextSortOrder(siblings)` | 一个分类在第几级（一级是 1）；同一个父分类下现有排序的最大值加 1，没有时是 1 | — |

应用服务 `CategoryService`（每个公开方法第一行是权限判定，事务的边界在公开方法上）：

| 方法 | 编排 |
|---|---|
| `create(userId, ledgerId, request)` | `requireManageCategory`；类型用不到的被动收入标记为真时拒绝（`VALIDATION_FAILED` 的 `UNEXPECTED`，照 F-002 设计 2.3 节的做法）；有父分类时先锁它的行再读；`checkParent`、`checkName`；排序取 `nextSortOrder`；保存 |
| `update(userId, ledgerId, categoryId, request)` | 锁本分类（换了父分类时连同新的父分类，按标识排序）；不看状态，已隐藏的也能编辑；`checkParent`、`checkName`；`change`；保存；本金往来标记变了之后调交易的批量更新（1.4 节）重算名下交易的本金金额 |
| `hide(…)`、`unhide(…)` | 锁本分类；`checkNoActiveChildren` 或 `checkParentActive`；`hide` 或 `unhide`；保存 |
| `merge(userId, ledgerId, categoryId, request)` | 锁来源和目标（按标识排序）；`checkNoActiveChildren`（来源）、`checkMergeTarget`；先把来源名下的交易改归目标，再按目标的标记重算它们的本金金额，最后把来源隐藏；保存 |
| `delete(userId, ledgerId, categoryId)` | 锁本分类；预置的、有下级的、有交易的（含已删除未清除的）拒绝；删除 |

`CategoryRepository` 加：`save`（单个）、`findAllForUpdate(ledgerId, ids)`（写锁，照 `AccountRepository.findAllForUpdate`）、`delete`。现有的排序加标识做兜底（排序值相同时结果稳定）。

### 1.3 `bookkeeping`：标签

标签是新聚合 `Tag`：归属的账本、名称、创建人、创建时间和修改时间。

| 方法 | 做什么 | 规则 |
|---|---|---|
| `Tag.create(id, ledgerId, name, createdBy, now)` | 新增 | 名称去掉首尾空白后 1 到 20 个字 |
| `rename(name, now)` | 改名 | 同上 |

`TagService`（每个公开方法第一行是权限判定）：`list`、`create`、`rename`、`delete`。重名是 `TAG_NAME_DUPLICATE`；一个账本满了 50 个再新增是 `TAG_LIMIT_EXCEEDED`；标识不在路径里的账本时返回 404。M1 里没有交易引用标签，删除是物理删除（决策 10）。`TagRepository`：`findByLedgerId`（按名称排）、`findByLedgerIdAndId`（改名和删除时按账本和标识读一条）、`findByLedgerIdAndName`、`countByLedgerId`、`save`、`delete`。

### 1.4 `bookkeeping`：流水的查找和本金金额的重算

查找的条件是领域里的一个值对象：

```java
/** 流水查找的条件（FS-TXN-05）：每一项都可以为空，为空是不筛。 */
public record TransactionFilter(
    Set<UUID> accountIds,      // 转出或转入是这些账户的
    Set<UUID> categoryIds,     // 应用服务已经展开成含下级的
    Set<TransactionType> types,
    String keyword,            // 已去掉首尾空白并转成小写；用作 like 的模式
    LocalDate dateFrom, LocalDate dateTo,
    BigDecimal amountMin, BigDecimal amountMax,
    Boolean principal) {}      // null 全部；true 只看本金往来；false 只看不是本金往来的
```

`TransactionRepository` 加：

```java
/** 流水查找的一页和合计（FS-TXN-05）：不含已删除的；排序和翻页照 findAllByLedgerId；合计按同样的条件算。 */
TransactionSearchPage search(UUID ledgerId, TransactionFilter filter, int page, int pageSize);

/** 把 from 名下的交易全部改归 to（合并分类），含已删除未清除的；返回改了几笔。 */
int recategorize(UUID ledgerId, UUID fromCategoryId, UUID toCategoryId);

/** 把 category 名下交易的本金金额置成等于金额 / 置空（改了本金往来标记、合并之后），含已删除未清除的；返回几笔。 */
int applyPrincipalAmount(UUID ledgerId, UUID categoryId);
int clearPrincipalAmount(UUID ledgerId, UUID categoryId);

/** 这个分类名下有没有交易，含已删除未清除的（删除分类之前）。 */
boolean existsByCategory(UUID ledgerId, UUID categoryId);
```

`TransactionSearchPage(List<Transaction> items, long total, BigDecimal incomeTotal, BigDecimal expenseTotal)`。

| 条件 | 怎么写 |
|---|---|
| 账本、未删除 | 照旧 |
| 账户 | `account_id in (…)` 或 `to_account_id in (…)` |
| 分类 | `category_id in (…)`；选了分类时转账（没有分类）自然不在结果里 |
| 类型 | `type in (…)` |
| 关键词 | 备注的包含，或者分类名称的包含，或者转出、转入账户名称的包含；都转小写后比；用户输入里的 `%`、`_`、`\` 当普通字符（转义） |
| 日期 | `transaction_date` 的闭区间 |
| 金额 | `amount`（原币金额）的闭区间 |
| 本金往来 | 只看有的：`principal_amount is not null`；只看没有的：`is null` |

原来的 `findAllByLedgerId`（只带账户筛选的列表）由 `search` 取代，连同 `LIST_CONDITIONS`、`selectPage`、`countPage` 一起删掉。一页照 F-002 的做法返回聚合；总数和合计是一条专门的聚合查询：`count(*)`、收入的 `sum(base_amount)`、支出的 `sum(base_amount)`，转账不计，没有时是 0（决策 02）。三条查询共用同一组条件，在仓储的实现里用 Criteria 拼（决策 01），条件为空的项不出现在 SQL 里。

分类含下级的展开在应用服务里做（决策 03）：`TransactionService.list` 本来就把账本的分类一次读出来给响应填名称，`withDescendants` 在这份列表上展开。选了别的账本的分类标识时展开后只有它自己，结果为空，不报错。

记账和编辑流水时对引用的分类加锁：`TransactionService.record` 和 `update` 在锁完账户的行之后、读分类之前，用 `CategoryRepository.findAllForUpdate` 锁分类的行（编辑时只锁改动过的分类），再在锁住的实例上做原来 `TransactionPolicyDomainService` 的检查。1.5 节说为什么。

### 1.5 并发

延续 F-002 的决策 04：个人账本下只有本人在改，用行的悲观锁，不加 `version`。这次把分类也纳入（决策 04）：

- **凡是写分类的，先锁涉及的分类的行**（本分类、父分类、合并的目标，按标识从小到大），锁完再读、再检查、再改。锁的类型和账户一样：`PESSIMISTIC_WRITE`，发到 PostgreSQL 是 `for no key update`。
- 为什么要锁：几个规则要看到“同一时刻”的状态才成立——隐藏一个分类前“它没有状态正常的下级”，合并前“目标不是它的下级”，删除前“它没有交易”。不锁的话，两个请求交错会留下“已隐藏的分类下面挂着正常的下级”或者“记到了已隐藏分类上的交易”。
- 记账和编辑流水也锁分类的行：合并进行时来了一笔记到被合并分类上的交易，会等到合并结束，然后读到这个分类已经是隐藏的，按原来的规则拒绝（`TXN_CATEGORY_NOT_USABLE`）。
- 加锁的次序固定：先账户（按标识排序），后分类（按标识排序），都放在改任何一行之前。合并只锁分类，它对交易行的批量更新不会和“先锁后改”的记账、编辑形成环。
- 两个请求同时给同一个账本加标签、同时超过 50 个的情形不锁：最坏多出一个，接受。

### 1.6 业务规则落在哪里

| 规则 | 位置 |
|---|---|
| 名称的长度和空白、支出分类不能带被动收入标记（需求 2、4） | 接口边缘的 Bean Validation；聚合里再断言一次；数据库的 `CHECK` |
| 最多三级、父分类的类型和归属、不能成环（需求 3、8） | `CategoryPolicyDomainService.checkParent` |
| 同一父分类下不重名（需求 2、8） | `checkName` 先查，`ux_categories_ledger_id_type_parent_id_name` 兜底；保存时唯一约束被违反也转成 `CAT_NAME_DUPLICATE`（在 `CategoryService` 里捕获，照 `AccountService` 处理 `ACT_NAME_DUPLICATE` 的写法；`GlobalExceptionHandler` 不认识模块专用的码，不在那里转） |
| 隐藏和合并前先处理下级、取消隐藏的次序、删除的条件（需求 12、14、18、20 到 22） | `CategoryPolicyDomainService` 的各个检查，由 `CategoryService` 在锁住之后调用 |
| 合并的类型、目标、不是下级（需求 16） | `checkMergeTarget` |
| 改标记后的重算（需求 23、24） | `CategoryService.update`、`merge` 调 `TransactionRepository` 的批量更新；被动收入没有落库的字段，不用重算 |
| 新增排最后（需求 5、9） | `CategoryPolicyDomainService.nextSortOrder`，由 `CategoryService` 算好传给聚合 |
| 标签的重名和上限（需求 27、29） | `TagService`，`ux_tags_ledger_id_name` 兜底 |
| 查找的条件之间是“并且”、多选之内是“或者”、转账不计入合计（需求 32、39） | `TransactionRepositoryImpl.search` |
| 上次使用的分类被隐藏后退回（需求 45） | `TransactionDefaultsService`（F-002 已实现，这次补用例） |

### 1.7 包结构

接口服务新增（都在 `io.github.cwowhappy.familyfinance.bookkeeping` 下）：

- `domain/`：`Tag`、`TagRepository`、`TransactionFilter`、`TransactionSearchPage`、`exception/CategoryErrorCode`、`exception/TagErrorCode`、两个领域异常类。
- `domain/service/`：`CategoryPolicyDomainService`。
- `application/`：`CategoryService`（现有的 `CategoryQueryService` 并进来）、`TagService`。
- `application/dto/`：`CreateCategoryRequest`、`UpdateCategoryRequest`、`MergeCategoryRequest`、`TagResponse`、`TagListResponse`、`CreateTagRequest`、`UpdateTagRequest`；`CategoryResponse`、`TransactionListResponse` 补字段。
- `api/`：`CategoryController` 补写接口，`TagController`。
- `infrastructure/persistence/`：`TagRepositoryImpl`、`JpaTags`；`CategoryRepositoryImpl`、`TransactionRepositoryImpl` 补方法。

前端新增：`src/features/categories/`（`api.ts`——分类和标签的接口都在这一处、`components/`、`category-icons.tsx`、`category-tree.ts`、`test-fixtures.ts`）、`src/features/tags/`（`components/`、`test-fixtures.ts`）、`src/lib/use-form-submit.ts`、`src/lib/query-params.ts`、`src/lib/use-item-action.ts`；`src/features/transactions/components/` 加 `TransactionFilters.tsx`、`TransactionTotals.tsx`。

## 2. 接口

路径都在 `/api/v1/ledgers/{ledgerId}` 下。金额和小数照接口设计的约定输出成字符串。

### 2.1 分类

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/categories` | `READ` | 查询参数 `includeHidden`（布尔，默认假）：真时连已隐藏的一起返回 | 200：`{ items: [CategoryResponse] }`，收入在前、支出在后，同一类型里按 `sortOrder`、再按标识；层级由前端按 `parentId` 组成树 | — |
| `POST` | `/categories` | `MANAGE_CATEGORY` | `{ type, name, parentId?, icon?, passiveIncome?, principalFlow? }` | 201：`CategoryResponse` | `CAT_PARENT_NOT_USABLE`、`CAT_PARENT_CYCLE`、`CAT_DEPTH_EXCEEDED`、`CAT_NAME_DUPLICATE`；缺字段、名称超长、支出分类带被动收入标记走 `VALIDATION_FAILED` |
| `PUT` | `/categories/{categoryId}` | `MANAGE_CATEGORY` | `{ name, parentId?, icon?, passiveIncome?, principalFlow? }`，整体替换：没带的可选项等于清掉 | 200：`CategoryResponse` | 同上；不在路径里的账本或不存在是 404 |
| `POST` | `/categories/{categoryId}/hide` | `MANAGE_CATEGORY` | 无 | 200：`CategoryResponse`（已隐藏） | `CAT_HAS_CHILDREN`；404 |
| `POST` | `/categories/{categoryId}/unhide` | `MANAGE_CATEGORY` | 无 | 200：`CategoryResponse` | `CAT_PARENT_HIDDEN`；404 |
| `POST` | `/categories/{categoryId}/merge` | `MANAGE_CATEGORY` | `{ targetId }` | 200：`CategoryResponse`（来源，已隐藏） | `CAT_HAS_CHILDREN`、`CAT_MERGE_TARGET_INVALID`；404 |
| `DELETE` | `/categories/{categoryId}` | `MANAGE_CATEGORY` | 无 | 204 | `CAT_PRESET`、`CAT_HAS_CHILDREN`、`CAT_HAS_TRANSACTIONS`；404 |

`CategoryResponse` 现有的字段不动，补两个：`status`（`ACTIVE`、`HIDDEN`）、`isPreset`。记账的选择只用 `GET /categories` 不带参数的结果（决策 07）。

### 2.2 标签

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/tags` | `READ` | — | 200：`{ items: [{ id, name, createdAt, updatedAt }] }`，按名称的拼音序排（决策 17） | — |
| `POST` | `/tags` | `MANAGE_CATEGORY` | `{ name }` | 201：`TagResponse` | `TAG_NAME_DUPLICATE`、`TAG_LIMIT_EXCEEDED`；名称的格式走 `VALIDATION_FAILED` |
| `PUT` | `/tags/{tagId}` | `MANAGE_CATEGORY` | `{ name }` | 200：`TagResponse` | `TAG_NAME_DUPLICATE`；404 |
| `DELETE` | `/tags/{tagId}` | `MANAGE_CATEGORY` | — | 204 | 404 |

### 2.3 流水的查找

`GET /transactions` 补查询参数，权限照旧是 `READ`：

| 参数 | 类型 | 说明 |
|---|---|---|
| `accountId` | 标识，可重复 | 只看这些账户上的流水，转出或转入都算；不传是全部 |
| `categoryId` | 标识，可重复 | 按分类，含下级分类（含已隐藏的下级）；不传是全部 |
| `type` | 枚举，可重复 | `INCOME`、`EXPENSE`、`TRANSFER` |
| `keyword` | 文本，最长 200 | 备注的包含，或分类名称的包含，或转出、转入账户名称的包含；不区分大小写；只含空白等于没传 |
| `dateFrom`、`dateTo` | 日期 | 交易日期的闭区间；只传一头也行；前者晚于后者是 `VALIDATION_FAILED` |
| `amountMin`、`amountMax` | 金额 | 原币金额的闭区间；前者大于后者是 `VALIDATION_FAILED` |
| `principal` | 布尔 | `true` 只看本金往来，`false` 只看不是本金往来的；不传是全部 |
| `page`、`pageSize` | 整数 | 照旧：默认 1 和 20，上限 100 |

响应在 `items`、`page`、`pageSize`、`total` 之后补两个字段：`incomeTotal`、`expenseTotal`——按同样的条件（全部符合的结果，不是当前页）算的本位币金额合计，转账不计，没有时是 `"0.00"`。接口不设日期的默认值（决策 06）。`accountId` 原来只能传一个，现在可以重复（决策 08）；只传一个的调用方不受影响。金额区间两头的大小、日期区间前后的校验在应用服务里做，明细码是 `RANGE`。

### 2.4 业务规则的错误码

两个新的枚举，照 `FundAccountErrorCode` 的写法，一律 422：

| 错误码 | 情形 |
|---|---|
| `CAT_NAME_DUPLICATE` | 同一父分类下已经有同名的分类（不分状态） |
| `CAT_DEPTH_EXCEEDED` | 挂上去之后超过三级：挂到第三级分类下面，或者带着下级挪动之后下级超过了三级（执行 Task 3 时按需求第 8 条写全：`checkParent` 核对的是新父分类的层数加本分类子树的高度） |
| `CAT_PARENT_NOT_USABLE` | 父分类不在这个账本里，或者类型和本分类不一致 |
| `CAT_PARENT_CYCLE` | 父分类是本分类自己或它的下级 |
| `CAT_HAS_CHILDREN` | 隐藏、合并时还有状态正常的下级；删除时还有下级 |
| `CAT_PARENT_HIDDEN` | 取消隐藏时父分类还是已隐藏的 |
| `CAT_MERGE_TARGET_INVALID` | 合并的目标不在这个账本里、类型不一致、不是状态正常的，或者是来源自己和它的下级 |
| `CAT_PRESET` | 删除预置分类 |
| `CAT_HAS_TRANSACTIONS` | 删除有交易的分类（含已删除未清除的） |
| `TAG_NAME_DUPLICATE` | 账本里已经有同名的标签 |
| `TAG_LIMIT_EXCEEDED` | 一个账本已经有 50 个标签 |

同一个码下的几种情形靠消息区分，消息写明原因和该怎么办（决策 11）。不在路径里的账本或不存在一律 404 `NOT_FOUND`，不区分。

### 2.5 认证、授权和跨站请求伪造

- 都要登录：没有会话是 401。
- 写分类和标签的权限是 `MANAGE_CATEGORY`，经 `LedgerAccessService.requireManageCategory`（照 `requireManageAccount` 的写法加一档）；个人账本的所有者在权限矩阵里有这一档。读是 `READ`。
- 跨站的请求：`SameOriginRequestFilter` 按方法拦 POST、PUT、DELETE，不按路径登记，新接口不用改安全配置；内容类型照旧要是 `application/json`。
- 分类和标签的写接口不要求 `Idempotency-Key`：它们不改资金，重复提交的结果是幂等的或者是重名、不存在的错误。接口契约里“会改变资金的创建类接口带 `Idempotency-Key`”的说法不变。

### 2.6 每个接口的权限和账本隔离

| 接口 | 怎么校验权限 | 怎么保证不跨账本 |
|---|---|---|
| `GET /categories`、`GET /tags`、`GET /transactions` | `READ` | 查询都带路径里的账本标识；引用的分类、账户由复合外键保证同账本 |
| `POST /categories` | `MANAGE_CATEGORY` | 新分类的账本取路径里的；父分类按账本和标识读，不在这一账本里时 `CAT_PARENT_NOT_USABLE` |
| `PUT /categories/{id}`、`hide`、`unhide`、`merge`、`DELETE` | `MANAGE_CATEGORY` | 按账本和标识读，不在这一账本里时 404；合并的目标、新的父分类同样按账本读 |
| `POST /tags`、`PUT /tags/{id}`、`DELETE /tags/{id}` | `MANAGE_CATEGORY` | 新标签的账本取路径里的；改名和删除按账本和标识读，不在时 404 |
| 批量更新（合并、重算） | 由上面的接口代做 | 更新的条件都带账本的标识 |

## 3. 数据

### 3.1 迁移文件

只加一个：`V0012__create_tags.sql`。已有的表不改结构。

### 3.2 各表

**`tags`**（新建）：`id uuid` 主键；`ledger_id uuid` 非空（外键到 `ledgers`）；`name varchar(20)` 非空；`created_by uuid` 可空（外键到 `users`，`ix_tags_created_by`）；`created_at`、`updated_at` 非空。约束和索引：

- `ux_tags_ledger_id_name UNIQUE (ledger_id, name)`：账本内不重名；同时给外键 `fk_tags_ledger_id` 当索引（数据库规范 6.1），按账本查标签走它。
- 没有 `status`、没有 `deleted_at`：标签没有状态，删除是物理删除（决策 10）。

**`categories`**：不改结构。唯一的索引 `ux_categories_ledger_id_type_parent_id_name` 不分状态，隐藏的分类仍占用名称（需求补充说明第 13 条）就是照它做的。`ck_categories_passive_income_type` 兜住“支出分类不能带被动收入标记”。

**`transactions`**：不改结构。合并和重算按 `category_id` 批量更新，走 `ix_transactions_category_id`。

### 3.3 预置数据

不变：53 个预置分类仍是一级，照 `category_templates` 复制。

## 4. 页面与交互

### 4.1 路由

| 路由 | 页面 | 取数 |
|---|---|---|
| `/settings/categories` | 分类与标签（管理页） | `GET /categories?includeHidden=true`、`GET /tags` |
| `/settings/categories/new` | 新增分类；`?type=` 指定类型，默认支出 | `GET /categories`（父分类的选项） |
| `/settings/categories/[categoryId]/edit` | 编辑分类 | `GET /categories?includeHidden=true`（自己和父分类的选项，已隐藏的也能编辑） |
| `/settings/categories/[categoryId]/merge` | 合并分类 | `GET /categories?includeHidden=true`（目标的选项） |
| `/transactions` | 流水（加筛选栏和合计） | `GET /transactions?…`、`GET /categories?includeHidden=true`（分类的选项）、`GET /accounts?includeArchived=true`（账户的选项） |

导航在“账户”后面加一项“分类与标签”，指向 `/settings/categories`。记账的分类选择里不提供新建（需求补充说明第 11 条）。

### 4.2 各页面和各种状态

| 页面或组件 | 内容 | 各种状态 |
|---|---|---|
| 分类与标签（管理页） | 两块：上面是分类，下面是标签。分类按收入、支出两组显示成树（下级缩进），预置的标“预置”，带图标的显示图标；每一项有“编辑”“合并”，状态正常的还有“隐藏”，自定义的还有“删除”；已隐藏的折成一栏“已隐藏（N）”，每一项有“取消隐藏”“编辑”“合并”。上面有“新增分类”的入口（进去默认支出，可以切收入） | 没有分类时提示先新增（预置分类保证不会出现）；隐藏、取消隐藏、删除失败时把接口的说明显示在这一项旁边 |
| 标签一栏 | 标签列表，每一项可以改名（就地改）、删除；下面一行输入框加“新增”按钮；显示“N / 50” | 没有标签时提示还没有标签；满了时输入框禁用并提示上限；重名、失败时显示接口的说明 |
| 新增、编辑分类 | 类型（新增时可选，编辑时只显示）、名称、父分类（选填；选项是同类型、状态正常、不是自己和自己的下级、没到第三级的分类，按层级缩进）、图标（选填，从内置的图标集里选）、被动收入标记（只有收入分类显示）、本金往来标记；保存后回管理页 | 校验的错误显示在字段下面；接口的错误落在表单（`api-form-error` 的做法）；保存中按钮转圈、不能再提交 |
| 合并分类 | 显示来源的名称，选目标（同类型、状态正常、不是来源自己和它的下级），提示“来源名下的流水都会改归目标，来源变为已隐藏”；确认后回管理页 | 同上 |
| 流水：筛选栏 | 关键词、日期范围（默认本月，可以选任意区间或“全部”）、交易类型（多选）、金额区间（最小、最大）、分类（多选；状态正常的在前，已隐藏的排在后面并注明）、资金账户（多选；已归档的注明）、是否本金往来（全部、是、否）；“查询”“重置”。两个日期都清空、又没勾“全部日期”时，提交视同勾了“全部日期”（勾打上、地址写 `range=all`；决策 17） | 点查询跳到第 1 页并带上条件；重置清掉条件、日期回到本月；最小大于最大时提示、不发请求；条件记在地址栏里，刷新和从详情返回都还在 |
| 流水：合计和列表 | 列表上面一行“收入合计”“支出合计”；每行的金额：收入正数、支出负数；转账按所选账户定正负（需求 42 条）：没选账户时照 F-002 一律负数，只选一个账户时转出负数、转入正数，选了多个账户时转出和转入都在所选范围内的不带正负号、其余按所选的那一方定方向。整行点进详情，照旧 | 没有符合条件的结果时提示“没有找到”，带“清除筛选”；只有默认条件（本月）而没有结果时提示“本月还没有流水”，带“记一笔”和“查看全部”；页码越界时跳到最后一页 |
| 记账和编辑流水的分类选项 | 按层级显示到三级，下级按层级缩进；有图标的显示图标 | 编辑一笔分类已经隐藏的流水：这个分类保留在选项里并注明现状（F-002 的做法不变） |

### 4.3 数据怎么取、怎么改

- 页面照旧是服务端取数：流水页从地址栏读条件，补上默认的日期范围，拼接口的查询串；三个请求并行发。
- 读地址栏的参数统一成一个公共的读法（`src/lib/query-params.ts`）：只该有一个值的参数取第一个（F-002 遗留第 7 条），可重复的参数全收。地址栏的参数名：

| 参数 | 能否重复 | 含义 |
|---|---|---|
| `q` | 否 | 关键词 |
| `from`、`to` | 否 | 交易日期的闭区间 |
| `range` | 否 | `all` 表示不限日期（“全部”） |
| `type` | 是 | 交易类型 |
| `min`、`max` | 否 | 金额的闭区间 |
| `category` | 是 | 分类 |
| `accountId` | 是 | 资金账户（沿用 F-002 的名字，从账户页进来的链接不用改） |
| `principal` | 否 | `true`、`false` |
| `page` | 否 | 页码 |

  地址栏里不带 `from`、`to`、`range` 时页面补上本月（决策 06）。
- 筛选栏是客户端组件，提交时 `router.push` 到带条件的地址；翻页的组件把条件原样带上，只换 `page`。
- 改数据的动作（隐藏、取消隐藏、删除、标签的新增、改名、删除）成功后 `router.refresh()`，让服务端页面重新取数；失败时把接口的说明显示在旁边。分类与标签管理页是第三个带“动作失败”状态的列表，出现时和账户的两处收拢（F-002 遗留第 10 条）。
- 表单（新增、编辑、合并分类）的提交用公共的 `useFormSubmit`（第 5 章第 1 条）。

## 5. 横切的技术事项

1. **`useFormSubmit`（第一张卡，强制；决策 12）**。`src/lib/use-form-submit.ts`：输入提交函数和出错时的处理函数，输出 `pending` 和 `submit`。`submit` 在提交期间再被调用（输入框里按回车、连点）直接忽略；无论成功、失败都复位 `pending`（四个表单现在只在 `catch` 里复位，成功路径靠跳转离开）；错误交给调用方落位。四个现有的表单（账户、编辑流水、记一笔、转账）换成它，行为不变，各补一条“提交中再提交只发一次请求”的测试。
2. **集成测试的公共件（F-002 遗留第 2 条）**。写第一个分类的集成测试之前，把四个集成测试类里重复的请求和断言的辅助方法抽到测试的公共支撑里，四个类换成用公共件；这次新的集成测试都用它写。
3. **实现之前要先查清的框架行为**（每一条都让实现者用样本试出来、写进报告，不凭印象）：
   - Criteria 里枚举的 `in`、`exists` 子查询、`lower` 加 `like` 带转义字符的写法，以及 PostgreSQL 实际收到的 SQL。
   - 批量更新（`@Modifying` 的 JPQL `update … set`）把一列置成 `null` 的写法；三条批量更新各在一条集成测试里对着数据库核对结果。
   - `PESSIMISTIC_WRITE` 加在分类的行上发到 PostgreSQL 的锁（账户上试过是 `for no key update`，分类应当相同）；并用两个并发的事务验证“记账等着合并”。
   - Spring Data 的派生查询对可空列做“同一父分类下最大值”的写法——这次用读出来的列表在内存里算，不需要这条查询，核对一下没有别处需要。
   - `@ant-design/icons` 6.3.4 里给分类图标集用的那些图标都存在（名字以实际导出为准）。
4. **OpenAPI 和生成的类型**：改完接口跑 `./gradlew exportOpenApi` 更新 `services/api/openapi.json`，`OpenApiContractTest.FEATURE_ENDPOINTS` 加上新接口；前端 `pnpm gen:api` 更新 `types.gen.ts`，`gen:api:check` 要过。
5. **表结构的期望**：`SchemaMatchesDesignMigrationTest` 的期望里加 `tags`（按本设计 3.2 节逐列抄）。
6. **端到端和注册的预算**：默认的日期范围变成本月之后，现有用例里靠流水列表找数据的步骤（E2E-12 到 E2E-14）要么显式选“全部”，要么保证造的数据日期在本月内。计划完成日 2027-01-02 正跨月，不能靠“今天”碰运气。新用例至少两条：分类的管理（新增下级、隐藏、合并）和 F-03 第 7 步（记错之后按条件找到、改掉）；注册次数的预算随用例更新 `ci.yml` 的注释。
7. **日志**：仓储的新查询在 `DEBUG` 级别记一条，照现有的做法；批量更新记改了几笔。

## 6. 对全局设计的影响

下面是技术文档和规范要跟着改的地方。它们是已确认的文档，产品负责人已在 2026-12-27 同意这份清单，随这个 feature 一起改（文档同步的任务），改动记入问题与澄清记录。

| 文档 | 改什么 |
|---|---|
| 数据模型 | 第 4 章“实体到表的对照”里标签（Tag、`tags`）的里程碑从 M5 改成 M1（标签的管理随 F-003，打标签仍是 M5）；3.9 节写明分类也用行的悲观锁：改分类和记账、编辑流水引用分类时先锁分类的行（决策 04）；第 5 章的索引登记 F-003（`categories`、`tags`、`transactions`） |
| 接口契约 | 第 3 章补上 F-003 的接口（分类 7 个，其中列表接口加了参数和字段；标签 4 个；流水列表加了筛选参数和合计），指向它的技术设计 2.1、2.2、2.3 节；第 5 章登记 F-003；2.2 节“乐观锁 `version`”那一行改成和数据模型 3.9 节一致——会被并发修改的聚合加 `version`，资金账户、交易和分类在个人账本下用行锁、不加（F-002 的决策 04、本 feature 的决策 04），这是调研时发现的出入，产品负责人同意一并更正 |
| 总体架构 | 3.3 节 `bookkeeping` 的职责补上分类和标签的管理、流水的查找；3.7 节“记一笔”的走法补“锁分类的行”一步；3.5 节的聚合划分核对后预计不变 |
| 安全设计 | 预计不变：新接口按方法过同源校验，权限经 `LedgerAccessService` 的统一入口；核对时如有说法要改，在同步任务里报告后再定 |
| 代码规范（服务端部分） | 3.9 节补一句：条件可多可少的列表查询在仓储的实现里用 Criteria 拼，一页、总数、合计几条查询共用同一组条件（决策 01） |
| 问题与澄清记录 | 新增一条：7 个产品规则的决定、US-TXN-02 的“多级”在 M1 的状态，和这份清单的确认 |
| 通用与设置（产品文档） | 2.3 节和 FS-SET-02 的标签名称长度改成 1 到 20 个字，升到 v0.2 |
| 两个代码库的 README、`CLAUDE.md` | 目录、页面、导航和说法跟着实现更新 |

没有涉及接口的删除；流水列表和分类列表只加参数和字段，不改已有的参数名。迁移只新建一张表。
