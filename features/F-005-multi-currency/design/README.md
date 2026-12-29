# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.3 |
| 日期 | 2026-12-29 |
| 状态 | 已通过（2026-12-29） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做设计时比较过的做法和取舍记在[技术决策记录](../adr/README.md)里，正文只写做法并引用决策编号（D01 到 D18）。

设计的前提（产品负责人 2026-12-29 逐个确认的四个产品问题，三个产品规则的结论在需求规格第 3 章补充说明第 1 到 3 条）：账本的名称和图标——账本设置只管启用的币种，家庭账本的名称跟着家庭名称走、个人账本固定叫“我的账本”、图标不做；更换本位币——M1 不做，账本固定人民币做本位币（见 1.3 节，决策 07）；输入的小数位超过币种的规定——拦下并提示，不自动舍入；排期按原计划推进，M1 的计划完成日不变。

## 1. 领域模型

### 1.1 涉及的模块

| 模块 | 这次做什么 |
|---|---|
| `currency` | 从“只有一个只读查询”变成完整的多币种模块：汇率（聚合根，表 `exchange_rates`，D01）、按日期取汇率和交叉汇率的查询（D01）、出网的网关 `ExchangeRateGateway` 和两个实现（D03）、每日更新任务（D02）、币种清单的接口；种子币种从 1 行扩到 31 行（D11） |
| `ledger` | `Ledger` 聚合加改设置的方法（启用的币种；本位币是属性、M1 不改）和改名的方法；`LedgerSettingsService` 应用服务；`PUT /ledgers/{ledgerId}/settings`；账本行的锁（`findForUpdate`）；家庭账本名称随家庭改名的联动入口（D16） |
| `bookkeeping` | 交易保存外币消费的实扣金额和汇率来源，转账两腿各带本位币金额，汇兑损益建模成特殊的真实流水（D05、D06）；外币消费、跨币种转账、手续费代建的用例；余额合计排除汇兑损益；`Money` 折算按币种的小数位（D09）；账户金额按币种核小数位 |
| `account` | 审计动作加一个 `LEDGER_SETTINGS_CHANGED`（迁移放宽约束，D14）；`AuditLogService` 加一个方法 |
| `shared` | 不动（`Money` 的修改在 `shared/domain/model`，属于 `Money` 本身，见 1.4） |
| `family` | 家庭改名时同步改家庭账本的名称（D16，编排加一步）；其余不动 |

前端：`apps/web` 加账本设置页，记一笔、转账、流水、账户、首页跟着多币种的字段和显示改（第 4 章）。

### 1.2 `currency`：币种、汇率、折算

#### 1.2.1 币种字典

`currencies` 表 V0005 建的，种子只有人民币一行（services/api/src/main/resources/db/migration/V0005__create_currencies.sql:17-19），列有 `code`、`numeric_code`、`name`、`decimals`（0 到 4，`ck_currencies_decimals`）、`symbol`。这次用迁移 V0017 把种子扩到 31 行（清单见 3.2 节，D11），写法照 V0005 的 `INSERT … ON CONFLICT (code) DO NOTHING`。

`Currency`（currency/domain/Currency.java）现在是只读映射（`code`、`name`、`decimals` 三个字段），注释写明“其余列随 F-005 再加”。这次补 `numericCode`、`symbol` 两个字段的映射（读接口要输出），仓储加 `findAll()`（按代码字典序），`CurrencyQueryService` 加 `listAll()`。`decimalsOf(String code)` 原样保留（F-002 决策 12 的口径不变，TransactionService.java:95 注入的就是它）。

#### 1.2.2 汇率聚合

`ExchangeRate`（新增，`currency/domain`，表 `exchange_rates`）：源币种、目标币种、汇率日期、汇率值、来源、创建时间、修改时间。唯一键（源币种、目标币种、汇率日期）（迁移见 3.1 节）。它是全局字典聚合（总体架构 3.5 节 `currency` 一行“币种、汇率（全局的字典）”），不带 `ledger_id`（数据模型 3.4 节第 2 条）。

方向统一存“币种→本位币”：1 单位源币种等于 `rate` 单位目标币种，和《数据模型》3.6 节第 2 条、交易上 `exchange_rate` 列的既有语义一致（D01）。只存自动来源的行：`source` 列的 `CHECK` 只认 `'AUTO'`，手动的汇率只在交易上（数据模型 3.4 节第 4 条、BR-14）。

仓储 `ExchangeRateRepository`（新增，`currency/domain`）：

| 方法 | 用途 |
|---|---|
| `Optional<ExchangeRate> findLatestAtOrBefore(String source, String target, LocalDate date)` | 按日期取汇率（1.2.3 节） |
| `void upsert(ExchangeRate rate)` | 每日任务和补拉写数据；同键覆盖（`INSERT … ON CONFLICT … DO UPDATE`），`updated_at` 刷新 |

#### 1.2.3 按日期取汇率和交叉汇率

应用服务 `ExchangeRateQueryService`（新增，`currency/application`）：

```java
/** 币种到本位币的汇率：币种等于本位币时直接返回 1、asOfDate 是请求日期（不查表）；否则有那天的用那天的；没有且不早于最新日期用最新的；更早的返回空（GR-14、GR-15）。 */
Optional<ResolvedRate> rateToBase(String currency, String base, LocalDate date);

/** 任意两币种的汇率：两币种相同时是 1；否则经本位币推导（交叉汇率，D01）。 */
Optional<ResolvedRate> rate(String source, String target, String base, LocalDate date);
```

`ResolvedRate` 是值对象：`rate`（`BigDecimal`）、`asOfDate`（这条汇率实际对应的日期）。同币种不查表：`exchange_rates` 不会有（币种，币种）的行（每日任务只取本位币以外的源币种），查了必空——余额折算（1.4.4 节）、记账和转账的同币种腿（1.4.1、1.4.5 节）都走这条分支。`rateToBase` 只发一条查询：`findLatestAtOrBefore` 命中的行若日期等于请求日期就是“有那天的”，早于请求日期就是“用最新的”；查不到（成对数据完全没有，或请求日期早于最早一条）返回空，对应需求第 18 条的“提示手动填写”。周末和节假日 Frankfurter 不发布新值（T-11：沿用前一个工作日），区间请求里没有周六周日的行，“用最近一个有数据的日期”在这类日期上是常态路径，不是异常路径。

交叉汇率（D01）：`rate(source, target)` 当两币种都不是本位币时，`rate = rate(source→base) ÷ rate(target→base)`，按 6 位小数 `HALF_UP` 舍入；两条腿各自按 `rateToBase` 的规则解析，任一腿解析不到就整体取不到；生效日期取两条腿里较早的那天。源和目标相同的返回 1。舍入和相除放在 `ExchangeRateMath`（新增，`currency/domain/service`，纯函数，分支覆盖率过 90% 的门槛）。

#### 1.2.4 出网的网关

`ExchangeRateGateway`（新增接口，`currency/domain`，总体架构 3.4 节防腐层行预写的名字）：

```java
/** 取一个区间内“base→quotes”的每日汇率。返回按日期升序的行；外部格式不进领域模型。 */
List<GatewayRate> fetch(LocalDate from, LocalDate to, String base, Collection<String> quotes);
```

`GatewayRate` 是网关自己的返回类型（`date`、`base`、`quote`、`rate`）。两个实现（D03、D04）：

- `FrankfurterExchangeRateGateway`（`currency/infrastructure/client`）：用 Spring 自带的 `RestClient` 调 `GET /v2/rates?from=…&to=…&base=…&quotes=…`（T-11、F.37 核实的形状：响应是数组，每条 `{date, base, quote, rate}`，`rate` 是 JSON 数字）。超时和响应的解析见 5.2 节。
- `FixedExchangeRateGateway`（同包）：按代码内置的一张固定表回答任何日期的查询（表里没有的币种对抛网关异常，5.4 节），给集成测试和持续集成的整套环境用（测试规范第 49 行：自动化的测试不访问真实的外部服务）。

选择用哪个实现靠配置 `app.exchange.provider`（D04，取值 `frankfurter`、`fixed`），由 `config` 层装配。

#### 1.2.5 汇率的更新

应用服务 `ExchangeRateRefreshService`（新增，`currency/application`）：

```java
/** 取一个区间并逐日写入（upsert）。base 是源币种：按“base=源币种&quotes=在用的各个本位币”分组请求（D01），存返回的发布值本身（“源币种→本位币”），不取倒数。 */
void refresh(LocalDate from, LocalDate to, String base, Collection<String> quotes);
```

每天的行逐日 `upsert`：网关返回的每一天写一行，迟发布的汇率和上一次失败的日子由“区间”补上（D02）。写入的值就是发布值，最多 6 位小数 `HALF_UP` 的舍入在 `ExchangeRateMath` 里做（Frankfurter 给的是最多 5 位有效数字，舍入只去尾、不动有效数字）——这是“最多 6 位小数”唯一的保证层（需求第 40 条）。

请求数是在用的源币种数（至多三十来个，D11 的清单扣掉本位币），Frankfurter 没有配额（T-11），和按本位币分组是同一个量级；换来的是表单和流水显示的汇率与数据源发布的值一字不差。“每个在用的源币种 × 为它取数的本位币集合”从哪来：`currency` 模块不读账本的表，在 `currency/application` 定义端口 `ActiveLedgerCurrenciesQuery`：

```java
/** 各状态正常账本启用的币种（不含该账本的本位币）到“要为它取数的本位币集合”的汇总，键是源币种。 */
Map<String, Set<String>> activeSourcesToBases();
```

实现 `ActiveLedgerCurrenciesQueryImpl` 放 `ledger/application`（照 F-004 决策 04 的端口做法：接口在用方，实现在数据方，依赖方向不形成环）。每日任务（5.1 节）、账本启用新币种时的当场补拉（1.3 节）都经它拿到要取的币种对。

### 1.3 `ledger`：账本的设置与改名

`Ledger` 聚合现在只有 `createPersonal`、`createFamily`、`delete` 三个入口，没有任何修改方法（design-facts G3；ledger/domain/Ledger.java）。这次加两个方法：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `changeSettings(Set<String> enabledCurrencies, Instant now)` | 改启用的币种；`EnabledCurrency` 从表按传入的集合增删（`orphanRemoval = true` 已在聚合上，Ledger.java:80） | 本位币必须在启用的币种里（按现有私有方法 `checkBaseCurrencyIsEnabled` 的判定——Ledger.java:289-299；它抛的是 `IllegalArgumentException`，`GlobalExceptionHandler` 会把这种异常兜成 500（GlobalExceptionHandler.java:38-49、142-147），所以不复用它，`changeSettings` 直接抛 `LedgerSettingsException` 挂 `SET_BASE_CURRENCY_NOT_ENABLED`，异常类见 1.8 节；M1 本位币固定人民币，这条实际拦的是把人民币从启用清单里去掉的提交，需求第 3、13 条）；启用的币种必须都在 `currencies` 字典里；类型、名称、图标、归属、本位币不改 |
| `rename(String name, Instant now)` | 改名称（家庭账本随家庭改名用，D16） | 名称非空、不超过 20 个字（列 `varchar(20)`，V0006）；个人账本不开放（应用服务拦） |

账本的名称和图标（2026-12-29 已确认）：家庭账本的名称跟着家庭名称走，个人账本固定叫“我的账本”，图标不做，设置页不提供这两个入口。`rename` 只服务于家庭改名这条路径。

本位币是账本的属性、不写死人民币（D07）：`Ledger.baseCurrency` 列和 `ledger_currencies` 从表的现有结构不动，所有账本现在都是人民币（默认值见 `DEFAULT_BASE_CURRENCY`，Ledger.java:41）；以后放开更换本位币时在这上面只加不改——加回改本位币的入口和它需要的重算，不动现有的列和汇率的方向语义，本设计不展开。

`LedgerRepository` 加 `findForUpdate(UUID id)`（`PESSIMISTIC_WRITE`，照 `FamilyRepository.findForUpdate` 的写法，FamilyRepository.java:29）。现在仓储只有 `save`、`findById`、`findByOwnerUserId`、`findByFamilyId` 四个方法（ledger/domain/LedgerRepository.java:7-24），没有锁行的方法。

应用服务 `LedgerSettingsService`（新增，`ledger/application`），一个公开方法：

```java
/** 改账本设置：校验启用的币种、保存；请求里没有本位币（M1 固定人民币，需求第 46 条）。 */
LedgerResponse changeSettings(UUID userId, UUID ledgerId, ChangeLedgerSettingsRequest request);
```

编排（次序即锁的次序，见 1.6 节）：

1. `LedgerAccessService.requireManageLedgerSettings(userId, ledgerId)`（便捷入口照 `requireRead`、`requireManageAccount` 的写法加一个；权限 `MANAGE_LEDGER_SETTINGS` 已在枚举里，ledger/domain/LedgerPermission.java:37，矩阵里家庭账本成员是 `false`、个人账本所有者是 `true`，PermissionMatrixDomainService.java:34-54）。
2. 调端口 `CurrencyUsageQuery`（接口定义在 `ledger/application`，实现在 `bookkeeping/application`，照 F-004 决策 04 的做法）核对要停用的币种：`List<CurrencyUsage> usagesBy(UUID ledgerId, Collection<String> currencyCodes)`，返回哪些代码有账户在用（含已归档的，需求第 10 条）和账户的名称（提示“是哪些账户在用”）。在用的抛 `SET_CURRENCY_IN_USE`，明细带账户名。本位币不能停用由聚合兜住：`changeSettings` 发现本位币不在传入的集合里就抛 `LedgerSettingsException`（挂 `SET_BASE_CURRENCY_NOT_ENABLED`，422）——不复用抛 `IllegalArgumentException` 的私有方法 `checkBaseCurrencyIsEnabled`，那种异常会被兜成 500。
3. 事务内：`findForUpdate` 锁账本的行；聚合 `changeSettings`；保存；审计 `LEDGER_SETTINGS_CHANGED`（D14，正文带改前改后启用的币种，需求第 47 条、补充说明第 17 条）。
4. 事务提交后：补拉这次新启用的币种对本位币的汇率（`refresh`），失败只记日志（需求第 17 条的“当场更新”是尽力而为，取不到的走表单的手动汇率路径）。

停用币种只改账本的设置，不改任何交易行：币种字典的行和汇率数据都不删（迁移只追加、字典只增），流水列表也不按启用的币种过滤，已有交易照常列出（需求第 11 条）。

`LedgerService` 加一个方法（供 `family` 改名时调，D16）：

| 方法 | 做什么 |
|---|---|
| `void renameFamilyLedger(UUID familyId, String name, Instant now)` | 找家庭账本（`findByFamilyId` 已有），`findForUpdate` 锁行，`rename`，保存 |

### 1.4 `bookkeeping`：外币的交易、跨币种转账、汇兑损益、精度

#### 1.4.1 交易保存的值

`Transaction` 现在保存：`amount`（`numeric(19,4)`）、`currency_code`、`exchange_rate`（`numeric(24,10)`）、`base_amount`（`numeric(19,2)`）、`principal_amount`、`source` 等（bookkeeping/domain/Transaction.java:53-67 的映射；迁移 V0010）。语义现状：金额的币种取自资金账户，汇率恒为 1（TransactionService.java:179-246 的记一笔段）。这次加（迁移 V0018，DDL 见 3.1 节，D05）：

| 新列 | 含义 | 何时非空 |
|---|---|---|
| `exchange_rate_source`（`text NOT NULL DEFAULT 'AUTO'`） | 汇率的来源：`AUTO` 自动、`MANUAL` 手动（需求第 23 条；`CHECK` 只认这两个值） | 全部行 |
| `settled_amount`（`numeric(19,4)`，可空，`CHECK (> 0)`） | 实际扣款金额（账户的币种） | 外币消费（交易的币种 ≠ 账户的币种）的收入和支出 |
| `to_currency_code`（`varchar(3)`，可空，外键） | 转入腿的币种 | 转账 |
| `to_amount`（`numeric(19,4)`，可空，`CHECK (> 0)`） | 转入金额（转入账户的币种） | 转账 |
| `to_exchange_rate`（`numeric(24,10)`，可空，`CHECK (> 0)`） | 转入币种→本位币的汇率（写本位币金额用的那条） | 转账 |
| `to_base_amount`（`numeric(19,2)`，可空） | 转入腿的本位币金额 | 转账 |
| `conversion_rate`（`numeric(24,10)`，可空，`CHECK (> 0)`） | 转出币种→转入币种的汇率（表单上那条，需求第 31 条） | 转账 |
| `related_transaction_id`（`uuid`，可空，复合外键 `(related_transaction_id, ledger_id)` → `transactions (id, ledger_id)`，`ON DELETE CASCADE`——物理清除转账行时连带损益行，1.4.5 节） | 引发汇兑损益的转账（复用 V0010:25 建的 `ux_transactions_id_ledger_id`，它的注释写明“以后退款、报销、跨账本往来关联交易时用”） | 汇兑损益行 |

列语义的调整（不改列）：转账行的 `exchange_rate` 保持“本行金额的币种→本位币”（和收入支出一致，本位币金额 = 金额 × 汇率的不变式不破），表单上的“转出→转入”汇率落在 `conversion_rate`；收入支出行的 `base_amount` 对外币消费是 `settled_amount × (账户币种→本位币)`，不再等于 `amount × exchange_rate`——`exchange_rate` 对外币消费存“原币→账户币种”（表单上那条）。两类新语义都写进 `Transaction` 的注释和 `ck_transactions_by_type` 的扩展（3.1 节）。

`TransactionSource` 加一个取值 `FX_GAIN_LOSS`（汇兑损益，D06）；迁移放宽 `ck_transactions_source`（V0010:37-40 现在列的是 9 个取值的全集，加一个要重建约束）。`source` 在这里承担两个职责：标记系统生成（GR-22 的“系统生成的交易带各自的来源标记”），并作为余额合计的排除条件（1.4.4 节）。

`Transaction` 聚合的方法跟着改（新增的参数都用可空/可选语义，和 F-004 加 `memberProfileId` 的方式一致）：

| 方法 | 变化 |
|---|---|
| `record(id, ledgerId, type, amount, exchangeRate, exchangeRateSource, settledAmount, settledToBaseRate, baseCurrencyDecimals, transactionDate, accountId, categoryId, categoryIsPrincipalFlow, memberProfileId, note, createdBy, now)` | 加来源、实扣金额、实扣到本位币的汇率 `settledToBaseRate`（账户币种→本位币，应用服务取好传入，和 `settledAmount` 同有同无）和本位币的小数位 `baseCurrencyDecimals`；实扣金额非空时 `base_amount = settled × settledToBaseRate`（账户币种等于本位币时汇率就是 1，1.2.3 节的同币种分支，不查表），按本位币的小数位舍入（决策 09） |
| `transfer(id, ledgerId, amount, exchangeRate, conversionRate, exchangeRateSource, toCurrency, toAmount, toExchangeRate, baseCurrencyDecimals, transactionDate, fromAccountId, toAccountId, memberProfileId, note, createdBy, now)` | 转账两腿，两条腿的本位币金额都按本位币的小数位舍入（`baseCurrencyDecimals`，决策 09）；同币种时 `toCurrency = 币种`、`toAmount = 金额`、`conversionRate = 1`、`toExchangeRate = exchangeRate` |
| `change(…)` | 同 `record`/`transfer` 的字段集（含 `settledToBaseRate`、`baseCurrencyDecimals`），外加恢复自动汇率的语义由应用服务在调它之前把汇率换算好（聚合只收结果值，保持“聚合不做查询”的边界） |
| 新增 `recordExchangeGainLoss(id, ledgerId, type, amount, transactionDate, baseCurrencyDecimals, categoryId, accountId, relatedTransactionId, memberProfileId, now)` | 建汇兑损益行：币种固定账本的本位币、汇率 1、来源 `FX_GAIN_LOSS`、交易日期随引发它的转账、分类传入（汇兑收益/汇兑损失），本位币金额按 `baseCurrencyDecimals` 舍入；只有这个工厂允许写 `relatedTransactionId`（汇兑损益行本身不能单独改删，1.4.5 节） |

`applyAmount` 改成分支：有 `settledAmount` 时按实扣金额算 `base_amount`；其余照旧按 `amount × exchange_rate`；转账的转出腿走同一个分支，转入腿在工厂和 `change` 里单独算（进 `to_base_amount`）。折算的小数位从写死的 2 改成按币种（本位币的小数位由应用服务传进来，1.4.3 节）。

#### 1.4.2 外币消费和手续费

记一笔的币种和账户币种不同时（需求第 21 到 25 条）：`amount`/`currency_code` 存原币；`exchange_rate` 存“原币→账户币种”（自动来源按交易日期查，两币种都不是本位币时走交叉汇率，1.2.3 节）；`settled_amount` 存实扣金额（账户币种，默认原币 × 汇率，可改）；`base_amount = settled_amount × rate(账户币种→本位币)`。账户按实扣金额进余额（`settled_amount` 进合计，`amount` 不进——合计查询要改，1.4.4 节）。

手续费（需求第 25 条，D17）：实扣金额大于“原币金额 × 汇率按账户币种的小数位 `HALF_UP` 舍入”的折算值时（先舍再比），请求带 `recordFee = true` 就在同一个事务里多建一笔支出：分类“手续费”（预置分类里有，V0007:216）、账户和日期同这一笔、金额是差额（差额 = 实扣 − 舍入后的折算值，按账户币种的小数位舍入）、来源 `MANUAL`。它是独立的一笔，不写 `related_transaction_id`，之后可以单独改删（需求第 25 条“可以单独修改和删除”），删除原交易不带动它。差额小于等于 0 时请求带了 `recordFee` 按 `VALIDATION_FAILED` 拦（明细 `recordFee`）。响应照旧是原交易那一行（`TransactionResponse`），多一个可空的 `feeTransactionId` 指向代建的手续费行（没代建时为空）；同一个 `Idempotency-Key` 重放时返回同一份响应，两行的标识都不变。

**系统代建的行怎么找分类**（手续费、汇兑损益共用；需求第 25、33、34 条）：这三笔要落在预置的“手续费”“汇兑收益”“汇兑损失”分类上，而分类在 F-003 里可以改名、隐藏、合并、删除（`CategoryPolicyDomainService` 的 `hide`、`merge`、`delete`；`categories.is_preset` 现在不拦删除），按名字找会找不到。做法：`categories` 加一列 `template_id uuid NULL`（外键到 `category_templates`，迁移 V0019，按 `(type, name)` 回填已有的行；`Category.copyOfTemplate` 复制时写入，`CategoryTemplateView` 加 `id`）。应用服务按固定的预置行标识找：先按 `template_id`，找不到再按 `(type, name)`（回填之前就改了名的老账本），还找不到就在同一个事务里按预置行补建一个一级分类（被合并或删除了的情形）；找到但已隐藏的照用——隐藏只是不出现在选项里，系统代建的行不受“分类要状态正常”那条限制（`TransactionPolicy` 对用户选的分类照旧拦）。汇兑损益的收益、损失两个分类各找各的；手续费那笔在用户勾选时找。

#### 1.4.3 精度：`Money` 和校验

小数位超限拦下并提示、不自动舍入（2026-12-29 已确认，需求第 38 条）：和现状的口径一致——服务端本来就是拦的（`TransactionPolicyDomainService.checkAmountScale`，TransactionPolicyDomainService.java:169-183 里按 `scale()` 比较后抛 `TXN_AMOUNT_SCALE_EXCEEDED`），本设计把同一口径扩到币种字典的 0 到 4 位。

`Money` 的修改（shared/domain/model/Money.java）：

- `CONVERTED_SCALE = 2`（Money.java:16）删除；折算的位数由调用方按币种传入（D09）：本位币金额按本位币的小数位、差额按账户币种的小数位，一律 `HALF_UP`（需求第 39 条：中间值不舍入，只在落值时舍入）。
- `convert(exchangeRate, targetCurrency)`（Money.java:69-77）删除，收成 `multiply(factor, scale, roundingMode)` 一条路（D09）：主代码里聚合实际用的是 `multiply`（Transaction.java:439），`convert` 没有调用点（design-facts G12）；“汇率必须是正数”的检查挪到汇率的入口（1.2.4 节的网关和 2.4 节的请求校验）。
- `MoneyTest` 的 `convertsAndRoundsHalfUpToTwoDecimals`、`convertRejectsNonPositiveRate` 两个用例随删除调整；`multiplyUsesGivenScaleAndRounding` 保留。

校验的扩展：`checkAmountScale` 要改造——现状（TransactionPolicyDomainService.java:171-179）的第一个条件就是“交易的币种必须等于账户的币种”，不等于直接抛 `TXN_AMOUNT_SCALE_EXCEEDED`，小数位也是按账户币种取的（TransactionService.java:200 的 `decimalsOf(account.getCurrencyCode())`）；照 F-005 的行语义改成：收入支出行按**交易币种**核 `amount` 的小数位，`settledAmount` 非空时再按**账户币种**核它的小数位；“交易币种必须等于账户币种”的限制去掉（同币种的行走原来的路径，行为不变），编辑路径（`change` 前的同一道校验）一并。`RecordTransactionRequest` 的 `exchangeRate` 加校验（大于 0、小数位不超过 6，需求第 40 条，超出是 `VALIDATION_FAILED` 明细）；账户的期初余额和信用额度按账户币种的小数位核（F-002 遗留第 4 条的后一半）：`AccountService` 在 `create`（AccountService.java:116）、`update`（AccountService.java:181，内部含 `changeOpeningChecked`）的编排里加 `scale ≤ decimalsOf(账户币种)` 的检查，不满足抛 `ACT_AMOUNT_SCALE_EXCEEDED`（新错误码，2.6 节）。DTO 上的 `@Digits(fraction = 4)`（CreateAccountRequest.java:42、47，UpdateAccountRequest.java:42、47 同）保留——它是列精度的兜底，币种的规则更严、先触发。

#### 1.4.4 余额与合计

余额是算出来的（`Account` 上没有 `balance` 列，F-002 决策 02）：`TransactionRepositoryImpl.summarizeByAccount`（TransactionRepositoryImpl.java:91-122）两段 JPQL——`sumByAccountSide`（JpaTransactions.java:45-53，按类型收入/支出/转出分组）和 `sumByToAccount`（JpaTransactions.java:61-66，转入侧不过滤类型）。汇兑损益行是收入或支出类型、挂在转入账户名下（`account_id` = 转入账户），必须排除，否则余额重复计入（需求第 34 条、补充说明第 11 条）。改法：

- `sumByAccountSide` 加一个排除条件（参数传 `TransactionSource.FX_GAIN_LOSS`，JPQL 里 `t.source <> :exclude`）。
- `sumByToAccount` 不用改（汇兑损益行的 `to_account_id` 是空，进不了转入侧合计）。
- 外币消费行：合计改用 `coalesce(settled_amount, amount)`（账户按实扣记账，需求第 23 条；同币种行 `settled_amount` 为空，落回 `amount`）。
- 合计取的金额列不变（`amount`，按账户币种各自算，BR-06）。

流水列表的两个合计（`TransactionRepositoryImpl.search` 里对 `base_amount` 按 `sum`，TransactionRepositoryImpl.java:167-173）不改：汇兑损益行计入收支合计，这正是“收入 − 支出 = 现金净增加”恒等式的补口（补充说明第 11 条）。转账仍不计入（现有口径）。

账户列表的两项合计（`AccountTotals`，bookkeeping/application/dto/AccountTotals.java:10-15）语义改成“本位币口径”（需求第 44、45 条）：现金余额合计、信用欠款合计按各账户折算后的本位币金额相加；折算不出来的账户（该币种→本位币一条汇率都没有）不计入合计，它的名称进新增的 `unconvertedAccountNames` 字段（次序照账户列表），前端注明。折算按“最近一个有汇率数据的日期”（GR-16）：`ExchangeRateQueryService.rateToBase(账户币种, 本位币, 今天)` 的 `asOfDate` 口径，没有就是空；账户币种等于本位币时直接是 1、`asOfDate` 是今天（1.2.3 节的同币种分支，不查表）。单个账户的响应加 `baseBalance`（可空：折算不出的账户为空）和 `baseBalanceAsOf`（折算用的日期）。

#### 1.4.5 跨币种转账与汇兑损益的生成

跨币种转账（需求第 31、32 条）：转出金额必填；`conversionRate` 和 `toAmount` 至少给一个，都给以转入金额为准并反算汇率（反算值按 6 位小数 `HALF_UP` 记为 `MANUAL`）；都不给用当日自动汇率（`AUTO`，转出→转入走交叉汇率），取不到且用户没给是 `TXN_EXCHANGE_RATE_REQUIRED`，不能保存（需求第 37 条）。两腿的本位币金额：`amount × rate(转出→本位币)`、`toAmount × rate(转入→本位币)`，各按本位币的小数位舍入（两条腿的币种可能一个等于本位币、一个不等于；等于本位币的那条腿汇率是 1，1.2.3 节的同币种分支，不查表）。

汇兑损益（D06）：差额 = 转入腿本位币金额 − 转出腿本位币金额；大于 0 记收入（分类“汇兑收益”，V0007:130），小于 0 记支出（分类“汇兑损失”，V0007:276，金额取绝对值），等于 0 不记（需求第 33 条）；分类照 1.4.2 节“系统代建的行怎么找分类”。行的存法：`amount` = 差额绝对值、`currency_code` = 账本本位币、`exchange_rate` = 1、`base_amount` = 差额绝对值、`account_id` = 转入账户（流水列表里挂在它名下，需求第 34 条）、`related_transaction_id` = 转账行。这一笔记在“本位币”名下是这里定死的口径（需求补充说明第 11 条同口径：金额和币种按本位币记），不换算成转入账户的币种——差额本来就是本位币口径，换算回账户币种再折回来会引入两次舍入，破坏“收入 − 支出（本位币）= 现金净增加（本位币）”的恒等式；余额合计已排除它（1.4.4 节），所以挂在哪个账户名下只影响显示。《用户故事与操作流程》F-04 流程第 5 步“转账不计收支”指的是转账本体：转账两腿不计收支（现有口径，1.4.4 节），汇兑损益那一笔是收支流水，恒等式的补口正是它。

用例的编排（同一事务里改两个聚合，代码规范 3.8 第 2 条要求写明）：`TransactionService` 的转账分支在保存转账行之后，调新的领域服务 `FxSettlementDomainService`（`bookkeeping/domain/service`，纯函数）算差额和目标状态，再按“原来没有而新的差额不是 0 就建、有且仍是同向就改、方向变了就换类型和分类、差额变 0 就删（逻辑删除）”落库。收入支出带手续费时同事务里多建一笔（1.4.2 节）。

编辑跨币种转账（需求第 35 条）：金额、汇率、转入金额、日期、账户改了就整行重算，两腿本位币金额和汇兑损益跟着重算（同一个事务里，规则同上）；原来有汇兑损益而新差额是 0 时逻辑删除它。删除转账时把关联的汇兑损益行一起逻辑删除（同一事务，GR-20）。汇兑损益行本身不能单独改删：`change`、`delete` 对 `source = FX_GAIN_LOSS` 的行抛 `TXN_FX_NOT_EDITABLE`（新错误码）。

物理清除不用管次序：`fk_transactions_related` 带 `ON DELETE CASCADE`（3.2 节），物理删除转账行时数据库自动带走指向它的汇兑损益行——`TransactionMaintenanceJobs` 的按批清除（30 天，“两类各用一个循环按批删”，TransactionMaintenanceJobs.java:17）和 `LedgerDataPurgeService` 的解散清账都不用先删损益行再删转账行。数据库规范第 4 章默认不级联（有历史记录的对象只能归档，GR-19），这是设计写明的例外：汇兑损益行随转账增删改（需求第 34 条），离开转账行没有独立存在的意义；实现任务里给这两条清除路径补 V0018 之后的用例（3.3 节）。

#### 1.4.6 编辑时的汇率

需求第 27、28 条的语义：编辑外币交易时，请求带 `exchangeRate`（或转账的 `toAmount`/`conversionRate`）就按手动处理（来源 `MANUAL`）；带 `restoreAutoRate = true`（只对外币消费，转账带了是 `UNEXPECTED`，2.4 节）就把用户汇率清掉、按（可能改过的）交易日期重取自动汇率、实扣金额回到默认值、来源改 `AUTO`；什么都不带就保持原来源——自动的按新日期重取并重算，手动的只重算折算。来源是自动的行重取汇率之后，实扣金额跟着回到新汇率的默认值（原币金额 × 新汇率，按账户币种的小数位舍入）——请求没带 `settledAmount` 就这样落库，带了就用带的。**编辑时汇率所属的币种对变了**（交易的币种或账户的币种和原来不同）不沿用旧值：旧的手动汇率和实扣金额属于旧的币种对，币种对变了就没有意义了，按新建的规则重新解析——变成同币种的没有实扣、汇率取自动；仍是外币消费的，请求带了 `exchangeRate` 按手动，没带就按交易日期重取“原币→新账户币种”的自动汇率、实扣回默认值（原币金额 × 新汇率，按新账户币种的小数位舍入）、来源改 `AUTO`，请求带了 `settledAmount` 就用带的。“保持原来源、沿用原值”只在交易的币种和账户的币种都没变时适用。三类入口共用 `RecordTransactionRequest`，新字段全部可空，字段集的校验照 `memberProfileId` 的先例（该带的没带是 `REQUIRED`，不该带的带了是 `UNEXPECTED`；可选的布尔显式传 `false` 算没带）。

### 1.5 `account`：余额的折算

`account` 模块本身不改（账户的币种在 F-002 已有：创建时默认账本本位币、必须是已启用的币种，AccountService.java:122）。余额折算的输出在 `bookkeeping` 的响应层（1.4.4 节），折算用的汇率经 `currency` 的查询（总体架构 3.4 节的客户与供应商行：汇率的获取和折算只由 `currency` 提供）。账户可以建在任意启用的币种下（默认本位币），这是现状；期初余额、信用额度按账户币种核小数位（1.4.3 节）。

### 1.6 并发

写路径的锁现状：交易和账户的操作先按标识从小到大锁涉及的账户行，再锁分类行（TransactionService.java:52-61 的类注释、F-003 决策 04）；家庭操作先锁家庭的行（`FamilyRepository.findForUpdate`，FamilyRepository.java:29，F-004 决策 01）。账本的行现在没有任何写路径锁它。

F-005 写账本的行的路径有两处，对账本的行加排它锁（`findForUpdate`，`PESSIMISTIC_WRITE`）：`LedgerSettingsService.changeSettings`（改设置是“读聚合、改启用的币种集合、保存”的读改写，账本行的排它锁让同一账本的两次设置改动串行，后提交的不会整体覆盖先提交的启用清单；1.3 节的编排次序即锁的次序）和 `LedgerService.renameFamilyLedger`（家庭改名的联动，锁在家庭行之后，D16）。`LedgerSelectionService` 不用（只读用户自己的选择行）。

交易、账户的写路径不加账本行的锁。原来设计过“写路径对账本的行加共享锁（`FOR SHARE`）”，首要理由是“更换本位币期间同一账本的写入要等待”；M1 不做更换本位币（D07）后这个理由不存在了，共享锁随决策 08 的作废撤掉，交易、账户的写路径维持现状的锁次序（账户行 → 分类行）。本位币在 M1 固定是人民币、没有写路径改它，写路径读到的本位币不会中途变，不为它加锁。启用清单的变动影响的是校验：`AccountService.create` 读启用清单判币种（AccountService.java:119-124，`update` 在 AccountService.java:202 同口径），`changeSettings` 在自己的事务里持账本行的排它锁——两边不加共享锁时，停用币种和新建账户、记交易之间剩一个极小的竞争窗口，最坏结果是新账户或一笔新交易落在一个刚停用的币种上（同币种的交易本来就不受启用清单限制；外币消费的 `currency` 校验读的也是启用清单，2.4 节；它们的折算和流水都不受影响：汇率表不删、按币种对存；币种停用后每日任务不再为这个币种对取数，存量折算按 GR-16 的“最近一个有汇率数据的日期”），为这个窗口给每条写路径加锁不值。

家庭改名（`family` 行 → 账本行，D16）的次序保持账本行在家庭行之后；解散家庭的实际次序是 `family` 行（FamilyService.java:327）→ 账本数据的批量删除（FamilyService.java:338、LedgerDataPurgeService.java:48-54）→ 事务末尾 `markDeleted` 改账本的行（LedgerService.java:159-167，`findById` 加 `save`，没有显式的 `findForUpdate`）。F-005 新增的两处锁（`changeSettings`、`renameFamilyLedger`）都在各自事务的最前段拿；`changeSettings` 只锁账本的行、不碰家庭行和数据行，和家庭操作之间没有环，无死锁（家庭操作不锁账户/分类行——解散时清账本数据是 `LedgerDataPurgeService` 现有的批量删除路径，F-004 设计 1.7 节分析过的交错结论不变）。

补拉汇率在事务外（1.3 节第 4 步、5.1 节），不出网在事务内（代码规范 3.8 第 4 条）。

### 1.7 业务规则落在哪里

| 规则 | 位置 |
|---|---|
| 本位币必须在启用的币种里、启用币种至少含本位币（需求第 3 条） | `Ledger.changeSettings` 抛 `LedgerSettingsException`（挂 `SET_BASE_CURRENCY_NOT_ENABLED`，按 `checkBaseCurrencyIsEnabled` 的判定）；`CHECK` 不动（`ledgers` 表没有这个 `CHECK`，聚合是唯一道拦的，V0006 无此约束——由聚合保证，接口测试钉住） |
| 可启用的币种是预置清单里的（需求第 8 条） | `CurrencyQueryService.listAll` 是唯一来源；`LedgerSettingsService` 逐个核 `decimalsOf`/存在性（不在字典抛 `SET_CURRENCY_NOT_FOUND`） |
| 停用在用的币种不能停用（需求第 10 条） | `CurrencyUsageQuery`（`bookkeeping` 实现，含已归档账户）；聚合的第二道保险不做（跨聚合） |
| 停用币种不影响已有交易（需求第 11 条） | 字典行与汇率数据不删（迁移只追加、字典只增）；流水读取不按启用清单过滤（现状口径，接口测试钉住）（1.3 节） |
| 汇率大于 0、最多 6 位小数（需求第 40 条） | 网关写入时 `ExchangeRateMath`（6 位 `HALF_UP`，“最多 6 位小数”由写入前的舍入保证）；`exchange_rates.rate` 列 `CHECK (rate > 0)`（3.2 节）；请求侧 `@Digits(fraction = 6)` |
| 按交易日期取汇率的三段规则（需求第 18 条，GR-14、GR-15） | `ExchangeRateQueryService.rateToBase`（1.2.3 节，一条查询实现） |
| 取不到汇率不能保存（需求第 19、37 条） | `TransactionService` 编排，`TXN_EXCHANGE_RATE_REQUIRED` |
| 手动汇率只作用于当笔（BR-14，需求第 20 条） | 手动汇率只落在交易的 `exchange_rate`/`conversion_rate` 列，不进 `exchange_rates`（表只有 `'AUTO'`） |
| 实扣金额默认、可改、差额记手续费（需求第 22、25 条） | 表单默认在前端算；服务端核差额为正才允许 `recordFee`；手续费是独立行（1.4.2 节） |
| 本位币金额按本位币的小数位 `HALF_UP`（需求第 39 条，GR-13 的落地口径） | `Money.multiply` + 调用方传币种小数位（D09）；列 `numeric(19,2)` 容得下 0 到 2 位 |
| 原币、实扣、转出入金额按币种的小数位（需求第 38 条） | 改造后的 `checkAmountScale`：收入支出按交易币种核 `amount`、实扣按账户币种核（1.4.3 节）+ 账户侧 `ACT_AMOUNT_SCALE_EXCEEDED` |
| 账户余额按币种各自算（BR-06） | `summarizeByAccount`（现状，加排除条件 1.4.4 节） |
| 时点数按最近有数据的日期折算（GR-16，需求第 45 条） | `ExchangeRateQueryService.rateToBase(currency, base, 今天)`；折不出的账户不含进合计并注明（1.4.4 节） |
| 汇兑损益的方向、分类、绝对值、为 0 不记（需求第 33 条） | `FxSettlementDomainService`（1.4.5 节） |
| 手续费、汇兑损益落在预置的分类上，分类改名、隐藏、合并、删除之后照样落得下（需求第 25、33 条） | `categories.template_id`（V0019）加应用服务的查找：先按它、再按 `(type, name)`、都没有就补建（1.4.2 节） |
| 汇兑损益不进余额、随转账增删改（需求第 34、35 条） | `sumByAccountSide` 排除 `FX_GAIN_LOSS`；`TransactionService` 的同事务联动（GR-20） |
| 编辑的汇率语义（需求第 27、28 条） | `TransactionService` 的请求字段集（1.4.6 节） |
| 名称联动（需求第 7 条） | `FamilyService.update` 编排 `renameFamilyLedger`（D16） |

### 1.8 包结构

接口服务新增（都在 `io.github.cwowhappy.familyfinance` 下）：

- `currency/domain/`：`ExchangeRate`、`ExchangeRateId`（不单设，主键直接 UUID）、`ExchangeRateRepository`、`GatewayRate`；`domain/service/ExchangeRateMath`。
- `currency/application/`：`ExchangeRateQueryService`、`ExchangeRateRefreshService`、`ActiveLedgerCurrenciesQuery`（端口）、`dto/`（币种清单、汇率查询的响应）。
- `currency/infrastructure/client/`：`ExchangeRateGatewayProperties`、`FrankfurterExchangeRateGateway`、`FixedExchangeRateGateway`。
- `currency/api/`：`CurrencyController`。
- `currency/infrastructure/persistence/`：`ExchangeRateRepositoryImpl`、`JpaExchangeRates`。
- `currency/application/ExchangeRateMaintenanceJobs`、`config/ExchangeConfig`（网关装配和 `RestClient` 的 bean）。
- `ledger/application/`：`LedgerSettingsService`、`LedgerAccessService` 改（加 `requireManageLedgerSettings`）、`CurrencyUsageQuery`（端口）、`ActiveLedgerCurrenciesQueryImpl`（实现 `currency` 的端口）；`dto/ChangeLedgerSettingsRequest`。
- `ledger/domain/`：`Ledger` 改（`changeSettings`、`rename`）、`LedgerRepository` 改（`findForUpdate`；只被 `ledger.application` 用）；新增 `exception/SetErrorCode`（`SET_CURRENCY_NOT_FOUND`、`SET_CURRENCY_IN_USE`、`SET_BASE_CURRENCY_NOT_ENABLED`，2.6 节）和 `exception/LedgerSettingsException`（继承 `DomainException`，构造带 `SetErrorCode`——照 F-004 一个聚合一个异常类的先例 `FamilyException`；`changeSettings` 抛 `SET_BASE_CURRENCY_NOT_ENABLED`，`LedgerSettingsService` 在字典里核不到、端口报在用时抛另外两个）；`LedgerPermission.MANAGE_LEDGER_SETTINGS` 的注释随设置范围收窄改成“修改账本设置：启用的币种”（LedgerPermission.java:36 现在写的是“名称、图标、本位币和启用的币种”）。
- `ledger/api/`：`LedgerSettingsController`、`LedgerExchangeRateController`（汇率查询的接口在账本路径下，要先判账本可读，所以放 `ledger`）。
- `bookkeeping/application/`：`CurrencyUsageQueryImpl`；`TransactionService`、`AccountService` 改。
- `bookkeeping/domain/`：`Transaction`、`TransactionSource`、`Money`（在 `shared`）、`Account` 的校验路径改，`Category` 加 `templateId`、`CategoryTemplateView` 加 `id`；`domain/service/FxSettlementDomainService` 新增；`exception/TransactionErrorCode`、`exception/FundAccountErrorCode` 加取值。
- `account/application/`：`AuditLogService` 加一个方法；`domain/AuditAction` 加一个取值。

前端新增：`src/features/ledger/settings/`（账本设置页的表单组件）、`src/features/currency/`（币种清单与汇率的取数封装）、`src/app/(app)/settings/ledger/page.tsx`；改：`amount-rules.ts`（规则数组的工厂落这里）、`format-amount.ts`、`TransactionFields.tsx`（`amountRules()` 改调工厂、`TRANSACTION_FIELDS` 补新字段）、记账三表单、流水列表/筛选/详情、账户表单、首页、`AppShell` 导航。

## 2. 接口

错误码的模块前缀照接口设计 5.3 节：账本设置的规则用 `SET`（功能规格模块 13），多币种的规则用 `CUR`（模块 04），交易的规则用 `TXN`，账户的规则用 `ACT`；清单里都有，不新增模块码（D12，`LED` 不在清单里）。`SET_`、`CUR_`、`TXN_`、`ACT_` 开头的一律 422（接口设计第 5 章），403、404 用通用的。

### 2.1 币种

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/api/v1/currencies` | 要登录 | — | 200：`{ items: [CurrencyResponse] }`，按代码字典序 | —（全局字典，无业务错误） |

`CurrencyResponse`：`code`、`name`、`numericCode`、`decimals`、`symbol`（可空）。这个接口是全局字典（不在账本路径下，接口契约 2.3 节要求说明权限：只要求登录，任何登录用户可读，返回的是静态字典，无账本数据）。

### 2.2 账本的设置

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `PUT` | `/api/v1/ledgers/{ledgerId}/settings` | 个人账本所有者；家庭账本管理员（`MANAGE_LEDGER_SETTINGS`） | `{ enabledCurrencies: [] }`，整体替换 | 200：`LedgerResponse`（现有账本响应，`baseCurrency`、`enabledCurrencies` 已是它的字段；`baseCurrency` 照旧返回，只读） | 403；`VALIDATION_FAILED`（币种代码格式、`enabledCurrencies` 为空）；`SET_CURRENCY_NOT_FOUND`；`SET_BASE_CURRENCY_NOT_ENABLED`（启用清单缺本位币，需求第 3、13 条）；`SET_CURRENCY_IN_USE`（明细带在用账户名） |

路径照接口设计 2.1 节（账本下的资源把账本标识放在路径里、动作用子资源表达；设置是账本自身的属性，用 `settings` 子路径）。写接口不要求 `Idempotency-Key`（不改资金，F-004 的先例）。读取不另设接口：`GET /api/v1/ledgers/{ledgerId}` 现有响应已含 `type`、`name`、`baseCurrency`、`enabledCurrencies`（LedgerResponse，design-facts A.3），设置页直接用它。账本的类型不能修改：请求体里没有类型字段，设置页也不显示可改的类型（需求第 6 条）。本位币在 M1 不可改（需求第 46 条）：请求体里没有本位币的字段，只有启用的币种；响应里 `baseCurrency` 照旧返回（只读）。请求多带了 `baseCurrency` 这类未知字段时，按现状对未知字段的处理忽略：接口服务用的是 Jackson 3（gradle.lockfile:122，`tools.jackson.core:jackson-databind:3.1.9`），它的 `DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES` 默认关闭（未知字段忽略），仓库没有改这个默认（application.yml 没有 `spring.jackson` 的配置段；JsonConfig.java:22-28 的定制只在序列化侧）——多带的字段进不了 DTO，按只剩启用的币种保存。这条口径在集成测试里钉一条用例（3.3 节）。

### 2.3 汇率的查询

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/api/v1/ledgers/{ledgerId}/exchange-rates` | 账本可读（`READ`） | 查询参数 `date`（`YYYY-MM-DD`，必填）、`source`、`target`（三位代码，必填） | 200：`{ requestedDate, rate, rateDate, basis }`；`basis` 取 `ON_DATE`（那天有）、`LATEST`（不早于最新，用了最新的）、`NONE`（取不到，自动填不了）；`NONE` 时 `rate`、`rateDate` 为空（`null`），前端提示手动填写 | 403；`VALIDATION_FAILED`（日期格式、币种代码格式）；`SET_CURRENCY_NOT_FOUND` 复用于“币种不在账本启用的清单里” |

取不到汇率时返回 200 和 `basis: "NONE"`，不用 404——取不到汇率是表单的正常分支（需求第 19 条“可以继续填别的字段，但不能保存”），不是资源不存在。控制器是 `ledger/api` 的 `LedgerExchangeRateController`：先用 `LedgerAccessService` 判账本可读，再核 `source`、`target` 在账本启用的清单里（不在是 `SET_CURRENCY_NOT_FOUND`），然后调 `currency/application` 的 `ExchangeRateQueryService`。响应字段全部进 `required`、可空的标 `nullable`（契约测试的现状规则）。`rate` 的写法和 2.4 节汇率字段的口径一样：普通记法、削掉补的零、不带指数（7.20 输出 `"7.2"`，0.138889 输出 `"0.138889"`）。源币种等于目标币种时不查表，返回 `rate` `"1"`、`rateDate` 等于请求的日期、`basis` `ON_DATE`（1.2.3 节的同币种分支）。

### 2.4 记账、编辑、转账跟着变的

`RecordTransactionRequest`（新建和编辑共用）加字段（全部可空，语义见 1.4 节）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `currency` | String | 交易的币种；缺省账户币种。必须等于账户币种或为本账本启用的币种，否则 `VALIDATION_FAILED`（明细 `currency`） |
| `exchangeRate` | BigDecimal | 手动汇率，只属于外币消费（原币→账户币种）。大于 0、最多 6 位小数（需求第 40 条）；转账带了是 `UNEXPECTED`（转账的转出→转入汇率用 `conversionRate`） |
| `settledAmount` | BigDecimal | 实际扣款金额（账户币种）。新建时币种与账户不同必填（缺了 `REQUIRED`），编辑时可以省（没带按 1.4.6 节取默认值或沿用原值）；大于 0 |
| `recordFee` | Boolean | 差额记一笔手续费，只在新建外币消费时有意义（差额 ≤ 0 时带了是 `VALIDATION_FAILED` 明细 `recordFee`）；编辑带了是 `UNEXPECTED`（手续费是独立的一笔，需求第 25 条） |
| `toAmount` | BigDecimal | 跨币种转账的转入金额；用户没给时服务端按“转出金额 × 汇率”算并按转入币种的小数位 `HALF_UP` 舍入后落库，给了就按给的存（小数位按转入币种核） |
| `conversionRate` | BigDecimal | 手动汇率，只属于跨币种转账（转出→转入，需求第 31 条）。带了按手动处理（来源 `MANUAL`），`toAmount` 没给时按它算；两个都给以转入金额为准、汇率反算。大于 0、最多 6 位小数；同币种转账和收入支出带了是 `UNEXPECTED` |
| `restoreAutoRate` | Boolean | 恢复自动汇率（1.4.6 节），只属于外币消费的编辑；转账带了是 `UNEXPECTED` |

字段集规则（新建和编辑共用一个请求对象，按“新建还是编辑”“转账还是收入支出”“交易的币种是否等于账户的币种”判；`UNEXPECTED` 一次只报先命中的那一条，照“转账带了分类”的先例）：

| 情形 | 不认的字段（带了是 `UNEXPECTED`） |
|---|---|
| 转账（新建和编辑，不论两个账户的币种） | `currency`、`exchangeRate`、`settledAmount`、`recordFee`、`restoreAutoRate` |
| 转账、两个账户的币种相同 | 上面五个之外再加 `toAmount`、`conversionRate` |
| 收入支出（新建和编辑，不论币种） | `toAmount`、`conversionRate`（按类型判，在锁账户之前） |
| 收入支出、交易的币种等于账户币种（新建和编辑） | `currency` 以外的六个新字段 |
| 收入支出、编辑（不论币种） | `recordFee` |

锁账户之后判的那几条，次序是 `currency` → 同币种时的 `toAmount`、`conversionRate` → `exchangeRate` → `settledAmount` → `recordFee` → `restoreAutoRate`（用例 FX-I09、FX-I14 钉住）。可选布尔（`recordFee`、`restoreAutoRate`）显式传 `false` 算没带，只有 `true` 算带了——前端把整个表单对象序列化时会把无操作的 `false` 一并带上。转账的跨币种分支：`conversionRate`、`toAmount` 都缺且自动汇率取不到是 `TXN_EXCHANGE_RATE_REQUIRED`。`settledAmount` 的 `REQUIRED` 只在新建时核，编辑时的取值见 1.4.6 节。

`TransactionResponse` 加字段：`settledAmount`（可空）、`exchangeRateSource`（`AUTO`、`MANUAL`）、`feeTransactionId`（可空：只在记一笔的响应里有值，指向同一次请求代建的手续费那一笔，决策 17）、`toCurrency`、`toAmount`、`toExchangeRate`（转入币种→本位币）、`toBaseAmount`、`conversionRate`（转账行必填语义、收支行空）、`relatedTransactionId`（汇兑损益行指向转账）。金额字段的输出按币种的小数位（2.5 节）；汇率字段（`exchangeRate`、`toExchangeRate`、`conversionRate`）在组装层削掉列补的零再输出——`numeric(24,10)` 的列读出来一律 10 位小数，现状的 `exchangeRate` 就输出 `"1.0000000000"` 这样十位的字符串（TransactionResponse.java:96 原样透传，V0010:10），削尾零后按普通记法输出、不带多余的零，输入侧仍是最多 6 位小数（需求第 40 条）。`TransactionListResponse`、详情、筛选（金额区间照旧按账户币种的原币金额比，不跨币种——区间筛选对混合币种的意义由流水列表的折算列承担，不在 M1 扩）不变。

错误码的新增（都在各自模块的 `ErrorCode` 枚举里）：

| 取值 | 什么时候 | 模块 |
|---|---|---|
| `TXN_EXCHANGE_RATE_REQUIRED` | 取不到自动汇率、用户也没给手动汇率（需求第 19、37 条） | `TXN_` |
| `TXN_FX_NOT_EDITABLE` | 单独修改或删除汇兑损益行（需求第 34 条） | `TXN_` |
| `TXN_EXCHANGE_RATE_INVALID` | 手动汇率不是正数或超过 6 位小数的领域兜底（接口层 `@Digits` 先拦） | `TXN_` |
| `ACT_AMOUNT_SCALE_EXCEEDED` | 期初余额、信用额度的小数位超过账户币种的规定 | `ACT_` |
| `SET_BASE_CURRENCY_NOT_ENABLED` | 提交的启用清单不含本位币（需求第 3、13 条） | `SET_` |
| `SET_CURRENCY_NOT_FOUND` | 启用了字典里没有的币种；汇率查询的币种不在账本启用清单 | `SET_` |
| `SET_CURRENCY_IN_USE` | 停用有账户在用的币种（需求第 10 条，明细带账户名） | `SET_` |

### 2.5 账户、合计、默认值跟着变的

| 接口 | 变化 |
|---|---|
| `GET`、`POST`、`PUT` 账户 | 金额字段照旧收字符串；响应的 `openingBalance`、`creditLimit`、`balance` 按账户币种的小数位输出（`"12.50"`，不再带列的 4 位，需求第 41 条）；余额之外加可空的 `baseBalance`、`baseBalanceAsOf`（1.4.4 节；账户币种等于本位币时是今天，页面上只在账户币种不是本位币时显示折算日期） |
| `GET /accounts` 的 `totals` | `cashBalance`、`creditOutstanding` 改为本位币口径（只含折算得出来的账户），加 `unconvertedAccountNames`（1.4.4 节） |
| `GET /transactions`、详情 | 每项加 2.4 节的新字段；两个合计不变口径（本位币），汇兑损益行计入收支合计 |
| `GET /transaction-defaults` | 不变（默认值的账户和分类与币种无关） |
| `GET /ledgers`、`GET /ledgers/{ledgerId}` | 不加字段（设置页用现有字段就够）；`enabledCurrencies` 的输出排序固定为代码字典序（现在是 `LinkedHashSet` 的插入序，design-facts G8，顺手钉死） |

金额小数位在哪一层统一（D10）：在 DTO 组装层（`AccountResponse.of`、`TransactionResponse.of`、合计的拼装），由应用服务把涉及币种的小数位取好传进去，`setScale(decimals, HALF_UP)` 后输出；序列化器不做（`JsonConfig` 的定制是全局的，拿不到币种），查询层不改（保留列精度）。照 `AccountService` 拼 422 明细时的先例（AccountService.java:405-417：按 `decimalsOf` 舍入输出）。

### 2.6 业务规则的错误码

见 2.4 节的表。`SET_` 的枚举类放 `ledger/domain/exception/SetErrorCode`（前缀跟功能规格模块 13 走，照 F-004 决策 18 的先例——枚举类名跟模块、前缀跟功能规格）。`CUR_` 这次没有取值：币种字典和汇率查询的失败要么是格式（`VALIDATION_FAILED`）、要么挂在账本设置（`SET_`）、要么是取不到（`basis: "NONE"` 的正常分支）；等 FS-CUR-07 汇率走势（P2）或导入（FS-IMP）用到汇率规则时再启用 `CUR_`。

### 2.7 认证、授权和账本隔离

| 接口 | 谁可以调 | 别人的账本/无权时 |
|---|---|---|
| `GET /api/v1/currencies` | 任何登录用户 | —（无账本数据；未登录 401） |
| `PUT /api/v1/ledgers/{ledgerId}/settings` | 个人账本所有者；家庭账本管理员 | 成员 403（不返回数据）；别的用户、别的家庭对任何账本 403（`LedgerAccessService` 统一判，照现状） |
| `GET /api/v1/ledgers/{ledgerId}/exchange-rates` | 账本可读的角色（含家庭成员） | 无权 403；`source`/`target` 不在本账本启用清单是 422 |
| `POST`、`PUT`、`DELETE /ledgers/{ledgerId}/transactions` | 照现状（`RECORD_TRANSACTION`、`MODIFY_TRANSACTION`）；汇兑损益行的改删一律 422 `TXN_FX_NOT_EDITABLE`（对有权限的用户也是） | 照现状 403 |
| 账户、合计相关 | 照现状 | 照现状 |

都要登录（安全设计 4.2 节的默认拒绝），“必须先改密码”的过滤照旧拦新接口；写接口过同源校验（`SameOriginRequestFilter`），不用另配。设置接口限流不适用（照 F-004 对家庭写接口的结论：不改资金、失败是明确错误）。

## 3. 数据

### 3.1 迁移文件

现有迁移到 `V0015`（design-facts C.17 的清单），下一个编号是 `V0016`。已合并的迁移不改，只追加这五个：

| 文件 | 做什么 |
|---|---|
| `V0016__create_exchange_rates.sql` | 建 `exchange_rates`（1.2.2 节的表） |
| `V0017__seed_currencies.sql` | 币种种子从 1 行扩到 31 行（3.2 节的清单），`INSERT … ON CONFLICT (code) DO NOTHING` |
| `V0018__extend_transactions_for_multi_currency.sql` | `transactions` 加 8 列、改两个 `CHECK`、加约束和索引（1.4.1 节） |
| `V0019__link_categories_to_templates.sql` | `categories` 加 `template_id uuid NULL`（外键 `fk_categories_template` 到 `category_templates`，外键列建索引 `ix_categories_template_id`——数据库规范 6.1），按 `(type, name)` 回填已有的行（1.4.2 节“系统代建的行怎么找分类”） |
| `V0020__widen_audit_actions_for_ledger.sql` | 放宽 `ck_audit_logs_action`：删掉旧约束，按现有 10 个取值加 `LEDGER_SETTINGS_CHANGED` 重建（照 V0015 的写法）；同一条迁移给 `audit_logs` 加 `detail text NULL`（审计正文的落点，5.6 节——文件头注释写明这两件事） |

每个文件开头照 `V0010` 的写法加注释，写明属于 F-005（数据库规范 5.4）。没有别的预置数据。

### 3.2 各表

`V0016__create_exchange_rates.sql`：

```sql
CREATE TABLE exchange_rates (
    id              uuid           PRIMARY KEY,
    source_currency varchar(3)     NOT NULL,
    target_currency varchar(3)     NOT NULL,
    rate_date       date           NOT NULL,
    rate            numeric(24,10) NOT NULL,
    source          text           NOT NULL,
    created_at      timestamptz    NOT NULL,
    updated_at      timestamptz    NOT NULL,
    CONSTRAINT fk_exchange_rates_source_currency FOREIGN KEY (source_currency) REFERENCES currencies (code),
    CONSTRAINT fk_exchange_rates_target_currency FOREIGN KEY (target_currency) REFERENCES currencies (code),
    CONSTRAINT ux_exchange_rates_pair_date UNIQUE (source_currency, target_currency, rate_date),
    CONSTRAINT ck_exchange_rates_rate CHECK (rate > 0),
    CONSTRAINT ck_exchange_rates_source CHECK (source = 'AUTO')
);
-- 按币种对和日期查（取汇率走 ux_exchange_rates_pair_date 的前缀；对端外键 fk_exchange_rates_target_currency 另建索引）
CREATE INDEX ix_exchange_rates_target_currency ON exchange_rates (target_currency);
```

说明：列名和类型照数据库规范（`uuid` 主键、`numeric(24,10)` 的汇率列、`ux_`/`fk_`/`ck_` 命名）；`CHECK` 只防非正数，照既有 `transactions.exchange_rate` 的口径（V0010:41）——带标度的 `numeric` 列存入的值一律补齐到声明的标度（10 位），`scale()` 区分不了写入精度，“最多 6 位小数”由写入前的舍入保证（`ExchangeRateMath`，1.2.5 节），列仍给 10 位余量，和既有 `exchange_rate` 列一致（V0010:10）；方向语义见 D01，规格 2.2 的“目标币种=账本的本位币”按“每个账本各取自己需要的币种对”落地（补充说明第 15 条），表本身不分账本。`source` 只认 `'AUTO'`：手动的汇率不进这张表（数据模型 3.4 节第 4 条），规格 2.2 来源枚举里的“手动”取值在表上不存在。不映射 `created_by`（全局字典行，系统写入）。

`V0017__seed_currencies.sql` 的清单（31 行，含既有人民币；都是 Frankfurter 支持的法定货币，D11；`decimals` 按 ISO 4217 的惯例）：

| 代码 | 数字码 | 名称 | 小数位 | 符号 |
|---|---|---|---|---|
| CNY | 156 | 人民币 | 2 | ¥（V0005 已有，不重复插入） |
| USD | 840 | 美元 | 2 | $ |
| EUR | 978 | 欧元 | 2 | € |
| JPY | 392 | 日元 | 0 | ¥ |
| GBP | 826 | 英镑 | 2 | £ |
| HKD | 344 | 港元 | 2 | HK$ |
| MOP | 446 | 澳门元 | 2 | MOP$ |
| TWD | 901 | 新台币 | 2 | NT$ |
| KRW | 410 | 韩元 | 0 | ₩ |
| SGD | 702 | 新加坡元 | 2 | S$ |
| MYR | 458 | 马来西亚林吉特 | 2 | RM |
| THB | 764 | 泰铢 | 2 | ฿ |
| PHP | 608 | 菲律宾比索 | 2 | ₱ |
| IDR | 360 | 印度尼西亚盾 | 2 | Rp |
| VND | 704 | 越南盾 | 0 | ₫ |
| INR | 356 | 印度卢比 | 2 | ₹ |
| AUD | 036 | 澳元 | 2 | A$ |
| NZD | 554 | 新西兰元 | 2 | NZ$ |
| CAD | 124 | 加元 | 2 | C$ |
| CHF | 756 | 瑞士法郎 | 2 | CHF |
| SEK | 752 | 瑞典克朗 | 2 | kr |
| NOK | 578 | 挪威克朗 | 2 | kr |
| DKK | 208 | 丹麦克朗 | 2 | kr |
| PLN | 985 | 兹罗提 | 2 | zł |
| CZK | 203 | 捷克克朗 | 2 | Kč |
| HUF | 348 | 福林 | 2 | Ft |
| TRY | 949 | 土耳其里拉 | 2 | ₺ |
| RUB | 643 | 俄罗斯卢布 | 2 | ₽ |
| BRL | 986 | 巴西雷亚尔 | 2 | R$ |
| MXN | 484 | 墨西哥比索 | 2 | Mex$ |
| ZAR | 710 | 南非兰特 | 2 | R |

（31 行里 `CNY` 靠 `ON CONFLICT DO NOTHING` 跳过，实际新增 30 行。AED、SAR 等中东币种没进清单的理由：M1 面向家庭记账，清单取“常用 + Frankfurter 有”的交集里的 30 种；以后要加，新增一条迁移即可（数据模型 3.10 节）。）

`V0018__extend_transactions_for_multi_currency.sql`：

```sql
ALTER TABLE transactions ADD COLUMN exchange_rate_source text NOT NULL DEFAULT 'AUTO';
ALTER TABLE transactions ADD COLUMN settled_amount numeric(19,4);
ALTER TABLE transactions ADD COLUMN to_currency_code varchar(3);
ALTER TABLE transactions ADD COLUMN to_amount numeric(19,4);
ALTER TABLE transactions ADD COLUMN to_exchange_rate numeric(24,10);
ALTER TABLE transactions ADD COLUMN to_base_amount numeric(19,2);
ALTER TABLE transactions ADD COLUMN conversion_rate numeric(24,10);
ALTER TABLE transactions ADD COLUMN related_transaction_id uuid;

-- 既有转账行补两腿（都是同币种、汇率 1）
UPDATE transactions SET to_currency_code = currency_code, to_amount = amount,
       to_exchange_rate = exchange_rate, to_base_amount = base_amount, conversion_rate = exchange_rate
WHERE type = 'TRANSFER';

ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_to_currency_code FOREIGN KEY (to_currency_code) REFERENCES currencies (code);
ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_related FOREIGN KEY (related_transaction_id, ledger_id)
    REFERENCES transactions (id, ledger_id) ON DELETE CASCADE;
-- ON DELETE CASCADE 是数据库规范第 4 章“默认不级联”之外在设计里写明的例外：汇兑损益行
-- 随转账增删改（需求第 34 条），物理清除转账行时由数据库连带删掉指向它的损益行，
-- 两条按批清除路径不必先删损益行（设计 1.4.5 节）。

ALTER TABLE transactions DROP CONSTRAINT ck_transactions_source;
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_source CHECK (source IN ('MANUAL', 'RECURRING_BILL', 'INVESTMENT_INCOME',
    'INSURANCE_PREMIUM', 'LOAN_REGISTRATION', 'BORROWING_REGISTRATION', 'IMPORT',
    'CROSS_LEDGER', 'LOAN_REPAYMENT_OFFSET', 'FX_GAIN_LOSS'));

ALTER TABLE transactions DROP CONSTRAINT ck_transactions_by_type;
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_by_type CHECK (
    (type = 'TRANSFER' AND to_account_id IS NOT NULL AND category_id IS NULL AND principal_amount IS NULL
        AND settled_amount IS NULL AND related_transaction_id IS NULL
        AND to_currency_code IS NOT NULL AND to_amount IS NOT NULL AND to_exchange_rate IS NOT NULL
        AND to_base_amount IS NOT NULL AND conversion_rate IS NOT NULL)
    OR (type IN ('INCOME', 'EXPENSE') AND to_account_id IS NULL AND category_id IS NOT NULL
        AND to_currency_code IS NULL AND to_amount IS NULL AND to_exchange_rate IS NULL
        AND to_base_amount IS NULL AND conversion_rate IS NULL
        AND ((source = 'FX_GAIN_LOSS' AND related_transaction_id IS NOT NULL AND settled_amount IS NULL)
          OR (source <> 'FX_GAIN_LOSS' AND related_transaction_id IS NULL))));
```

（`ck_transactions_by_type` 上面就是迁移 V0018 的正式文本，逐条对应 1.4.1 节的表：转账行要求 `to_currency_code`、`to_amount`、`to_exchange_rate`、`to_base_amount`、`conversion_rate` 全部非空、实扣和关联为空；收入支出行两腿的五列全部为空、`settled_amount` 可空且为正；汇兑损益行 `related_transaction_id` 非空且 `settled_amount` 为空，其余行 `related_transaction_id` 为空——即 `(source = 'FX_GAIN_LOSS') = (related_transaction_id IS NOT NULL)`。）

```sql
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_amounts CHECK (
    (settled_amount IS NULL OR settled_amount > 0)
    AND (to_amount IS NULL OR to_amount > 0)
    AND (to_exchange_rate IS NULL OR to_exchange_rate > 0)
    AND (conversion_rate IS NULL OR conversion_rate > 0));
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_exchange_rate_source CHECK (
    exchange_rate_source IN ('AUTO', 'MANUAL'));

-- 汇兑损益按转账找（编辑、删除转账时联动）。列带上 ledger_id：fk_transactions_related 是复合外键，
-- SchemaMatchesDesignMigrationTest.foreignKeyColumnsAreIndexed（F-002 的 ACC-D11）要求外键的列恰好是某个索引开头的列，
-- 所以索引建成 (related_transaction_id, ledger_id)；按 related_transaction_id 找行时它仍是这个索引的前缀
CREATE INDEX ix_transactions_related_transaction_id ON transactions (related_transaction_id, ledger_id);
-- 转入币种的外键列要有索引（数据库规范 6.1）
CREATE INDEX ix_transactions_to_currency_code ON transactions (to_currency_code);
```

说明：金额、汇率列的类型沿用数据库规范第 4 章的既有口径（`numeric(19,4)`、`numeric(24,10)`、`numeric(19,2)`）；`to_base_amount` 用 `numeric(19,2)` 的理由同 `base_amount`——本位币金额的小数位由本位币决定（0 到 2），列只定上限。

### 3.3 期望值的 CSV 和写死清单要改的地方

- `SchemaMatchesDesignMigrationTest`（services/api/src/test/java/io/github/cwowhappy/familyfinance/schema/SchemaMatchesDesignMigrationTest.java）：`BUSINESS_TABLES` 和 `TABLE_LIST` 从 17 张加到 18 张（加 `exchange_rates`，按迁移建表的顺序排在清单末尾——V0016 是最新的建表迁移，不紧跟 `currencies`）；`EXPECTED_FOREIGN_KEYS` 加 `fk_exchange_rates_source_currency`、`fk_exchange_rates_target_currency`、`fk_transactions_to_currency_code`、`fk_transactions_related`；`expected-columns.csv` 加 `exchange_rates` 的 8 行、`transactions` 的 8 个新列、`audit_logs` 的 `detail` 列（V0020）、`categories` 的 `template_id` 列（V0019）；`EXPECTED_FOREIGN_KEYS` 再加 `fk_categories_template`；`expected-indexes.csv` 加 `ux_exchange_rates_pair_date`、`ix_exchange_rates_target_currency`、`ix_transactions_related_transaction_id`（列是 `related_transaction_id, ledger_id`，3.2 节）、`ix_transactions_to_currency_code`、`ix_categories_template_id`（V0019）。类注释里的“十七张业务表”改十八张。
- `TransactionsMigrationTest`：F-004 测试与验收遗留第 11 条点名的问题——它写死了 `member_profile_id` 是 `transactions` 的最后一列（features/F-004-family/testing/README.md:146），V0018 加列后这条会红。改法照它自己写明的口径：写死清单更新成新的最后一列（`related_transaction_id`），并把“最后一列”的断言改成“列清单包含 F-002 以来的全部列名”这类不易再破的写法（同时更新 features/F-004 的遗留清单标注，第 6 章第二张表）。
- 清除路径的用例（1.4.5 节的级联）：实现任务里补 V0018 之后的两条物理清除用例——`TransactionMaintenanceJobs` 的按批清除删到转账行时，指向它的汇兑损益行连带删掉、不报外键违规；`LedgerDataPurgeService` 解散家庭清账本数据时，转账行和损益行同批同在也能清干净。
- 账本设置接口未知字段的用例（2.2 节的口径）：集成测试补一条——`PUT /ledgers/{ledgerId}/settings` 的请求体多带 `baseCurrency` 时忽略该字段，断言 200、响应的 `baseCurrency` 仍是原值（人民币）、启用的币种按请求保存——钉住需求第 46 条“接口没有改本位币的参数”和 Jackson 3 默认忽略未知字段的口径。
- 账本聚合的往返用例（F-001 执行记录留下的：features/F-001-sign-in-and-ledger/execution/README.md:158“聚合还没有修改的方法……出现修改账本的方法时补一个往返用例”）：`changeSettings` 是第一个修改 `Ledger` 聚合的入口，`EnabledCurrency` 从表按传入的集合增删（`orphanRemoval = true`，Ledger.java:80）——集成测试补一条：停用一个、启用另一个后重读聚合并直接查 `ledger_currencies`，断言从表的行不多、不丢、停用再启用能往返（SET-D03）。
- 同一账本两次设置改动串行（1.6 节的排它锁）：并发两次 `PUT …/settings` 传不同的集合，断言都 200、最终启用的币种是后提交的那次、两条审计正文的改前改后首尾相接（先提交的“改后”等于后提交的“改前”）——没有锁时后一条审计的“改前”会是过期的值（SET-C01）。
- `OpenApiContractTest` 的 `FEATURE_ENDPOINTS`：现在 51 条（OpenApiContractTest.java:42-99，G17），加 `GET /api/v1/currencies`、`PUT /api/v1/ledgers/{ledgerId}/settings`、`GET /api/v1/ledgers/{ledgerId}/exchange-rates` 三条，变 54 条；`@DisplayName` 里的数量和注释逐 feature 的计数跟着改。接口变了先 `./gradlew exportOpenApi` 重新导出 `openapi.json`，前端 `pnpm gen:api` 重新生成类型（CLAUDE.md:50、CLAUDE.md:65）。

## 4. 页面与交互

### 4.1 路由与导航

| 路由 | 内容 | 登录 |
|---|---|---|
| `/settings/ledger` | 账本设置页 | 要登录。服务端组件取 `GET /ledgers/{ledgerId}` 和 `GET /currencies`，表单是客户端组件 |

导航加一项“账本设置”（`AppShell` 的 `NAV_ITEMS`，apps/web/src/features/app-shell/components/AppShell.tsx:17-25，排在“分类与标签”之后），指向当前账本的设置（需求补充说明第 18 条）。

### 4.2 账本设置页

从上到下：账本的类型和名称（只读文本，家庭账本名称旁注“随家庭名称”）；本位币（只读显示，M1 固定人民币，没有更换的入口——需求第 46 条）；启用的币种（多选，选项是 2.1 清单接口的全量、经 4.10 的缓存，已启用的预选；不做停用前的预检——保存失败后按 `SET_CURRENCY_IN_USE` 的明细提示是哪些账户在用，明细展示在表单上方）；“保存”按钮。可编辑与否：个人账本恒可编辑（权限矩阵里所有者是 `true`），家庭账本按家庭接口的 `myRole` 判（`FamilyResponse.myRole`，apps/web/src/lib/api/types.gen.ts:119），成员打开时表单只读、按钮不显示（需求第 4 条的“成员能看到设置”）；个人账本和家庭账本各是当前账本的一份（切换器换账本后页面数据跟着换，靠现有的布局刷新机制）。保存成功后 `router.refresh()`（本页和别处的启用币种相关显示同步换）。

### 4.3 记一笔

- **币种**：账户选好后显示“币种”下拉，默认所选账户的币种，选项是账本启用的币种（需求第 21 条）；账本只启用一个币种时不显示这一项（行为和现在完全一样，需求第 51 条）。
- 币种等于账户币种：表单和现在一样，没有汇率。
- 币种不同（外币消费）：显示“汇率”（默认按交易日期带出，`GET /exchange-rates?date=…&source=交易币种&target=账户币种`；带出后显示折算金额 = 原币 × 汇率）和“实际扣款金额”（默认折算金额，可改）；改汇率或原币时折算和实扣的默认值实时重算（decimal.js，T-26）；实扣大于折算时出现“把差额记一笔手续费”的勾选框，差额按账户币种显示（如“把差额（0.10 HKD）记一笔手续费”，4.9 节的 `formatWithCurrency`——账户不是人民币时不写死 `¥` 符号），默认不勾（需求第 25 条）。
- 接口 422 明细的落位：`TransactionFields` 的 `TRANSACTION_FIELDS` 白名单（TransactionFields.tsx:197-206）补 `exchangeRate`、`settledAmount`、`toAmount`——明细对得上输入框才落到输入框下，否则全落在表单上方（转账表单同理）。
- 取不到汇率（`basis: "NONE"` 或请求失败）：提示“取不到这一天的自动汇率，可以手动填写或稍后重试”，汇率输入框放开着用户手填，其余字段照常；不填汇率时保存按钮给出 422 的说明（需求第 19 条）。
- 账户币种不是本位币、交易币种和账户相同：不显示汇率字段，表单下方显示按自动汇率折算的本位币金额（取不到时同样提示、不能保存，需求第 26 条——补充说明第 13 条：这个情形不提供手动汇率）。

### 4.4 转账

两个账户币种相同：表单和现在一样（需求第 30 条）。币种不同：显示“汇率”（默认自动，转出→转入）和“转入金额”（默认转出 × 汇率，可改）；改哪个另一个跟着反算，以最后改的为准（需求第 31 条；反算用 decimal.js）；自动汇率取不到且两者都空时不能保存。表单下方预览两条腿折算本位币的金额和预计的汇兑损益（正负和金额），让用户保存前看到差额。

### 4.5 流水列表、详情、编辑

- **列表**：外币行（交易币种 ≠ 账本本位币，或带实扣金额）在金额后面显示原币金额（带币种代码）和折算的本位币金额两行（需求第 42、43 条）；汇兑损益行显示类型标签“汇兑收益/汇兑损失”、挂在转入账户名下，金额不加收支的正负号前缀（它不进余额）；转账行（跨币种）金额后面显示转入金额（带币种）。
- **详情**：原币金额、汇率（带来源标记“自动/手动”）、实扣金额（有才显示）、本位币金额逐行展示；汇兑损益行显示它关联的转账（链接到那笔转账的详情），没有编辑入口。
- **编辑**：外币交易可改原币金额、币种、汇率、实扣金额；手动来源的显示“恢复自动汇率”按钮，点了汇率换回交易日期的自动值、实扣回默认、来源标自动（需求第 27 条）；改日期时自动来源的按新日期重取（表单里汇率输入框的值随之刷新），手动的保持（需求第 28 条）。汇兑损益行不能进入编辑（列表和详情都不给入口，接口也拦）。
- **筛选**：金额区间照旧（原币口径）；加不了币种筛选（M1 的分类筛选已可检出汇兑收益/损失，需求补充说明第 10 条的落法）。

### 4.6 账户的新建和编辑

币种下拉已有（默认本位币，选项是账本启用的币种）；停用的币种不再出现在选项里（账本接口给的就是启用清单）。期初余额、信用额度的校验按所选币种的小数位（4.9 节的规则工厂）；已选币种的“最多两位”文案换成“最多 N 位小数”（N=0 时“日元最多 0 位小数”，需求第 38 条）。有交易后不能改币种（现状，`changeTypeAndCurrency` 已拦）。

### 4.7 首页

账本信息区照旧显示本位币（`LedgerOverview` 已显示，`CURRENCY_NAMES` 映射随币种清单扩，不写死）；两项合计显示本位币金额，有折算不出的账户时在合计下方注一行“N 个账户的余额未折算（没有汇率数据），不计入合计”，列出账户名（需求第 45 条）；账户列表里外币账户余额旁显示折算的本位币金额（接口的 `baseBalance`，空就不显示）。

### 4.8 页头

页头不加本位币：首页和设置页都展示本位币，页头保持账本名（多一项信息对切换账本的主路径没有帮助）。写在这里是为了把“要不要显示”落成结论，不再开放。

### 4.9 金额的输入规则和显示

- `amount-rules.ts`：`AMOUNT_PATTERN`（apps/web/src/lib/amount-rules.ts:9，写死两位）保留为“两位小数”的默认；加 `amountRulesForDecimals(decimals)` 工厂，生成“空、数字、整数最多 15 位、小数最多 `decimals` 位、大于 0”的规则数组，顺序不变；文案的拼法是“{币种名}最多 N 位小数”（需求第 38 条的例子“日元最多 0 位小数”），所以工厂是 `amountRulesForDecimals(decimals, currencyName?)`，第二个参数可选、不传时是“金额最多 N 位小数”（流水筛选的金额区间用这一种）。工厂和它需要的数字格式、整数/小数位的助手一起落在 `amount-rules.ts`，是规则数组的单一来源（代码规范 4.5 第 4 条的“只有一份”）；`TransactionFields` 的 `amountRules()`（apps/web/src/features/transactions/components/TransactionFields.tsx:157-178，有意放行负号让“大于 0”去报错的那一份）改成调工厂并传 2——导出名和调用方式不变，三个表单的调用点（RecordTransactionForm.tsx:194、TransferForm.tsx:134、TransactionForm.tsx:209）不用改。传参逐个改：记一笔/转账/编辑表单按交易币种（账户币种）传；账户表单按账户币种传（期初余额可负，不带最后一条，现状）；流水筛选的金额区间保持两位默认（原币口径以人民币为主，不按币种收紧——筛选项没有单一币种的上下文，写成这条结论）。
- `format-amount.ts`：`formatAmount(amount, { sign })`（apps/web/src/lib/format-amount.ts:15-35）加第二个选项 `decimals`（缺省 2，行为不变）；加 `formatMoney(amount, { decimals, sign })` 输出“1,000.00”，加 `formatWithCurrency(amount, currencyCode, …)` 输出“1,000.00 USD”（外币带代码、本位币不带后缀，需求第 42 条）。现有 7 处显示调用、分布在 5 个组件（TransactionAmount.tsx:25、TransactionDetail.tsx:116、TransactionTotals.tsx:24-25、AccountListItem.tsx:25、AccountTotals.tsx:20、23）逐个决定：只用本位币金额的（合计、折算列）传 `decimals` 不带后缀；原币金额按交易币种带后缀。没有启用外币的账本所有页面显示不变（`decimals` 缺省 2、无后缀，需求第 51 条）。
- 测试：`format-amount.test.ts`、`amount-rules` 的用例加 0 位、3 位、4 位小数的参数行（日元不显示小数，需求第 42 条）。

### 4.10 数据怎么取

- **币种清单**：`features/currency/api.ts` 的 `fetchCurrencies()`，TanStack Query 缓存（`staleTime: 24h`——字典只在发版迁移时变）；小数位的查找给一个 `decimalsOf(code)` 的同步助手（从缓存读，读不到静默回落 2——前端的 `src/` 里不写 `console`，CLAUDE.md:222，回落是兜底不是异常路径，2 位是清单里绝大多数币种的值）。
- **汇率**：表单在“币种 ≠ 账户币种（或转账两账户币种不同）”且日期已选时发 `GET /exchange-rates`；键含日期和币种对，Query 缓存 `staleTime: 10 分钟`（汇率一天一更，同表单反复改金额不发新请求）；失败降级为可手填（4.3 节），不重试轰炸。
- **设置**：设置页服务端取账本和清单（4.1 节），保存走 `features/ledger/api.ts` 新增的 `updateLedgerSettings`，成功后 `router.refresh()`。
- 类型全部来自 `pnpm gen:api` 生成的 `types.gen.ts`，不手写（代码规范 4.5 第 3 条）。

## 5. 横切的技术事项

### 5.1 定时任务

`ExchangeRateMaintenanceJobs`（`currency/application`），一个任务：

```java
/** 每天更新汇率：每个在用的源币种，取它在用的各个本位币最近三天的区间，逐日 upsert（D02）。 */
@Scheduled(cron = "0 30 8 * * *", zone = "Asia/Shanghai")
public void refreshRates() { … }
```

- 时刻：上海时间 08:30（D02）。ECB 约 16:00 CET 发布、Frankfurter 的“最新”按 UTC 零点翻日（F.37），08:30 上海 = 00:30 UTC，翻日后的数据已就绪；和现有的三个凌晨任务（03:17、03:43、04:07）错开，调度线程池 2 个线程（SchedulingConfig.java:16-22）也够——汇率任务在白天独占一个线程跑几秒钟。应用启动时不跑（现状的两个任务类都没有 `initialDelay`/启动钩子，G5；需求第 16 条也这么要求）。
- 回补窗口：每次取 `今天 − 3 天` 到 `今天` 的区间（D02），迟发布的汇率和前一次失败的日子都在下一次运行时补上；Frankfurter 的区间请求按发布日返回，周六周日本来就没有行。
- 任务的编排：`activeSourcesToBases()` 拿币种对 → 逐个源币种调 `refresh`（出网在事务外，upsert 每对每天一行）；一个源币种失败记 WARN、继续下一个（需求第 16 条“不影响应用的其他功能”）；全部结束记 INFO（取了多少对多少天）。重试靠“下一轮再更新”，不在进程内重试。
- 《总体架构》第 5 章的定时任务登记表加一行“更新汇率 | 每天 08:30（上海时间）| F-005”（第 6 章的清单）。

### 5.2 出网的客户端

- 依赖：`spring-boot-starter-webmvc` 已在类路径（build.gradle.kts:36），`RestClient` 是 spring-web 自带的（Spring Framework 7），不引新的运行时依赖。
- 构造：`config/ExchangeConfig` 里建 `RestClient.Builder`，连接超时 3 秒、读取超时 10 秒（`JdkClientHttpRequestFactory` + `HttpClient.newBuilder().connectTimeout`）；不配连接池（`JdkClientHttpRequestFactory` 默认即可——每次任务最多一两个请求，M1 没有高并发出网场景）。应用服务不注入 `RestClient` 本身，注入的是领域接口 `ExchangeRateGateway`（代码规范 3.5 第 3、4 条；3.3 节依赖方向）。
- 响应解析：v2 的 `rate` 是 JSON 数字（F.37 实测），Jackson 3 反序列化到 `BigDecimal` 字段走的是十进制解析、不经浮点，位数不丢（F.37 的 6.6821、0.93584 等原样落到 `BigDecimal`）；`JsonConfig` 的定制只在序列化侧（JsonConfig.java:22-29 的 `ToStringSerializer`），不影响入站解析。响应形状是数组（不是 v1 的对象包 `rates` 映射），DTO 定义成 `GatewayRate[]`。解析失败、状态码不在 200 到 299、超时都抛同一个网关异常（`ExchangeRateGatewayException`，`currency/infrastructure` 内部），由 `refresh` 捕获记日志。
- 单元测试用 `MockRestServiceServer` 替身（测试规范第 49 行点名的工具）；`fixed` 实现不需要替身。

### 5.3 配置和三个环境的差异

配置键（D04；`@ConfigurationProperties("app.exchange")`，照 `RateLimitProperties` 的记录类写法，经 `AccountConfig` 同款的 `@EnableConfigurationProperties` 或 `ExchangeConfig` 启用——G16 指出现状只有一个启用点，新的属性类在 `ExchangeConfig` 上声明）：

| 配置键 | 环境变量（宽松绑定） | 默认值 | local | compose 测试栈（持续集成、本机端到端） | 测试服务器（compose + 服务器的 .env） | 生产 |
|---|---|---|---|---|---|---|
| `app.exchange.provider` | `APP_EXCHANGE_PROVIDER` | `frankfurter` | `frankfurter`（真实服务） | `fixed` | `frankfurter`（服务器的 .env 显式设，见下） | 上线时另定（不得运行 `test` profile） |
| `app.exchange.base-url` | `APP_EXCHANGE_BASE_URL` | `https://api.frankfurter.dev` | 缺省 | 不配（`fixed` 不用） | 缺省 | 缺省 |
| `app.exchange.connect-timeout-ms` | — | `3000` | 缺省 | 缺省 | 缺省 | 缺省 |
| `app.exchange.read-timeout-ms` | — | `10000` | 缺省 | 缺省 | 缺省 | 缺省 |

`fixed` 的汇率来自代码内置的固定表（5.4 节），配置只选 `provider`，没有别的键。表里没有任何密钥：Frankfurter 不需要密钥（T-11、F.37），`deploy/compose.yaml` 的 `api.environment` 加 `APP_EXCHANGE_PROVIDER: ${APP_EXCHANGE_PROVIDER:-frankfurter}` 一行透传，`deploy/compose.dev.yaml` 不动（开发环境只有 PostgreSQL，接口服务在本机跑，用默认的真实服务）。`.github/workflows/ci.yml` 的 `.env.ci` 加 `APP_EXCHANGE_PROVIDER=fixed` 一行（heredoc 段是 ci.yml:146-176）。

profile 与替身的对应（D04）：`application-test.yml` 是 profile=test 的配置文件，`app.exchange.provider` 在那里设 `fixed`——不显式给环境变量的 test 起法（含 `@IntegrationTest` 的集成测试）都落到它。compose 起的容器里环境变量优先于 profile 的配置文件，所以“compose 测试栈”和“测试服务器”虽是同一份 compose、同一个 profile=test，取值靠环境变量分开：持续集成的 `.env.ci` 设 `fixed`（与 `application-test.yml` 同值），测试服务器的 .env 显式设 `frankfurter`，每日任务在那里取真数据（部署架构 11 章的“测试真实”，第 6 章的清单）；本机整套环境照 `deploy/README` 2.4 的指引设 `fixed`。生产不得运行 profile=test：现在没有生产的配置文件，上线时的取值和 profile 要另定（`SPRING_PROFILES_ACTIVE` 现在只登记 `local`、`test` 两个取值，services/api/README.md:31）。

### 5.4 替身

- 服务端单元测试：`FrankfurterExchangeRateGateway` 用 `MockRestServiceServer`（测试规范第 49 行）；`ExchangeRateQueryService`、`ExchangeRateMath`、`FxSettlementDomainService` 是纯函数/仓储替身的单元测试。
- 服务端集成测试（`@IntegrationTest`）：组合注解自带 `@ActiveProfiles("test")`（support/IntegrationTest.java:23，58 个集成测试类都经它生效），加载的就是 profile `test` 的 `application-test.yml`——`app.exchange.provider: fixed` 在那里设一次，集成测试和 compose 测试栈（持续集成、本机端到端）就都拿到了；不需要再在 `AbstractIntegrationTest` 里写 `@DynamicPropertySource`。
- compose 测试栈和端到端：`fixed`（profile=test 的 `application-test.yml`，持续集成的 `.env.ci` 显式同值；5.3 节），汇率确定、可断言。
- `fixed` 实现用代码里内置的一张以人民币为基准的固定表：美元 7.20、欧元 7.80、日元 0.048、港币 0.92、英镑 9.10（1 单位外币兑换人民币；人民币自己是 1），对任何日期返回同一个值。任意的币种对都从这张表推：源币种 S → 目标币种 Q，两个都在表里时值是 `表[S] ÷ 表[Q]` 按 6 位小数 `HALF_UP`（S 和 Q 相同时是 1；Q 是人民币时就是表里的值；S 是人民币时是倒数，如 CNY→USD = 1 ÷ 7.20 = 0.138889）——人民币与外币之间的对（CNY→USD 这类，人民币账户转美元账户要用）和外币之间的对（USD→EUR 这类）都取得到；有一个不在表里的币种（如 SGD）抛网关异常，这就是“取不到汇率”的造法。两条核查结论写在这里：①“取不到汇率”的用例造得出来——启用一个不在表里的币种（清单 31 种里有的是，如 SGD），网关对它抛异常、表里没有行，`GET /exchange-rates` 返回 `basis: "NONE"`，走手填路径（需求第 19 条），每日任务对它 WARN、不影响其余；②端到端的断言数值都可算——消费按表值直乘（100 美元 × 7.20 = 720.00），两个都不是本位币的币种对由查询服务经本位币交叉推导（1.2.3 节，与生产同一口径），如 USD→HKD = 7.20 ÷ 0.92 = 7.826087。表的值是写死在代码里的公开测试值，不含真实数据。
- 不做“启动时拉一次再缓存”之类的内存缓存：汇率已在库里，查询走表（T-11 影响句“数据源暂时不可用时，已有的汇率照常可用”）。

### 5.5 日志和失败处理

- 定时任务：每个源币种一行 INFO/WARN（成功对数、失败原因），照 `TransactionMaintenanceJobs` 的 INFO 痕迹写法（TransactionMaintenanceJobs.java:13-19 的类注释）；失败不抛出调度器（任务方法自己吞掉并记 WARN，带异常对象——代码规范 3.11 的分级）。
- 设置变更后的补拉失败：WARN + 正常返回（1.3 节第 4 步）；新启用的币种当场没拉到数据时，表单走手动的汇率路径（需求第 19 条），每日任务下一轮补上，WARN 记下币种对。
- 网关超时或服务端错误（500 一类）：WARN，带异常；连续失败无告警接线（M1 没有告警通道，部署架构 8 章未实施），靠日志和“下一轮补”。

### 5.6 审计

`AuditAction` 加 `LEDGER_SETTINGS_CHANGED`（D14）；`AuditLogService` 加 `recordLedgerSettingsChanged(userId, ledgerId, before, after, now)`（照 F-004 五个方法的写法，AuditLogService.java:71-127——它们只往 `target` 放标识），`detail` 的正文是 `{"before":{"enabledCurrencies":["CNY"]},"after":{"enabledCurrencies":["CNY","USD"]}}`（启用币种的清单按字典序；本位币不在改动范围里，正文不带），放 `audit_logs` 新增的 `detail` 列（`text NULL`，V0020 顺带加——现有列没有放正文的位置：`target varchar(64)` 只够放账本标识，V0004__create_audit_logs.sql:4-12）；`AuditLog` 实体加 `detail` 字段的映射。启停币种走这一个动作（需求第 47 条、补充说明第 17 条），名称联动（`renameFamilyLedger`）不单独记审计（它随家庭改名那条已有语义，家庭侧已有“修改家庭”审计）。个人账本的设置变更也记（谁改的，自己可见性内——审计日志归 `account`，照 F-001 的口径不区分账本类型）。

### 5.7 端到端和持续集成

- 新的 spec：`apps/web/e2e/multi-currency.spec.ts`，一个串行分组（`test.describe.serial`），`beforeAll` 经接口注册两个账号、建一个家庭（管理员和成员），覆盖三条用例：①启用币种后记一笔外币消费（按 `fixed` 汇率折算、看到折算金额），实扣差额记手续费；②跨币种转账产生汇兑损益；③管理员改账本设置、成员打开设置页看到只读。第①条标 `@smoke`（里程碑完成标志“记一笔外币消费能按汇率折算成本位币”，需求第 48、50 条）。
- 注册预算（D15）：现值（ci.yml:154-163 的注释）是 PR 冒烟 10 次、最坏 17 次；全量 13 次、最坏 29 次。串行分组的最坏遍数是 1 + 分组用例数（每条用例首跑失败一次、重试落在新的一遍，串行分组失败即弃掉该遍剩余用例；每跑一遍分组，`beforeAll` 就再注册一遍——ci.yml:161-162 的注释和 apps/web/e2e/family.spec.ts:23 都写明）。新分组每遍注册 2 个：PR 冒烟只有 `@smoke` 那条在跑、正常 1 遍，10 + 1 × 2 = 12 次；PR 最坏 17 + 2 × 2 = 21 次（现值的最坏 17 里没有新分组的注册，要加新分组最坏 2 遍的全部 4 次——照 F-004 的先例 13 → 17、19 → 29 的算法：旧的最坏加新分组最坏的总数）；全量正常 1 遍，13 + 1 × 2 = 15 次；全量最坏 3 条用例、最坏 1 + 3 = 4 遍，29 + 4 × 2 = 37 次。`.env.ci` 的 `APP_SECURITY_RATE_LIMIT_REGISTER_PER_MINUTE`（ci.yml:165）从 30 调到 40，对最坏 37 留 3 的余量；注册预算的注释（ci.yml:154-163）按这组数改写，同一段里登录限流的注释（ci.yml:170-172，“全量一轮约 15 到 18 次登录”）在新分组合入后一并复核（新分组每遍最多 2 次登录、最坏 4 遍，60 的阈值仍够）。以上是按公式推算的数（F-004 Task 17 的先例是先用一次故意失败的运行实证），实现任务里先数一遍再定稿注释。
- `ci.yml` 的 e2e 步骤不用别的改动（起环境的命令照旧）；`deploy/compose.yaml` 加 5.3 节的透传行。

## 6. 对全局设计的影响

下面两张表是技术文档和规范要跟着改的地方。它们是已确认的文档，产品负责人已于 2026-12-29 随技术设计同意这份清单（见[设计评审](评审.md)），随这个 feature 的文档同步任务一起改，改动记入问题与澄清记录。

第一张：已确认的文档里要改的。

| 文档（现版本） | 位置 | 改成什么 | 升到哪个版本 |
|---|---|---|---|
| 问题与澄清记录（v0.13） | 新增条目 | 新增一条：F-005 的三个产品规则（问题底稿第 1、2、3 问）、实现默认处理表、本设计第 6 章清单的确认结论 | v0.14 |
| 接口契约（v0.8） | 2.2 节“金额”行 | “`amount`、`currency`、`exchangeRate`、`baseAmount` 四个字段一组”扩为：这四个字段是基础；外币消费加 `settledAmount`、`exchangeRateSource`，跨币种转账加 `toCurrency`、`toAmount`、`toBaseAmount`、`conversionRate`（F-005 技术设计 2.4 节）；响应金额按币种的小数位输出 | v0.9 |
| 接口契约（v0.9，同一次） | 2.3 节路径表、第 3 章、第 5 章 | 2.3 节补一行：全局字典 `/api/v1/currencies`（要登录）；第 3 章补 F-005 的 3 个接口（币种清单、账本设置——只改启用的币种、汇率查询），指向 F-005 技术设计第 2 章；第 5 章登记 F-005 | （同上） |
| 数据模型（v0.7） | 3.6 节第 2 条 | “本位币金额等于原币金额乘以汇率，四舍五入保留两位小数”改成“按本位币的小数位四舍五入（`HALF_UP`）”；补第 6 条：汇率表统一存“币种→本位币”，值最多 6 位小数、由写入前的舍入保证（F-005 决策 01）；3.4 节的表核对后不变（`exchange_rates` 已在全局字典一类） | v0.8 |
| 数据模型（v0.8，同一次） | 第 4 章说明、第 5 章索引 | 说明里“已有的这几张由 F-001 定义”后补两句：`exchange_rates` 由 F-005 定义、`audit_logs` 的 `detail` 列由 F-005 加（V0020）、`categories.template_id` 由 F-005 加（V0019，分类到预置行的链接）；第 5 章登记 F-005（`exchange_rates`、`transactions`、`currencies`、`categories`、`audit_logs`、`ledgers`——本位币列不动，启用的币种经聚合增删 `ledger_currencies` 的行） | （同上） |
| 总体架构（v0.6） | 3.3 节 `currency` 行 | “到 F-002 为止只有一个只读查询……其余随 F-005”改写为 F-005 已实现的职责（币种字典、汇率表、按日期取汇率与交叉汇率、出网网关、每日任务） | v0.7 |
| 总体架构（v0.7，同一次） | 3.4 节、3.5 节、3.7 节、第 5 章、第 7 章 | 3.4 节防腐层行核对后不变（接口名就是 `ExchangeRateGateway`）；3.5 节核对（`currency` 的汇率聚合、`ledger` 的账本设置——规格之外的“账本的设置”一行已有）；3.7 节“记一笔”的走法补“按币种取小数位与汇率、外币与汇兑损益的联动”几步；第 5 章定时任务表加一行“更新汇率，每天 08:30（上海时间），来自 F-005”；第 7 章 Frankfurter 行核对后不变 | （同上） |
| 安全设计（v0.7） | 第 9 章、第 10 章 | 第 9 章密钥表补一行“汇率数据源（Frankfurter）：免密钥的公开服务，不配置”；第 10 章审计动作补 `LEDGER_SETTINGS_CHANGED` | v0.8 |
| 部署架构（v0.6） | 4.1 节、11 章 | 4.1 环境变量清单补 `APP_EXCHANGE_PROVIDER`（键名与默认值，并写明测试服务器显式设 `frankfurter`、持续集成的 `.env.ci` 与本机整套环境设 `fixed`）；11 章的“汇率数据源”一行保持开发、测试、生产三个环境都是“真实”，行尾补注“持续集成的整套环境用替身（`fixed`，测试规范第 49 行）” | v0.7 |
| 技术选型记录（v0.5） | T-11 的“影响” | 按“追加记录、不改旧记录”的约定补一条 2026 年的核实注记：v2 接口的响应是数组、`rate` 是 JSON 数字、`quotes` 参数（不是 v1 的 `symbols`）；落地时按源币种分组请求、存发布值本身（“源币种→本位币”）（F-005 决策 01、03） | v0.6 |
| 接口设计（v0.4，规范） | 2.2 节第 5 条的字段表 | 金额字段表补 `settledAmount`、`exchangeRateSource`（含义和 F-005 设计 2.4 节一致）；5.3 节模块码清单核对后不变（`SET`、`CUR`、`TXN`、`ACT` 都在清单里） | v0.5 |
| 数据库规范（v0.3） | 第 4 章金额类型表 | “本位币金额 `numeric(19,2)` 折算的金额保留两位小数（GR-13）”改为“按本位币的小数位（列仍 `numeric(19,2)`）”；“汇率 `numeric(24,10)`”补“汇率表存‘源币种→本位币’，最多 6 位小数由写入前的舍入保证” | v0.4 |
| 代码规范（v0.7） | 2.2 节第 3 条、4.5 节第 4 条 | 2.2 节补“折算的小数位按目标币种（本位币金额按本位币的小数位）”；4.5 节金额条改写：校验规则带币种的小数位（`amountRulesForDecimals`），显示按币种的小数位、外币带币种代码（`formatWithCurrency`）——“暂不加币种的符号——币种随多币种（F-005）才有”那句兑现 | v0.8 |
| 《04-多币种》（v0.1，产品规格，已确认） | FS-CUR-01 处理逻辑、US-CUR-01、FS-CUR-06 处理逻辑、2.2 汇率 | 更正提案共 4 处：FS-CUR-01 处理逻辑第 4 条（更换本位币和重算）注 M1 不做、挪到后续里程碑（需求第 46 条、补充说明第 2 条；US-CUR-01 的验收要点在《用户故事与操作流程》，随下一行改）；FS-CUR-06 处理逻辑第 2 条“提示并按币种舍入”改“提示并拦下”（产品负责人 2026-12-29 确认）；FS-CUR-06 处理逻辑第 3 条“折算金额保留 2 位小数”改“按本位币的小数位”；2.2 汇率的“来源”枚举注一句“手动来源的汇率不进汇率表，只记在交易上”（数据模型 3.4 节的口径）。产品负责人已随设计评审同意 | v0.2 |
| 《用户故事与操作流程》（v0.4，产品文档，已确认） | US-CUR-01 的验收要点 | 359 行“更换本位币后，报表按新本位币重新折算，原始金额不变”注 M1 不做、挪到后续里程碑（需求第 46 条、补充说明第 2 条）。产品负责人已随设计评审同意 | v0.5 |
| 《13-通用与设置》（v0.2，产品规格，已确认） | FS-SET-01 输入字段、处理逻辑 | 更正提案：输入字段表的“名称”“图标”两行删除（M1 的账本设置只管启用的币种——本位币只显示、不能改；名称随家庭；产品负责人 2026-12-29 确认）；处理逻辑的目标句（90 行“修改账本的名称、图标、本位币和启用的币种”）改“修改账本启用的币种”；领域对象 2.1 账本字段表（27 到 28 行）的名称、图标两行保留——实体字段还在，只是设置表单不再提供；处理逻辑第 3 步的“创建时间”与设置页的显示核对。产品负责人已随设计评审同意 | v0.3 |
| 《00-总览》（v0.3，产品规格，已确认） | GR-13、BR-12 | GR-13 “折算金额保留两位小数”改“按本位币的小数位”；BR-12 “三个值”与《数据模型》3.6 的“四个值”对齐为一致的清单（原币金额、币种、汇率、实际扣款金额、本位币金额、汇率来源——补充说明第 7 条的落法）。产品负责人已随设计评审同意 | v0.4 |
| `CLAUDE.md` | 16、126、127 行 | 126 行“任务的方法随 feature 写在自己的业务模块里（F-001 的两个清理任务、F-002 清除已删除交易和过期幂等键的任务）”补 F-005 的汇率任务；127 行“改账户资金的写操作先按标识从小到大锁涉及的账户的行……也先锁分类的行”补“账本设置的写路径先锁账本的行（排它锁）”；16 行的进度句随合并更新 | 只改内容、不升版本 |
| `services/api/README.md` | 70、108 行，26-33 行的表 | 70 行 `currency/` 模块的说明从“币种的只读查询……汇率的获取和折算随 F-005”改成多币种模块的完整描述；108 行“金额的值对象 `Money`……折算四舍五入保留两位小数”改成按币种的小数位；环境变量表加 `APP_EXCHANGE_PROVIDER` 一行 | 只改内容、不升版本 |
| `apps/web/README.md` | 68、91 行，46-56、75 行 | 68 行“format-amount.ts 金额的显示格式（千分位、保留两位）”和 91 行“输入用文本框加共用的校验规则（……小数最多两位、要大于 0）”改成按币种的小数位与规则工厂；46-56 行的 features 目录树补 `currency/`、`ledger/` 的账本设置；75 行的 e2e 清单补多币种 | 只改内容、不升版本 |
| `docs/technical/README.md` | 文档一览表（11-16 行） | 五份升版本的技术文档（接口契约、数据模型、总体架构、安全设计、部署架构）和技术选型记录在文档一览里的版本号改成新的（现在技术选型记录登记的 v0.3 已经落后于实际的 v0.5，一并改对） | 只改内容、不升版本 |
| `deploy/README.md` | 66-73 行 | 2.4“在本机跑整套环境”的 `.env.local` 指引补 `APP_EXCHANGE_PROVIDER=fixed`（不设的话本机端到端打真实的汇率服务，与测试规范第 49 行的口径差一句说明） | 只改内容、不升版本 |

第二张：前面 feature 留下的、这次顺手改的。

| 出处 | 改什么 |
|---|---|
| F-002 测试与验收遗留第 4 条（接口金额带列的 4 位、账户期初与额度允许 4 位） | 两半都在本 feature 完成（2.5 节、1.4.3 节），清单标注“F-005 已处理” |
| F-002 需求 1.2 节“汇率来源到 F-005 加列”（features/F-002-accounts-and-entries/requirements/README.md:32 引用的口径） | 随 V0018 的 `exchange_rate_source` 落地，无需改 F-002 文档正文（它写的是计划不是错误）——核对后在遗留清单标注“已落地” |
| F-003 决策“合计按本位币”的影响句（“F-005 做多币种时在合计旁边标出币种，口径不用改”，features/F-003-categories-and-search/adr/README.md:42） | 合计维持本位币口径，页面在合计旁标注本位币代码（4.7 节的做法）；核对后在 F-005 的执行记录里回应，不改 F-003 文档 |
| F-004 执行记录“页头切换器里的账本名不随家庭改名变”（features/F-004-family/execution/README.md:279 记为需求补充说明第 28 条的设计） | `renameFamilyLedger` 落地后该现象消失（D16）；前端无需改（切换器读账本接口） |
| F-004 测试与验收遗留第 11 条（`TransactionsMigrationTest` 的 FAM-D11 钉死 `member_profile_id` 是 `transactions` 的最后一列，features/F-004-family/testing/README.md:146） | V0018 加列时一并改写断言（3.3 节），F-004 与 F-005 两边的清单都标注 |
| F-001 执行记录“`JpaEnabledCurrencies` 到 F-005 仍然没有用处的话，随清单的修订删掉”（features/F-001-sign-in-and-ledger/execution/README.md:159） | F-005 的账本设置改 `EnabledCurrency` 从表走聚合，这条 Spring Data 接口仍无人用时随本次删除（实现任务里核对） |
| F-001 执行记录“聚合还没有修改的方法……出现修改账本的方法时补一个往返用例”（features/F-001-sign-in-and-ledger/execution/README.md:158） | `changeSettings` 是第一个修改 `Ledger` 聚合的入口，从表增删的往返用例随它补（3.3 节、SET-D03）；F-001 与 F-005 两边的清单都标注 |
| F-004 的测试用例 FAM-I17（features/F-004-family/test-cases/家庭.md:105；`FamilyEndpointsIntegrationTest.updateChangesFamilyButNotLedgerName`，FamilyEndpointsIntegrationTest.java:551-574，断言“家庭改名后家庭账本的名称不变”） | 行为随 D16 翻转：断言改成“随家庭改名”，方法名和 `@DisplayName` 一并改；F-004 的测试清单标注“随 F-005 改为联动” |

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.1 | 2026-12-29 | 首次写成，评审通过；过程和问题清单见[设计评审](评审.md) |
| v0.2 | 2026-12-29 | 按实现更正三处（产品负责人 2026-12-29 确认；计划不动，和计划不一致的地方记在[执行记录](../execution/README.md)）：1.4.1 节 `record`、`transfer`、`recordExchangeGainLoss` 的参数表按落地的签名改——`record` 多 `settledToBaseRate`、`baseCurrencyDecimals`，`transfer` 多 `baseCurrencyDecimals`，`recordExchangeGainLoss` 多 `transactionDate`、`baseCurrencyDecimals`，`applyAmount` 那句同步；3.2 节 `ix_transactions_related_transaction_id` 改成 `(related_transaction_id, ledger_id)`（`fk_transactions_related` 是复合外键，`foreignKeyColumnsAreIndexed` 要求它的列恰好是某个索引开头的列，ACC-D11），`ck_transactions_by_type` 的示意块换成 V0018 的正式文本；3.1、3.3 节补 V0019 的索引 `ix_categories_template_id`（数据库规范 6.1） |
| v0.3 | 2026-12-29 | 2.4 节请求表的更正（产品负责人 2026-12-29 确认）：转账的“转出→转入”汇率是 `conversionRate`——表里补这一行，`exchangeRate` 的说明改成只属于外币消费（原币→账户币种），转账带 `exchangeRate` 是 `UNEXPECTED`；原来把两种语义写在 `exchangeRate` 一行里，和同一节的字段集规则、响应清单（转账行的 `exchangeRate` 是“转出币种→本位币”）对不上。“`currency` 以外的新字段”从五个改成六个。同一节和 1.4.6 节按实现补齐字段集的裁决（产品负责人 2026-12-29 逐条确认）：编辑时带 `recordFee` 是 `UNEXPECTED`；`settledAmount` 的 `REQUIRED` 只在新建时核；`restoreAutoRate` 只属于外币消费的编辑，转账带了是 `UNEXPECTED`；可选布尔显式传 `false` 算没带；字段集规则改成一张表（含检查的次序）；响应清单补 `feeTransactionId`（决策 17 已有）和 `toExchangeRate`；1.4.6 节补“编辑时汇率所属的币种对变了（交易的币种或账户的币种改了）按新建的规则重新解析”（原来没有口径，实现沿用旧值） |
