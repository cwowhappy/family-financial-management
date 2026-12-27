# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.1 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-27） |
| 依据 | 技术设计 v0.3、测试用例 v0.3 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：用户管理账本的收支分类（新增、编辑、隐藏、取消隐藏、合并、删除）和标签，在流水列表里按条件查找流水并看到收入和支出的合计。

**做法**：第一张卡先把四个表单的提交骨架收拢成 `useFormSubmit`（F-002 留下的强制事项，后面新加的表单都要用它）；接口服务先把集成测试的辅助方法收拢成公共件，再做分类的聚合和领域服务、交易的批量更新和分类的行锁、标签的表和聚合，然后是应用服务和接口、流水的查找；前端先落三个纯函数（读地址栏的参数、转账的正负、分类的树），再做分类与标签的管理页、三个表单页、记账的分类选项、流水页的筛选；最后端到端、文档和收尾。每个任务结束时两个代码库的检查都是通过的。

**技术栈**：不变（Java 21、Spring Boot 4.1.4、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、Ant Design 6.7.5、Vitest、Playwright），不引入新的依赖。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)，下文用“CAT-I05”“SRCH-I12”“WEB-U21”这样的编号指它们；不带“F-002 用例表的”字样的编号都是 F-003 的。

## 1. 全局约束

每个任务的要求都包含这一节。[F-001 的计划](../../F-001-sign-in-and-ledger/plan/README.md)第 1 节和[F-002 的计划](../../F-002-accounts-and-entries/plan/README.md)第 1 节里仍然有效的约束（分支与提交、提交之前的检查、分层、命名、时间、“今天”、数据库、测试、前端、本机的硬约束；F-002 的金额、账本的隔离、并发、幂等、已删除的交易、新实体和迁移在同一个任务里提交）照抄适用，执行每个任务前先读那两节。下面只写 F-003 新增或不同的地方。

**分支与提交**：两个代码库都在分支 `feature/f-003-categories-and-search` 上做；脚注写 `Refs: #15` 和 `Feature: F-003`。

**术语**：分类是 `Category`，标签是 `Tag`，都放 `bookkeeping/domain`。分类的错误码枚举叫 `CategoryErrorCode`（`CAT_` 开头），标签的叫 `TagErrorCode`（`TAG_` 开头），都放 `bookkeeping/domain/exception`，异常类照 `FundAccountException` 的写法（决策 11）。

**分类的行锁**（决策 04；设计 1.5 节）：凡是写分类的，先锁涉及的分类的行（本分类、父分类、合并的目标，`CategoryRepository.findAllForUpdate`，按标识从小到大），锁完再读、再检查、再改。记账和编辑流水时也锁引用的分类（编辑时只锁改动过的）：次序固定为先账户、后分类，都放在改任何一行之前。

**批量更新**（决策 05；设计 1.4 节）：合并和重算用仓储的批量更新（`@Modifying` 的 JPQL `update`），不逐笔加载聚合；已删除未清除的交易一并处理（条件里不过滤 `deleted_at`）。批量更新绕过持久化上下文，这些事务里不要把交易的聚合当成最新的来读。

**流水的查找**（决策 01、02、03；设计 1.4 节）：在 `TransactionRepositoryImpl` 里用 Criteria 拼条件，一页、总数、合计三条查询共用同一组条件，为空的项不出现在 SQL 里；合计用 `base_amount`；分类含下级的展开在应用服务里做。第 5 章第 3 条列的框架行为先试再写，样本和结果写进任务的报告。

**接口边缘**（设计 2.3、2.4 节）：格式类的校验在请求对象上（Bean Validation，明细码用约束的名字）；类型用不到的字段带了（支出分类带被动收入标记）归 `VALIDATION_FAILED` 的 `UNEXPECTED`；日期、金额的区间前后颠倒归 `VALIDATION_FAILED` 的 `RANGE`（新的明细码名字，照 `REQUIRED` 的写法加进明细码的取值里）。不在路径里的账本或不存在一律 404。

**地址栏的参数**（决策 14；F-002 遗留第 7 条）：只该有一个值的参数取第一个，可重复的参数（`type`、`category`、`accountId`）全收，读法只写在 `src/lib/query-params.ts` 一处；F-002 里 `transactions/page.tsx` 的 `pageOf` 和记一笔、转账两页的 `firstOf`（数组当没传）都换成它，行为统一成取第一个。流水页的地址栏参数名照设计 4.3 节的表（和测试用例 WEB-U21、WEB-U24 一致）：只该有一个值的 `q`、`from`、`to`、`range`（`all` 表示不限日期）、`min`、`max`、`principal`、`page`；可重复的 `type`、`category`、`accountId`（沿用 F-002 的名字，从账户页进来的链接不用改）。

**“本月”**（决策 06）：默认的日期范围由页面补，按账本的时区算（`@/lib/ledger-date` 里的“今天”），接口不设默认。

**服务端组件和客户端组件的边界**（执行 Task 14 时查清）：默认是服务端组件，但被服务端页面直接引用、又用了 antd 组件的组件要标 `"use client"`。`Typography.Text` 这类挂在对象上的组件，在服务端组件里取出来是 `undefined`，页面渲染时报错；单元测试里没有这条边界、`next build` 不预渲染动态路由，只有请求页面才暴露。只被客户端组件引用的组件不受影响（`AccountTotals` 不标，因为它只被 `LedgerOverview` 用）。评审建议去掉某个组件的 `"use client"` 时，先在真实运行的应用里看一眼。

**端到端的注册预算**：三条新用例放在同一个文件里、共用一次注册：那一组用例标成串行（`test.describe.configure({ mode: "serial" })`），一个 worker 里按次序跑，`beforeAll` 只注册一次；失败后整组一起重试一次，`beforeAll` 在新的 worker 里再跑一遍，所以这一组最坏是加 1，不是每条加 1。PR 冒烟 8 次（最坏 13），全量 11 次（最坏 19），限流 20 不用调；`ci.yml` 和两个旧 spec 文件头里算预算的注释跟着改。Task 15 里先用一次故意失败的运行数一数，数出来的和算法对不上就把限流调够。

**不动的东西**：`currency`、`shared` 的主代码不动（`OpenApiContractTest` 的端点清单在测试里，要改）；F-001、F-002 已有的行为不变，除了需求写明的三处（流水页默认显示本月、流水列表的 `accountId` 可重复、转账的正负按所选账户）。

## 2. 重点关注

规格隐含、但容易漏测的情形。每一项都挂到了负责它的任务上。

1. 合并进行时来了一笔记到被合并分类上的交易：记账等着合并，然后被拒；反过来记账先提交，合并把它也改归目标。CAT-I50、CAT-I50a，Task 4、Task 6。
2. 隐藏一个还有正常下级的分类被拦下；新建下级和隐藏父级两个请求交错时不留下“已隐藏的分类下面挂着正常的下级”。CAT-I60、CAT-I14、CAT-D08，Task 3、Task 6。
3. 合并和重算包含已删除未清除的交易。CAT-D05、CAT-D06、CAT-I83，Task 4、Task 6。
4. 隐藏的分类仍占用名称；两个请求同时建同名分类时后者是 422，不是 500。CAT-I21、CAT-I28、CAT-D02，Task 3、Task 6。
5. Criteria 的空条件不出现在 SQL 里；关键词里的 `%`、`_`、`\` 当普通字符。SRCH-U01、SRCH-I15、SRCH-I16，Task 8。
6. 合计用的是本位币金额，M1 两种金额相等，要直接插一行才测得出。SRCH-D02，Task 8。
7. “本月”按账本的时区算，跨年的那一刻。WEB-U21、WEB-U24，Task 10、Task 14。
8. 提交中再提交只发一次请求：按钮的禁用是第一道（回车的隐式提交会去点默认的提交按钮，禁用的按钮挡下它），提交函数上的护栏兜住不经过按钮的提交。WEB-U17 到 WEB-U19，Task 1。（执行 Task 1 时更正：原文写“回车不经过按钮”，和事实相反。）
9. F-002 的三条端到端用例造的数据都是今天，默认显示本月不受影响；新用例要显式依赖这个默认。E2E-15 到 E2E-17，Task 15。
10. 编辑一笔分类已隐藏的流水：没改动的分类引用不再检查能不能用（F-002 的规则不变）。CAT-I65、WEB-U20，Task 6、Task 13。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | `useFormSubmit`：收拢四个表单的提交骨架（第一张卡，强制） | `apps/web` | `feature/f-003-categories-and-search` | 助手 | 未开始 |
| 2 | 集成测试的公共件 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | 分类的聚合、领域服务和仓储的写方法 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | 交易的批量更新和记账时的分类锁 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 标签的表、聚合和仓储 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 分类的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 标签的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 流水的查找 | `services/api` | 同上 | 助手 | 未开始 |
| 9 | 接口服务的收尾：契约和全量检查 | `services/api` | 同上 | 助手 | 未开始 |
| 10 | 前端的纯函数：地址栏的参数、转账的正负、分类的树 | `apps/web` | 同上 | 助手 | 未开始 |
| 11 | 分类与标签的管理页 | `apps/web` | 同上 | 助手 | 未开始 |
| 12 | 新增、编辑、合并分类的页面 | `apps/web` | 同上 | 助手 | 未开始 |
| 13 | 记账和编辑流水的分类选项到三级 | `apps/web` | 同上 | 助手 | 未开始 |
| 14 | 流水页的筛选、合计、空态和翻页 | `apps/web` | 同上 | 助手 | 未开始 |
| 15 | 端到端用例 | `apps/web` | 同上 | 助手 | 未开始 |
| 16 | 文档同步 | 文档 | 同上 | 助手 | 未开始 |
| 17 | 收尾：整条分支的评审、执行记录、测试与验收、PR | 全部 | 同上 | 助手 | 未开始 |

下面的路径省略前缀：接口服务是 `services/api/src/main/java/io/github/cwowhappy/familyfinance/`（测试把 `main` 换成 `test`），前端是 `apps/web/src/`。

## 4. 第一张卡：前端的 `useFormSubmit`

### Task 1：收拢四个表单的提交骨架

- **改哪些文件**：
  - 新建 `lib/use-form-submit.ts`、`lib/use-form-submit.test.ts`
  - 修改 `features/accounts/components/AccountForm.tsx`（提交段在 175–235 行）、`features/transactions/components/TransactionForm.tsx`（95–132）、`RecordTransactionForm.tsx`（100–126）、`TransferForm.tsx`（62–87）：删掉各自的 `useState` 的 `pending` 和 `try/catch` 骨架，换成这个 hook；各自的 `formError`、`AccountForm` 的 `openingTransactions` 状态保留
  - 修改四个表单的测试：`AccountForm.test.tsx`、`RecordTransactionForm.test.tsx`、`TransferForm.test.tsx` 和 `TransactionDetail.test.tsx`（编辑流水的 `TransactionForm` 没有自己的测试文件，它的用例都在渲染 `TransactionDetail` 的那个测试里，`updateTransaction` 的替身已经在那里）
- **用到的接口**：`ApiError`（`@/lib/api-client`）、`applyApiErrorToForm`（`@/lib/api-form-error`），都在 `onError` 里照旧用。
- **产出的接口**：

```ts
// lib/use-form-submit.ts
export function useFormSubmit<Values>(options: {
  /** 只管发请求和成功之后的事（跳转、刷新）；表单级的错误状态由它在这里清掉 */
  onSubmit: (values: Values) => Promise<void>;
  /** 提交失败时错误的落位（表单字段、表单上方、专门的区块）；不再往外抛 */
  onError: (error: unknown) => void;
}): {
  /** 提交中：给按钮的 loading 和 disabled */
  pending: boolean;
  /** 交给 antd Form 的 onFinish；提交中再被调用直接忽略 */
  submit: (values: Values) => void;
};
```

  实现要点：护栏用 `useRef` 里的“进行中”标记（`useState` 的值在同一个事件循环里来不及更新）；`onSubmit` 返回或抛错之后都把标记和 `pending` 复位（四个表单现在只在 `catch` 里复位，成功路径靠跳转离开）。行为不变：四个表单发出去的请求、成功后的跳转、错误的落位都和现在一样。
- **要写的测试**：
  - `lib/use-form-submit.test.ts`（`renderHook`）：WEB-U17（提交函数没有返回时再调两次 `submit`，提交函数只被调一次，`pending` 真）、WEB-U18（成功和抛错两种情况 `pending` 都复位；抛错时交给 `onError`，不往外抛）。
  - 四个表单的测试各加一条 WEB-U19：在输入框里按回车，接口的替身没有返回时再按一次，替身只被调一次；四个表单现有的用例（F-002 用例表的 WEB-U07、WEB-U08、WEB-U09a、WEB-U12 等）都过。
- **怎么验证**：在 `apps/web` 里依次跑 `pnpm format`、`pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`，退出码都是 0。
- **步骤**：
  - [ ] 写 `use-form-submit.test.ts` 和四个表单的 WEB-U19，跑，确认失败（hook 不存在；第二次回车替身被调了两次）
  - [ ] 实现 `useFormSubmit`，四个表单换成它
  - [ ] 跑同一个命令，确认测试通过；F-002 的表单用例没有变红
  - [ ] 在真实运行的应用里把四个表单各提交一遍（提交中按钮转圈、连按回车只发一次请求——控制者在 Task 15 的环境里核对）
  - [ ] 提交：`refactor(web): 收拢四个表单的提交骨架并加上提交中的护栏`

## 5. 接口服务

### Task 2：集成测试的公共件

- **改哪些文件**：
  - 新建 `src/test/java/io/github/cwowhappy/familyfinance/support/` 下的公共件（类的名字实现者定，建议 `IntegrationHttp`：请求、解析、断言；和 `TestAccounts` 并列）
  - 修改 `bookkeeping/AccountEndpointsIntegrationTest.java`（辅助方法 1559–1809 行）、`TransactionEndpointsIntegrationTest.java`（1937–2211）、`CategoryEndpointsIntegrationTest.java`（156–213）、`TransactionDefaultsIntegrationTest.java`（273–349）：各自删掉重复的辅助方法，换成公共件
- **用到的接口**：`TestAccounts`（`create(username)`、`createAccount(…)`、`recordExpense(…)`、`recordIncome(…)`、`transfer(…)`）、`ErrorResponse`、`SessionCookies.NAME`、`RequestIdFilter.HEADER`，都照现在的用法。
- **产出的接口**（以 `TransactionEndpointsIntegrationTest` 里最全的一套为底；行为不变，签名尽量照旧）：

```java
final class IntegrationHttp {
  static IntegrationHttp create(int port, ObjectMapper objectMapper);
  HttpResponse<String> get(String path, String token);
  HttpResponse<String> postJson(String path, String token, Map<String, Object> body);
  HttpResponse<String> putJson(String path, String token, Map<String, Object> body);
  HttpResponse<String> postRaw(String path, String token, String body, Map<String, String> headers);  // 记一笔带幂等键用
  HttpResponse<String> postNoBody(String path, String token, Map<String, String> headers);
  HttpResponse<String> delete(String path, String token, Map<String, String> headers);
  <T> T read(HttpResponse<String> response, Class<T> type);
  ErrorResponse assertError(HttpResponse<String> response, int status, String code);   // 状态码、Content-Type、code、requestId 都断言
  Set<String> bodyKeys(HttpResponse<String> response);
  static String json(Map<String, Object> pairs);
  static String suffix();
}
```

  造数据的辅助（`createCash`、`recordExpense`、`categoryId` 这类）只收共用的部分，各测试类专用的留在原处。

  先看 `support/TestRequests`（F-001 留下的：注册、登录、改口令的请求体，带 Cookie 的 `getWithCookie`、`putJson`、`postNoBody`、`deleteNoBody`）：它和这里的请求辅助重叠。二选一，报告里写明选了哪个——就在 `TestRequests` 上扩（四个类改用它），或者新公共件收走请求的部分、`TestRequests` 只留 F-001 那几个类还在用的东西。不要留下两套并行的请求辅助。
- **要写的测试**：没有新的用例；四个类的现有用例（ACT、TXN、CAT 原有的）一个不少、全部通过，`@DisplayName` 里的用例编号不变。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（测试的行数明显减少，`git diff --stat` 里四个类的删行数大于公共件的增行数）。
- **步骤**：
  - [ ] 读四个类的辅助方法，列出哪些是逐字重复的、哪些是一处专用的；看 `support/TestRequests`，定下是扩它还是另建
  - [ ] 写公共件；四个类逐个换成它，每换一个跑一遍那个类
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`refactor(api): 收拢集成测试里重复的请求和断言辅助方法`

### Task 3：分类的聚合、领域服务和仓储的写方法

- **改哪些文件**：
  - 修改 `bookkeeping/domain/Category.java`（加工厂和三个修改方法）、`CategoryRepository.java`（加 `save`、`findAllForUpdate`、`delete`）
  - 新建 `bookkeeping/domain/service/CategoryPolicyDomainService.java`、`bookkeeping/domain/exception/CategoryErrorCode.java`、`CategoryException.java`
  - 修改 `bookkeeping/infrastructure/persistence/CategoryRepositoryImpl.java`、`JpaCategories.java`（加锁查询、按账本和标识更新；现有的排序加标识兜底）
  - 修改测试 `bookkeeping/domain/CategoryTest.java`；新建 `bookkeeping/domain/service/CategoryPolicyDomainServiceTest.java`、`bookkeeping/CategoriesWriteMigrationTest.java`（放模块根，和 `CategoriesMigrationTest` 一样）、`bookkeeping/infrastructure/persistence/CategoryLockingTest.java`（照 `AccountLockingTest` 的写法）
- **用到的接口**：`UuidV7Generator.next()`、`DomainException`、`ErrorCode`、`CategorySnapshot`；行锁的写法照 `JpaAccounts.findAllForUpdate`（`@Lock(LockModeType.PESSIMISTIC_WRITE)` 加 `@Query("… order by a.id")`）和 `AccountRepositoryImpl.findAllForUpdate`（空集合直接返回、不在这里包事务）。
- **产出的接口**：

```java
public class Category {
  public static Category copyOfTemplate(UUID id, UUID ledgerId, CategoryTemplateView template, Instant now);  // 现有
  public static Category create(UUID id, UUID ledgerId, CategoryType type, String name, Optional<UUID> parentId,
      Optional<String> icon, boolean passiveIncome, boolean principalFlow, UUID createdBy, int sortOrder, Instant now);
      // 名称去掉首尾空白；预置标记假、状态 ACTIVE；名称空或超过 10 个字、支出分类带被动收入标记时抛异常
  public void change(Optional<UUID> parentId, int sortOrder, String name, Optional<String> icon,
      boolean passiveIncome, boolean principalFlow, Instant now);   // 类型和状态不改
  public void hide(Instant now);                                     // 已隐藏时不做任何事
  public void unhide(Instant now);                                   // 正常时不做任何事
}

public class CategoryPolicyDomainService {   // 跨聚合的规则；账本的分类由调用方一次读出来整份传入，这里不查库
  public void checkParent(Category category, UUID newParentId, List<Category> ledgerCategories);
      // 不在账本里、类型不一致：CAT_PARENT_NOT_USABLE；是自己或自己的下级：CAT_PARENT_CYCLE；挂上去之后自己或自己的下级超过三级：CAT_DEPTH_EXCEEDED（执行 Task 3 时更正：原文写“挂上去超过三级”，只看了新父分类的深度，漏了带着下级挪动的情形——需求第 8 条“造成超过三级”）
  public void checkName(Category category, List<Category> ledgerCategories);            // 同一父分类（一级用空比）、同一类型下重名，不分状态：CAT_NAME_DUPLICATE；排除自己
  public void checkNoActiveChildren(Category category, List<Category> ledgerCategories); // 有状态正常的下级：CAT_HAS_CHILDREN
  public void checkNoChildren(Category category, List<Category> ledgerCategories);       // 有下级（任何状态）：CAT_HAS_CHILDREN
  public void checkParentActive(Category category, List<Category> ledgerCategories);     // 父分类已隐藏：CAT_PARENT_HIDDEN；一级分类不看
  public void checkMergeTarget(Category source, Category target, List<Category> ledgerCategories);
      // 目标不在账本里（target 为 null）、类型不一致、不是 ACTIVE、是来源自己或它的下级：CAT_MERGE_TARGET_INVALID（消息写明是哪一种）
  public Set<UUID> withDescendants(Set<UUID> selected, List<Category> ledgerCategories); // 选中的和它们的全部下级（含已隐藏）
  public int depthOf(UUID categoryId, List<Category> ledgerCategories);                  // 一级是 1
  public int nextSortOrder(Category category, List<Category> ledgerCategories);          // 同类型、同父分类里 sortOrder 的最大值加 1，没有时 1
}

public interface CategoryRepository {
  List<Category> saveAll(List<Category> categories);                       // 现有
  Category save(Category category);                                       // 新增：没保存过的插入，保存过的更新，返回受管实例
  List<Category> findAllByLedgerId(UUID ledgerId);                         // 现有；排序加标识兜底
  List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status);  // 现有
  Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id);          // 现有
  List<Category> findAllForUpdate(UUID ledgerId, Collection<UUID> ids);    // 新增：悲观写锁，按标识从小到大；空集合返回空列表
  void delete(Category category);                                         // 新增
}

public enum CategoryErrorCode { CAT_NAME_DUPLICATE, CAT_DEPTH_EXCEEDED, CAT_PARENT_NOT_USABLE, CAT_PARENT_CYCLE,
    CAT_HAS_CHILDREN, CAT_PARENT_HIDDEN, CAT_MERGE_TARGET_INVALID, CAT_PRESET, CAT_HAS_TRANSACTIONS }
```

- **要写的测试**：
  - `CategoryTest`：CAT-U01 到 CAT-U04（CAT-U02 表驱动）。
  - `CategoryPolicyDomainServiceTest`：CAT-U05 到 CAT-U13（CAT-U05、U06、U07、U08、U09、U10、U13 表驱动）。
  - `CategoriesWriteMigrationTest`（Testcontainers，直接用 JDBC 插行）：CAT-D02、CAT-D03、CAT-D04。
  - `CategoryLockingTest`：CAT-D08（事务一 `findAllForUpdate` 后不提交，事务二在另一个线程被挡住；两边返回的次序都按标识从小到大；另加空集合、无事务调用这两条口径，照 `AccountLockingTest`）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（领域层的分支覆盖率不低于 90%）。
- **步骤**：
  - [ ] 写 `CategoryTest` 的新用例和 `CategoryPolicyDomainServiceTest`，跑，确认失败
  - [ ] 实现 `Category` 的四个方法、错误码、异常类、领域服务，跑到通过（实现 `nextSortOrder` 时顺手核对第 5 章第 3 条的第四项：Spring Data 的派生查询对可空列取“同一父分类下最大值”的写法，确认没有别处需要它；报告里写一句）
  - [ ] 写 `CategoriesWriteMigrationTest`、`CategoryLockingTest`，跑，确认失败；实现仓储的三个方法和排序的兜底，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 加上分类的修改方法、领域服务和行锁`

### Task 4：交易的批量更新和记账时的分类锁

- **改哪些文件**：
  - 修改 `bookkeeping/domain/TransactionRepository.java`（加四个方法）、`infrastructure/persistence/TransactionRepositoryImpl.java`、`JpaTransactions.java`（四条 `@Modifying` 的 JPQL 和一条计数）
  - 修改 `bookkeeping/application/TransactionService.java`（`record` 和 `update` 里取分类的地方：锁完账户之后用 `categories.findAllForUpdate` 取分类，再在锁住的实例上做原来的检查）
  - 修改测试 `bookkeeping/application/TransactionServiceTest.java`；新建 `bookkeeping/TransactionsBulkUpdateTest.java`（Testcontainers，照 TXN-D06 所在的测试类的写法）
- **用到的接口**：Task 3 的 `CategoryRepository.findAllForUpdate`；现有的 `TransactionPolicyDomainService` 对分类的检查（不改）；`TransactionMaintenanceJobs` 里批量删除的写法（`@Modifying`、事务包在仓储的实现里）；两个线程的先例 `TransactionEndpointsIntegrationTest` 的 TXN-I29（918 行）。
- **产出的接口**：

```java
public interface TransactionRepository {
  // …现有的方法不变…
  int recategorize(UUID ledgerId, UUID fromCategoryId, UUID toCategoryId);   // update … set categoryId = :to where ledgerId = :ledgerId and categoryId = :from，含已删除未清除的
  int applyPrincipalAmount(UUID ledgerId, UUID categoryId);                 // set principalAmount = amount
  int clearPrincipalAmount(UUID ledgerId, UUID categoryId);                 // set principalAmount = null
  boolean existsByCategory(UUID ledgerId, UUID categoryId);                 // 含已删除未清除的
}
```

  `record` 和 `update` 的签名不变；`TransactionServiceTest` 里 `categories.findByLedgerIdAndId(…)` 的替身换成 `findAllForUpdate(…)`（返回 `List<Category>`），并断言它在账户的锁之后、领域的检查之前被调。
- **要写的测试**：
  - `TransactionsBulkUpdateTest`：CAT-D05、CAT-D06、CAT-D07。
  - `TransactionServiceTest`：现有用例改用 `findAllForUpdate`；加两条：记账时锁分类的调用次序（账户的锁在前）；编辑时锁这一笔的分类，改没改都锁（执行 Task 4 时更正：原文写“只锁改动过的分类”，不锁的话编辑会和批量重算交错，把旧的本金往来标记写回去；理由见执行记录）。
  - 第 5 章第 3 条的第二项（批量更新置空的写法）在这里试出来：报告里贴 JPQL 和 PostgreSQL 实际收到的 SQL。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 改 `TransactionServiceTest` 的替身和次序断言，跑，确认失败
  - [ ] 改 `TransactionService` 的两处，跑到通过
  - [ ] 写 `TransactionsBulkUpdateTest`，跑，确认失败；实现四条更新和计数，跑到通过；每条批量更新在 `DEBUG` 级别记改了几笔（第 5 章第 7 条，照 `CategoryRepositoryImpl` 里 `log.debug` 的写法）
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 加上交易的批量更新并在记账时锁住分类的行`

### Task 5：标签的表、聚合和仓储

- **改哪些文件**：
  - 新建 `services/api/src/main/resources/db/migration/V0012__create_tags.sql`
  - 新建 `bookkeeping/domain/` 下的 `Tag.java`、`TagRepository.java`、`exception/TagErrorCode.java`、`TagException.java`
  - 新建 `bookkeeping/infrastructure/persistence/JpaTags.java`、`TagRepositoryImpl.java`
  - 修改测试 `schema/SchemaMatchesDesignMigrationTest.java`（`BUSINESS_TABLES`、`TABLE_LIST` 加 `tags`；`EXPECTED_FOREIGN_KEYS` 加 `fk_tags_ledger_id`、`fk_tags_created_by`；类注释里的“十二张”改成“十三张”）、`src/test/resources/schema/expected-columns.csv`、`expected-indexes.csv`
  - 测试 `bookkeeping/domain/TagTest.java`、`bookkeeping/TagsMigrationTest.java`
- **用到的接口**：同 F-002 Task 1 的那几个（`UuidV7Generator`、`DomainException`、`ErrorCode`）；实体映射照 `Category`（应用赋值的主键、`@Transient` 的“已保存”标记、时间由调用方传入）；迁移照 `V0008__create_categories.sql`。
- **产出的接口**：

```java
public class Tag {
  public static Tag create(UUID id, UUID ledgerId, String name, UUID createdBy, Instant now);   // 名称去掉首尾空白；空或超过 20 个字抛异常
  public void rename(String name, Instant now);
  // 只读的 getter：getId、getLedgerId、getName、getCreatedBy、getCreatedAt、getUpdatedAt、isNew
}
public interface TagRepository {
  Tag save(Tag tag);
  List<Tag> findByLedgerId(UUID ledgerId);                           // 按名称排（照设计 1.3 节的名字）
  Optional<Tag> findByLedgerIdAndId(UUID ledgerId, UUID tagId);     // 不在这一账本里时为空；改名和删除（TAG-I09、TAG-I13）要用
  Optional<Tag> findByLedgerIdAndName(UUID ledgerId, String name);
  long countByLedgerId(UUID ledgerId);
  void delete(Tag tag);
}
public enum TagErrorCode { TAG_NAME_DUPLICATE, TAG_LIMIT_EXCEEDED }
```

  迁移的列、约束、索引照技术设计 3.2 节 `tags`（`ux_tags_ledger_id_name`、`ix_tags_created_by`）；第一行注释写 `-- F-003 …`。
- **要写的测试**：`TagTest`：TAG-U01 到 TAG-U03（U02 表驱动）。`TagsMigrationTest`：TAG-D01、TAG-D02；CAT-D01 里 `tags` 的部分（对照两个 CSV）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 认新表）。
- **步骤**：
  - [ ] 写迁移 `V0012`、两个 CSV 里 `tags` 的行和 `SchemaMatchesDesignMigrationTest` 的表清单，跑它，确认通过
  - [ ] 写 `TagTest`，跑，确认失败；实现 `Tag`、错误码、异常类，跑到通过
  - [ ] 写 `TagsMigrationTest`，跑，确认失败；实现 `JpaTags`、`TagRepositoryImpl`，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增标签的表、聚合和仓储`

### Task 6：分类的应用服务和接口

- **改哪些文件**：
  - 新建 `bookkeeping/application/CategoryService.java`（把现有的 `CategoryQueryService` 并进来，之后删掉它）、`application/dto/CreateCategoryRequest.java`、`UpdateCategoryRequest.java`、`MergeCategoryRequest.java`
  - 修改 `application/dto/CategoryResponse.java`（加 `status`、`isPreset`）、`api/CategoryController.java`（列表加 `includeHidden`，加六个写接口）
  - 修改 `ledger/application/LedgerAccessService.java`（加 `requireManageCategory`，照 `requireManageAccount` 的写法）
  - 测试：修改 `bookkeeping/CategoryEndpointsIntegrationTest.java`（F-002 已建，TXN-I51 到 TXN-I54 在里面；写的用例多，放进新建的 `bookkeeping/CategoryWriteEndpointsIntegrationTest.java`）、新建 `bookkeeping/api/CategoryControllerValidationTest.java`（MockMvc 独立环境的切片，只放参数校验，照 `TransactionControllerValidationTest`；里面把 `CategoryService` 换成替身。现在没有任何测试引用 `CategoryQueryService`，不用改别的）、`bookkeeping/application/CategoryServiceTest.java`
- **用到的接口**：Task 3 的全部产出；Task 4 的 `recategorize`、`applyPrincipalAmount`、`clearPrincipalAmount`、`existsByCategory`；`LedgerPermission.MANAGE_CATEGORY`；`AccountService` 里把 `DataIntegrityViolationException` 转成 `ACT_NAME_DUPLICATE` 的写法（161、235 行附近）；`RawBodyCachingAdvice` 不需要。
- **产出的接口**：

```java
public class CategoryService {
  public List<CategoryResponse> list(UUID userId, UUID ledgerId, boolean includeHidden);     // READ；readOnly 事务
  public CategoryResponse create(UUID userId, UUID ledgerId, CreateCategoryRequest request);  // MANAGE_CATEGORY
  public CategoryResponse update(UUID userId, UUID ledgerId, UUID categoryId, UpdateCategoryRequest request);
  public CategoryResponse hide(UUID userId, UUID ledgerId, UUID categoryId);
  public CategoryResponse unhide(UUID userId, UUID ledgerId, UUID categoryId);
  public CategoryResponse merge(UUID userId, UUID ledgerId, UUID categoryId, MergeCategoryRequest request);   // 返回来源（已隐藏）
  public void delete(UUID userId, UUID ledgerId, UUID categoryId);
}
public record CreateCategoryRequest(CategoryType type, String name, UUID parentId, String icon,
    Boolean passiveIncome, Boolean principalFlow) {}   // 执行 Task 6 时更正：这两个标记用包装类型，请求里缺了字段时缺省是假（这个版本的 Jackson 缺了基本类型的字段会直接 400）
public record UpdateCategoryRequest(String name, UUID parentId, String icon, Boolean passiveIncome, Boolean principalFlow) {}
public record MergeCategoryRequest(UUID targetId) {}
public record CategoryResponse(UUID id, CategoryType type, UUID parentId, String name, String icon,
    boolean isPassiveIncome, boolean isPrincipalFlow, int sortOrder, CategoryStatus status, boolean isPreset) {}
// ledger/application/LedgerAccessService
public void requireManageCategory(UUID userId, UUID ledgerId);
```

  编排照设计 1.2 节的表：每个公开方法第一行是权限判定；锁的次序是按标识从小到大；`create` 和 `update` 先查重再保存，保存时唯一约束被违反也转成 `CAT_NAME_DUPLICATE`；`update` 里本金往来标记变了、`merge` 里改归之后调批量更新；删除的三个条件（预置、下级、交易）各有自己的错误码。接口的路径、状态码、错误码照设计 2.1 节；`hide`、`unhide` 没有请求体。明细码 `UNEXPECTED`（支出分类带被动收入标记）在应用服务里判，照 `TransactionService.checkConditionalRequired` 的写法。
- **要写的测试**：
  - `CategoryServiceTest`（纯单元，仓储用替身）：编排的次序（权限判定在最前、锁在读之前）、每个错误码各一条、标记没变时不调批量更新、变了才调；CAT-I28（仓储的替身抛 `DataIntegrityViolationException` 时抛的是 `CAT_NAME_DUPLICATE` 对应的领域异常）。
  - 切片测试（独立环境里没有安全过滤链，只放参数校验）：CAT-I23、I24、I48、I94（明细码是约束的名字）。
  - 集成测试（用 Task 2 的公共件。没有登录、必须先改密码、跨站都由过滤器和权限判定给出，独立环境里没有，所以也在这一类，照 F-002 的 ACT-I01、ACT-I02）：CAT-I01 到 I06、I10、I11、I12 到 I22、I25 到 I27、I31、I32、I33 到 I47、I49、I51（别人的账本，六个写接口都是 403）、I55、I56、I57 到 I65、I70、I71、I72 到 I76、I80、I81、I82 到 I93（含 I84a）、I97、I98、I99 到 I105；CAT-I110、CAT-I111 里分类的六个写接口；CAT-I63 到 I65 要先造交易（`TestAccounts.recordExpense`）。
  - CAT-I50、CAT-I50a 照 `AccountLockingTest`（TXN-D10）的做法：用 `TransactionTemplate` 把一个事务包住、拿到分类的锁之后停在提交前（`CountDownLatch`），另一个请求在别的线程发，用带超时的 `Future.get` 断言它在此之前拿不到返回；哪一方停在应用服务里照用例表里写的。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `CategoryServiceTest` 和切片测试，跑，确认失败
  - [ ] 加 `requireManageCategory`、请求对象和响应的字段，实现 `CategoryService` 和控制器，把 `CategoryQueryService` 并进来，跑到通过
  - [ ] 写集成测试（先写正常的路径，再逐个错误码），每写一批跑一批；CAT-I50、I50a 最后写
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 加上分类的管理接口`

### Task 7：标签的应用服务和接口

- **改哪些文件**：新建 `bookkeeping/application/TagService.java`、`api/TagController.java`、`application/dto/TagResponse.java`、`TagListResponse.java`、`CreateTagRequest.java`、`UpdateTagRequest.java`；测试 `bookkeeping/application/TagServiceTest.java`、`bookkeeping/TagEndpointsIntegrationTest.java`、`bookkeeping/api/TagControllerValidationTest.java`（MockMvc 独立环境的切片，只放参数校验，照 `CategoryControllerValidationTest`）。
- **用到的接口**：Task 5 的全部产出；`LedgerAccessService.requireManageCategory`、`requireRead`。
- **产出的接口**：

```java
public class TagService {
  public TagListResponse list(UUID userId, UUID ledgerId);
  public TagResponse create(UUID userId, UUID ledgerId, CreateTagRequest request);          // 重名、满 50 个：TAG_NAME_DUPLICATE、TAG_LIMIT_EXCEEDED
  public TagResponse rename(UUID userId, UUID ledgerId, UUID tagId, UpdateTagRequest request);
  public void delete(UUID userId, UUID ledgerId, UUID tagId);                                // 不在路径里的账本或不存在：404（GlobalErrorCode.NOT_FOUND）
}
public record CreateTagRequest(@NotBlank @Size(max = 20) String name) {}
public record UpdateTagRequest(@NotBlank @Size(max = 20) String name) {}
public record TagResponse(UUID id, String name, Instant createdAt, Instant updatedAt) {}
public record TagListResponse(List<TagResponse> items) {}
// api/TagController：PATH_TAGS = "/api/v1/ledgers/{ledgerId}/tags"
```

- **要写的测试**：`TagServiceTest`：编排和四个错误（重名、上限、改名时排除自己、不存在）。切片：TAG-I06（参数校验）。集成（401、必须先改密码、跨站都在这一类，理由同 Task 6）：TAG-I01（四个方法都是 401）、TAG-I02（四个方法都是必须先改密码的 403）、TAG-I03 到 I05、I07 到 I14（TAG-I03 是对别人的账本发四个方法，都是 403）；CAT-I110、CAT-I111 里标签的三个写接口（接在 Task 6 那两条的后面）。
- **怎么验证**：同 Task 6。
- **步骤**：
  - [ ] 写 `TagServiceTest` 和切片测试，跑，确认失败
  - [ ] 实现 `TagService`、`TagController` 和四个请求响应对象，跑到通过
  - [ ] 写集成测试，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 加上标签的管理接口`

### Task 8：流水的查找

- **改哪些文件**：
  - 新建 `bookkeeping/domain/TransactionFilter.java`（带做规范化的静态工厂）、`TransactionSearchPage.java`
  - 修改 `bookkeeping/domain/TransactionRepository.java`（加 `search`，删 `findAllByLedgerId(ledgerId, accountId, page, pageSize)`）、`infrastructure/persistence/TransactionRepositoryImpl.java`、`JpaTransactions.java`（删 `LIST_CONDITIONS`、`selectPage`、`countPage`；条件改由 Criteria 拼，放在 `TransactionRepositoryImpl` 里）
  - 修改 `bookkeeping/application/TransactionService.java`（`list` 的签名改成收 `TransactionFilter`，用 `CategoryPolicyDomainService.withDescendants` 展开分类，校验两个区间）、`application/dto/TransactionListResponse.java`（加 `incomeTotal`、`expenseTotal`）、`api/TransactionController.java`（`list` 的参数）
  - 测试：新建 `bookkeeping/domain/TransactionFilterTest.java`、`bookkeeping/TransactionSearchIntegrationTest.java`、`bookkeeping/TransactionSearchQueryTest.java`（数据层，照 TXN-D06 所在的类）；修改 `bookkeeping/application/TransactionServiceTest.java`、`bookkeeping/api/TransactionControllerValidationTest.java`、`bookkeeping/TransactionEndpointsIntegrationTest.java`（TXN-I05 到 I09 改调新的签名，断言不变）
  - 删掉的方法在另外三个测试类里还有调用，一起改调 `search`、断言不变：`bookkeeping/infrastructure/persistence/TransactionQueriesTest.java`（273、355、399 行的三条：按账户筛选、标识兜底、翻页，留在原类里）、`bookkeeping/application/TransactionServiceTest.java`（175、889、906 行的替身）、`bookkeeping/AccountEndpointsIntegrationTest.java`（1644 行 `deleteOnlyExpense` 里的一处）
- **用到的接口**：`CategoryPolicyDomainService.withDescendants`（Task 3）；`JpaTransactions.sumByAccountSide` 的 `case when … then … else 0 end` 写法（合计用）；`TransactionPage` 的用法（新的结果对象照它写）；`GlobalExceptionHandler` 对明细码的取值（加 `RANGE`）。
- **产出的接口**：

```java
public record TransactionFilter(Set<UUID> accountIds, Set<UUID> categoryIds, Set<TransactionType> types,
    String keyword, LocalDate dateFrom, LocalDate dateTo, BigDecimal amountMin, BigDecimal amountMax, Boolean principal) {
  /** 规范化：集合为空或含空值视为不筛（空集）；关键词去掉首尾空白、转小写、转义 % _ \ 并包上 %，只含空白时是 null。 */
  public static TransactionFilter of(Collection<UUID> accountIds, Collection<UUID> categoryIds,
      Collection<TransactionType> types, String keyword, LocalDate dateFrom, LocalDate dateTo,
      BigDecimal amountMin, BigDecimal amountMax, Boolean principal);
}
public record TransactionSearchPage(List<Transaction> items, long total, BigDecimal incomeTotal, BigDecimal expenseTotal) {}
// TransactionRepository
TransactionSearchPage search(UUID ledgerId, TransactionFilter filter, int page, int pageSize);
// TransactionService
TransactionListResponse list(UUID userId, UUID ledgerId, TransactionFilter filter, int page, int pageSize);
//    区间前后颠倒时抛 VALIDATION_FAILED，details 里 field 是 dateTo 或 amountMax、code 是 RANGE
// TransactionController.list(CurrentUser, ledgerId, accountId: List<UUID>, categoryId: List<UUID>, type: List<TransactionType>,
//    keyword: String(@Size(max = 200)), dateFrom, dateTo, amountMin, amountMax, principal: Boolean, page, pageSize)
```

  合计是一条聚合查询：`count(t)`、`sum(case when t.type = INCOME then t.baseAmount else 0 end)`、`sum(case when t.type = EXPENSE then t.baseAmount else 0 end)`，没有时是 0；三项同一个查询、同一组条件。第 5 章第 3 条的第一项（Criteria 的 `in`、`exists`、`lower` 加 `like` 带转义）在这里试出来，报告里贴生成的 SQL。
- **要写的测试**：`TransactionFilterTest`：SRCH-U01、SRCH-U02。集成：SRCH-I04 到 SRCH-I28（I26 的参数不合法是 422、明细码 `INVALID_FORMAT`，走 `MethodArgumentTypeMismatchException` 那条路径；`pageSize` 超上限沿用 TXN-I08）。数据层：SRCH-D01、SRCH-D02。`TransactionServiceTest`：区间颠倒的两条、展开分类的调用。
- **怎么验证**：同 Task 6。
- **步骤**：
  - [ ] 写 `TransactionFilterTest`，跑，确认失败；实现 `TransactionFilter`，跑到通过
  - [ ] 改 `TransactionServiceTest`、`TransactionControllerValidationTest`、`TransactionEndpointsIntegrationTest` 里列表的调用，跑，确认失败
  - [ ] 实现 `search`（Criteria；在 `DEBUG` 级别记一条，第 5 章第 7 条，照 `CategoryRepositoryImpl` 的写法）、`TransactionService.list`、响应的两个字段、控制器的参数，跑到通过
  - [ ] 写 `TransactionSearchIntegrationTest`、`TransactionSearchQueryTest`，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 加上流水列表的筛选条件和收支合计`
  （执行时的调整，2026-12-28：① 这个任务的接口让控制器调用领域值对象 `TransactionFilter.of(...)`、查询参数 `type` 用领域的枚举，和 ArchUnit 的规则“接口层不碰领域模型”（接口层不依赖任何领域类，只豁免 shared 的异常）冲突，计划评审时漏对了。实现者先把规则放宽成“放行全部领域的 record 和枚举”，修复轮改成放行范围最小的暂定形态：领域的枚举放行，值对象只放行一张写死的名单（现在只有 `TransactionFilter`），实体、仓储接口、领域服务、领域异常和名单之外的 record（包括包着实体的 `TransactionPage`、`TransactionSearchPage`）照旧拦，规则测试里把这条边界钉住。这个口径等用户确认；确认之后《代码规范》3.6 第 2 条、3.5 第 5 条（用例的入参是 `XxxRequest`）要不要补一句，放在文档同步的任务里提案。② `TransactionEndpointsIntegrationTest` 没有改：决策 08 让只传一个 `accountId=` 的调用照旧可用，TXN-I05 到 I09 的断言不变。③ 用例表升到 v0.7：补 SRCH-I29（关键词超过 200 字的切片用例），SRCH-D02 的样本改成两位小数下就不相等的值。）

### Task 9：接口服务的收尾

- **改哪些文件**：`services/api/openapi.json`（重新导出）、`src/test/java/…/shared/api/OpenApiContractTest.java`（`FEATURE_ENDPOINTS` 加 10 个端点，`@DisplayName` 里写死的数量跟着改）。
  （执行时的调整，2026-12-28：契约测试比的是导出文件和接口服务现生成的文档是否一致，所以接口一变、导出文件没变，全量检查就是红的。原计划把导出和加清单都留到 Task 9，Task 6 到 Task 8 的“`spotlessApply check` 通过”就做不到。改成 Task 6、7、8 每个接口任务收尾时各自重新导出、把自己新增的端点加进清单（Task 6 加分类的六个写接口，Task 7 加标签的四个，Task 8 重新导出流水列表的参数和响应字段），这个任务只做最后的核对：导出的文件没有变化、33 个端点对着设计第 2 章逐个核、全量检查和领域层的覆盖率。）
- **做什么**：`./gradlew exportOpenApi`；`FEATURE_ENDPOINTS` 加 `/categories` 的 `post`，`/categories/{categoryId}` 的 `put`、`delete`，`/categories/{categoryId}/hide`、`unhide`、`merge` 的 `post`，`/tags` 的 `get`、`post`，`/tags/{tagId}` 的 `put`、`delete`。
- **要写的测试**：`OpenApiContractTest` 原有的三条（API-C01、API-C02）照旧通过。
- **怎么验证**：`./gradlew cleanTest spotlessCheck check jacocoTestReport`，先导出 Docker 的两个环境变量（值在 F-001 计划第 1 节）；全部通过，领域层有分支的类每个不低于 90%；看结果文件的时间戳确认测试真的执行了。`git diff services/api/openapi.json` 里只有新增的端点、`listCategories` 的 `includeHidden` 和两个响应字段、`listTransactions` 的参数和两个字段。
- **步骤**：
  - [ ] `./gradlew exportOpenApi`，改 `OpenApiContractTest`
  - [ ] 跑全量检查
  - [ ] 提交：`test(api): 更新契约清单并重新导出接口文档`

## 6. 前端

### Task 10：前端的纯函数

- **改哪些文件**：新建 `lib/query-params.ts`（含测试）、`features/transactions/transfer-direction.ts`（含测试）、`features/categories/category-tree.ts`（含测试）、`features/categories/category-icons.tsx`（照 `features/accounts/account-icons.tsx` 的结构：键到图标元素的映射，只能从客户端组件里引）；修改 `app/(app)/transactions/page.tsx`（`pageOf` 换成公共的读法）、`transactions/new/page.tsx`、`transfers/new/page.tsx`（`firstOf` 换成公共的读法，行为改成取第一个）；先跑 `pnpm gen:api` 更新 `lib/api/types.gen.ts`（Task 9 之后接口的类型变了）。
- **用到的接口**：`CategoryResponse`（生成类型，Task 9 之后带 `status`、`isPreset`）、`TransactionResponse`（`accountId`、`toAccountId`、`type`、`amount`）。
- **产出的接口**：

```ts
// lib/query-params.ts
export type Param = string | string[] | undefined;
export function firstParam(value: Param): string | undefined;       // 取第一个；数组为空时 undefined
export function listParam(value: Param): string[];                   // 可重复的参数全收；不是数组时包成一层
// features/transactions/transfer-direction.ts
export type AmountSign = "positive" | "negative" | "neutral";
export function transferSign(transaction: TransactionResponse, selectedAccountIds: readonly string[]): AmountSign;
// features/categories/category-tree.ts
export interface CategoryNode { category: CategoryResponse; children: CategoryNode[] }
export function buildCategoryTree(categories: CategoryResponse[], type?: CategoryResponse["type"]): CategoryNode[];
      // 一级在前、下级嵌在 children 里；同级按 sortOrder、再按 id
export function flattenTree(nodes: CategoryNode[]): { category: CategoryResponse; depth: number }[];   // depth：一级是 0
export function descendantIds(categories: CategoryResponse[], ids: readonly string[]): Set<string>;
export function indentLabel(depth: number, name: string): string;                                    // 每级一个全角空格
```

- **要写的测试**：`query-params.test.ts`：WEB-U24 的函数部分（`firstParam(["a","b"])` 是 `a`、`listParam("x")` 是 `["x"]`、`listParam(["x","y"])` 是 `["x","y"]`）。`transfer-direction.test.ts`：WEB-U26。`category-tree.test.ts`：三级、排序、`flattenTree` 的深度、`descendantIds` 含已隐藏的。
- **怎么验证**：在 `apps/web` 里 `pnpm gen:api` 之后依次跑 `format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`，退出码都是 0。
- **步骤**：
  - [ ] `pnpm gen:api`；跑一遍检查，确认生成的类型更新后现有代码仍然通过
  - [ ] 核对 `@ant-design/icons` 6.3.4 里给分类图标集用的图标都存在（第 5 章第 3 条的第五项；名字以实际导出为准，报告里列出核对过的名字）
  - [ ] 写三个测试文件，跑，确认失败
  - [ ] 实现三个纯函数和图标集，把三处读地址栏的地方换成 `firstParam`，跑到通过（记一笔、转账两页对重复参数的行为变了，各自的页面测试补一条）
  - [ ] 提交：`feat(web): 加上读地址栏参数、转账正负和分类树的公共函数`

### Task 11：分类与标签的管理页

- **改哪些文件**：新建 `app/(app)/settings/categories/page.tsx`（服务端取数）和它的测试、`features/categories/api.ts`（`listCategories(ledgerId, { includeHidden })`、`hideCategory`、`unhideCategory`、`deleteCategory`、`listTags`、`createTag`、`renameTag`、`deleteTag`）、`features/categories/components/CategoryManageList.tsx`、`HiddenCategories.tsx`、`features/tags/components/TagManager.tsx`、两处的 `test-fixtures.ts`；修改 `features/app-shell/components/AppShell.tsx`（导航加“分类与标签”）和它的测试；修改 `features/accounts/components/AccountManageList.tsx`、`ArchivedAccounts.tsx`（把“动作失败”的状态抽成一个公共的组件或 hook，三处共用——F-002 遗留第 10 条）。
- **用到的接口**：`serverRequest`、`currentLedgerId`、`requireUser`；`GET /categories?includeHidden=true`、`GET /tags` 和六个写接口（Task 6、7）；`AccountManageList` 的做法（`router.refresh()`、失败时把接口的说明显示在这一项旁边）。
- **产出的接口**：

```ts
// features/categories/api.ts
export async function listCategories(ledgerId: string, options: { includeHidden: boolean }): Promise<CategoryListResponse>;
export async function listTags(ledgerId: string): Promise<TagListResponse>;
export async function hideCategory(ledgerId: string, categoryId: string): Promise<CategoryResponse>;
export async function unhideCategory(ledgerId: string, categoryId: string): Promise<CategoryResponse>;
export async function deleteCategory(ledgerId: string, categoryId: string): Promise<void>;
export async function createTag(ledgerId: string, body: CreateTagRequest): Promise<TagResponse>;
export async function renameTag(ledgerId: string, tagId: string, body: UpdateTagRequest): Promise<TagResponse>;
export async function deleteTag(ledgerId: string, tagId: string): Promise<void>;
// 公共的“动作失败”状态（放在 lib/ 或 features/app-shell/，名字实现者定，三处共用）
```

- **要写的测试**：页面和组件的 Vitest：WEB-U01 到 WEB-U09、WEB-U30；`AppShell` 的导航多一项。管理页的登录保护是 WEB-U29 的一部分。
- **怎么验证**：同 Task 10 的那串命令。
- **步骤**：
  - [ ] 写组件的测试，跑，确认失败
  - [ ] 实现页面、`api.ts`、三个组件、导航；把“动作失败”的状态抽出来，账户的两处换成它
  - [ ] 跑到通过；`pnpm build`
  - [ ] 控制者在真实运行的应用里打开这一页核对（布局、已隐藏一栏、标签一栏）
  - [ ] 提交：`feat(web): 加上分类与标签的管理页`

### Task 12：新增、编辑、合并分类的页面

- **改哪些文件**：新建 `app/(app)/settings/categories/new/page.tsx`、`[categoryId]/edit/page.tsx`、`[categoryId]/merge/page.tsx` 和它们的测试、`features/categories/components/CategoryForm.tsx`、`MergeForm.tsx`；`features/categories/api.ts` 加 `createCategory`、`updateCategory`、`mergeCategory`。
- **用到的接口**：Task 1 的 `useFormSubmit`；Task 10 的 `buildCategoryTree`、`flattenTree`、`descendantIds`、`indentLabel`、`category-icons`；`applyApiErrorToForm`；`GET /categories`（新增页的父分类选项）和 `GET /categories?includeHidden=true`（编辑、合并页）。
- **产出的接口**：

```ts
export async function createCategory(ledgerId: string, body: CreateCategoryRequest): Promise<CategoryResponse>;
export async function updateCategory(ledgerId: string, categoryId: string, body: UpdateCategoryRequest): Promise<CategoryResponse>;
export async function mergeCategory(ledgerId: string, categoryId: string, body: { targetId: string }): Promise<CategoryResponse>;
```

  表单的字段和规则照设计 4.2 节：类型（新增时可选、默认支出；编辑时只显示）、名称（必填、最多 10 个字）、父分类（选填；同类型、状态正常、不是自己和自己的下级、没到第三级）、图标（选填）、被动收入（只有收入分类显示）、本金往来。接口的说明落在对应字段：`CAT_NAME_DUPLICATE` 落名称，`CAT_PARENT_CYCLE`、`CAT_DEPTH_EXCEEDED`、`CAT_PARENT_NOT_USABLE` 落父分类，其余落表单上方。保存成功回 `/settings/categories`。
- **要写的测试**：WEB-U10 到 WEB-U16、WEB-U29 的其余三页。
- **怎么验证**：同 Task 10。
- **步骤**：
  - [ ] 写三个页面的测试，跑，确认失败
  - [ ] 实现两个表单组件和三个页面
  - [ ] 跑到通过；`pnpm build`
  - [ ] 控制者在真实运行的应用里把新增、编辑、合并各走一遍
  - [ ] 提交：`feat(web): 加上新增、编辑和合并分类的页面`

### Task 13：记账和编辑流水的分类选项到三级

- **改哪些文件**：修改 `features/transactions/components/TransactionFields.tsx`（`categoryOptions` 改用 `buildCategoryTree` 和 `flattenTree`，缩进按深度；有图标的带图标）。`TransactionFields` 和 `TransactionForm` 都没有自己的测试文件，WEB-U20 写在渲染表单的两个测试里：记一笔的部分在 `RecordTransactionForm.test.tsx`，编辑的部分在 `TransactionDetail.test.tsx`。
- **用到的接口**：Task 10 的分类树函数和图标集。
- **产出的接口**：无。
- **要写的测试**：WEB-U20；`withCurrentOption` 的现有行为不变（F-002 的用例照旧）。
- **怎么验证**：同 Task 10。
- **步骤**：
  - [ ] 写 WEB-U20，跑，确认失败（第三级的分类不在选项里）
  - [ ] 改 `categoryOptions`，跑到通过
  - [ ] 提交：`feat(web): 显示记账的三级分类选项`

### Task 14：流水页的筛选、合计、空态和翻页

- **改哪些文件**：修改 `app/(app)/transactions/page.tsx`（读地址栏、补默认日期、三个请求并行、页码越界时 `redirect` 到最后一页、渲染合计和筛选栏）、它的测试；新建 `features/transactions/components/TransactionFilters.tsx`、`TransactionTotals.tsx`；修改 `TransactionList.tsx`（收 `accountIds` 和“有没有条件”，转账的正负用 `transferSign`，两种空态）、`TransactionAmount.tsx`（接受符号）、`TransactionPagination.tsx`（把全部条件带上）；`features/accounts` 里“看这个账户的流水”的链接和首页“全部流水”的入口不变（地址不带日期，默认本月）。
- **用到的接口**：Task 10 的 `firstParam`、`listParam`、`transferSign`；`todayInLedgerZone`（`@/lib/ledger-date`）；`formatAmount`；`GET /transactions` 的新参数、`GET /categories?includeHidden=true`、`GET /accounts?includeArchived=true`。
- **产出的接口**：

```ts
// features/transactions/search-params.ts（页面和组件共用）
export interface TransactionSearch {
  keyword?: string; from?: string; to?: string; allDates: boolean;
  types: TransactionResponse["type"][]; min?: string; max?: string;
  categoryIds: string[]; accountIds: string[]; principal?: "true" | "false"; page: number;
}
export function readSearch(params: Record<string, Param | undefined>, today: string): TransactionSearch;
      // 没带 from、to、range 时补本月；range=all 时 allDates；page 不是正整数时 1
export function toApiQuery(search: TransactionSearch, pageSize: number): URLSearchParams;
export function toHref(search: TransactionSearch): string;                 // 地址栏的写法，翻页和查询共用
export function hasUserFilter(search: TransactionSearch): boolean;         // 除默认日期之外有没有条件
```

  筛选栏是一个 antd `Form`（客户端组件），初始值来自地址栏，点“查询”时 `router.push(toHref(…))`（页码回到 1），点“重置”时 `router.push("/transactions")`；最小大于最大时在表单里提示、不跳转。页码越界的重定向在服务端页面里做：`list.total > 0 && page > 最后一页` 时 `redirect(toHref({ …search, page: 最后一页 }))`。
- **要写的测试**：`search-params.test.ts`（WEB-U24 的其余部分，含跨年那一刻）；组件和页面的测试：WEB-U21 到 WEB-U23、WEB-U25、WEB-U27、WEB-U28；F-002 用例表的 WEB-U10、WEB-U11（流水列表的两条）改成新的结构后照旧通过。
- **怎么验证**：同 Task 10。
- **步骤**：
  - [ ] 写 `search-params` 的测试，跑，确认失败；实现它
  - [ ] 写筛选栏、合计、空态、翻页的测试，跑，确认失败
  - [ ] 改页面、`TransactionList`、`TransactionAmount`、`TransactionPagination`，实现两个新组件，跑到通过；`pnpm build`
  - [ ] 控制者在真实运行的应用里：默认本月、每个条件各筛一次、从账户页进来、翻页带条件、越界页码
  - [ ] 提交：`feat(web): 加上流水页的筛选、合计和新的空态`
  （执行时的调整，2026-12-28：① `TransactionSearch` 多了一个 `defaultDates: boolean`。地址栏没带 `from`、`to`、`range` 时页面补的本月，和用户在筛选栏里确认过的本月要分得开：前者翻页时不写进地址、也不算条件，后者照带、算条件。四个函数的签名和口径不变。② 文件清单漏了流水详情：从带条件的列表点进详情，保存或删除之后要回到带条件的列表（需求第 43 条“从详情返回之后条件还在”、E2E-16）。行链接在列表地址不是 `/transactions` 时带上 `next`（编码后的列表地址），详情页用 `firstParam` 读出来交给详情，成功后 `router.push(safeNextPath(next, "/transactions"))`。③ 筛选栏的布局：九个字段纵向排成一列时表单高 837px，改成 antd 的栅格横排（桌面三行、窄屏换行），字段、校验和提交的逻辑不变。④ 日期范围用两个输入框加格式校验，不用 `RangePicker`（`dayjs` 只是 antd 的传递依赖，不引新的依赖）。⑤ 用例表升到 v0.8：WEB-U28 回到第 1 页的地址按 `toHref` 的口径不写 `page`。）

### Task 15：端到端用例

- **改哪些文件**：新建 `apps/web/e2e/categories-and-search.spec.ts`；修改算注册预算的注释，三处一起改（PR 冒烟 8 次、最坏 13；全量 11 次、最坏 19）：`.github/workflows/ci.yml`（154 到 158 行）、`apps/web/e2e/auth.spec.ts` 的文件头（22、23 行）、`apps/web/e2e/accounts.spec.ts` 的文件头（24、25 行）。
- **用到的接口**：`e2e/support.ts` 的 `registerThroughApi`、`createAccountThroughApi`、登录的辅助（照 `accounts.spec.ts` 的 `registerAndCreateAccounts`）；三条用例在同一个 `describe` 里，标成串行（`test.describe.configure({ mode: "serial" })`），`beforeAll` 里经接口注册一次，三条各自登录；串行的含义和预算的算法见第 1 节“端到端的注册预算”。
- **产出的接口**：无。
- **要写的测试**：E2E-15（标 `@smoke`）、E2E-16、E2E-17，步骤照用例表。
- **怎么验证**：`pnpm test:e2e categories-and-search` 在本机的整套环境里（接口服务的 jar、5433 的库、3000 的 `next start`，起法照 F-002 的 Task 15）三条通过；`pnpm test:e2e` 全部通过（F-002 的 15 条不变）；在浏览器里核一遍 E2E-15 的三步。
- **步骤**：
  - [ ] 写三条用例，跑，确认失败
  - [ ] 对着实现修到通过（实现有问题回到对应的任务修，不在这条用例里绕）
  - [ ] 用一次故意失败的运行数注册的次数（让一条用例必然失败、开着重试，只跑这个文件，看库里多出来的用户数或接口服务的日志）：第一次 1 次，整组重试之后 2 次，和预算的算法一致；对不上就在这一步把限流调够，并在执行记录里写明
  - [ ] 改三处预算的注释；跑全部端到端
  - [ ] 提交：`test(web): 加上分类管理和流水查找的三条端到端用例`

## 7. 文档与收尾

### Task 16：文档同步

- **改哪些文件**（照技术设计第 6 章的清单，产品负责人已确认）：`docs/product/问题与澄清记录.md`（新增一条：7 个产品规则的决定、US-TXN-02 的“多级”在 M1 的状态、这份清单的确认；升到 v0.11）、`docs/product/specs/13-通用与设置.md`（2.3 节和 FS-SET-02 的标签名称长度改成 1 到 20 个字；升到 v0.2）、`docs/technical/数据模型.md`（标签的里程碑、3.9 节、第 5 章；升到 v0.5）、`docs/technical/接口契约.md`（第 3 章、2.2 节的“乐观锁”、第 5 章；升到 v0.7）、`docs/technical/总体架构.md`（3.3、3.7 节；升到 v0.5）、`standards/代码规范.md`（3.9 节补一句；升到 v0.6）、`services/api/README.md`、`apps/web/README.md`、`CLAUDE.md`（目录、页面、导航和说法）。
  （执行时的调整，2026-12-28：① 问题与澄清记录和数据模型各多升一个小版本——写计划时它们是 v0.11 和 v0.5，PR #25 已经升过，实际升到 v0.12 和 v0.6；② 顺带更正本 feature 技术设计 4.1 节合并页的取数（补上 `includeHidden=true`），技术设计升到 v0.5，它的评审记录补记 v0.4、v0.5 的来历；③ 评审之后控制者补了两处：《数据模型》3.9 节加锁的操作里有“新增”，问题与澄清记录 Q-42 里一处并列的标点。）
- **做什么**：逐条照清单改，每处升一个小版本、在修订记录里记一行；清单之外发现的连带问题不改，报告里列出来。产品文档的改法照 Q-41 那次的写法。
- **怎么验证**：`python3 scripts/check-docs.py` 四项核对通过（先导出 UTF-8 的 `LANG`）。
- **步骤**：
  - [ ] 改问题与澄清记录和《通用与设置》
  - [ ] 改四份技术文档和代码规范
  - [ ] 改两个 README 和 `CLAUDE.md`
  - [ ] 跑 `check-docs.py`
  - [ ] 提交：`docs: 同步 F-003 涉及的文档`

### Task 17：收尾

- **做什么**：两个代码库的全量检查（接口服务 `./gradlew cleanTest spotlessCheck check jacocoTestReport`；前端 `format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`、`audit --audit-level high`；端到端全量；`check-docs.py`）；真实运行的应用里把新页面和每条编辑流程打开一遍、不改字段直接保存走一遍；整条分支的评审分四路（接口服务主代码与迁移、接口服务测试、前端、横切面），修复、复审；执行记录（总览、每个任务、整体评审）和测试与验收（结果、53 条验收标准的落点、MAN-21 到 MAN-25、遗留问题）；名片的状态改成“测试中”要在合并之后；PR 的说明照《评审与发布》第 1 章。
- **怎么验证**：全部检查通过；`gh pr create` 之后四项检查通过，再用 squash 合并（控制者做）。
- **步骤**：
  - [ ] 全量检查
  - [ ] 四路评审、修复、复审
  - [ ] 补齐执行记录和测试与验收
  - [ ] 推送、开 PR（`feat: 实现 F-003 分类标签与流水查找`），等四项检查

## 8. 用例到任务的对照

每个任务要写哪些用例，在这里列全（任务的小节里写的是范围和要点，以这张表为准）。测试用例里编号相邻的用例写在同一个测试类里。CAT-I110、CAT-I111 各写一次、分两段（Task 6 写分类的六个写接口，Task 7 接上标签的三个）；WEB-U24 拆在 Task 10 和 Task 14、WEB-U29 拆在 Task 11 和 Task 12，以表里“的部分”“的那一条”为准。

| 任务 | 用例 |
|---|---|
| 1 `useFormSubmit` | WEB-U17 到 WEB-U19 |
| 2 集成测试的公共件 | 没有新的用例；F-002 的集成用例（ACT、TXN 和分类只读列表的 TXN-I51 到 TXN-I54）一个不少 |
| 3 分类的聚合、领域服务和仓储 | CAT-U01 到 CAT-U13；CAT-D02 到 CAT-D04、CAT-D08 |
| 4 交易的批量更新和分类锁 | CAT-D05 到 CAT-D07 |
| 5 标签的表、聚合和仓储 | TAG-U01 到 TAG-U03；CAT-D01；TAG-D01、TAG-D02 |
| 6 分类的应用服务和接口 | CAT-I01 到 CAT-I06、CAT-I51；CAT-I10 到 CAT-I28；CAT-I31 到 CAT-I50、CAT-I50a；CAT-I55 到 CAT-I65；CAT-I70 到 CAT-I76；CAT-I80 到 CAT-I84、CAT-I84a、CAT-I85 到 CAT-I94；CAT-I97 到 CAT-I105；CAT-I110、CAT-I111 里分类的六个写接口 |
| 7 标签的应用服务和接口 | TAG-I01 到 TAG-I14；CAT-I110、CAT-I111 里标签的三个写接口 |
| 8 流水的查找 | SRCH-U01、SRCH-U02；SRCH-I04 到 SRCH-I28；SRCH-D01、SRCH-D02 |
| 9 接口服务的收尾 | 没有新的用例；契约原有的两条照旧 |
| 10 前端的纯函数 | WEB-U24 的函数部分、WEB-U26 |
| 11 分类与标签的管理页 | WEB-U01 到 WEB-U09、WEB-U30；WEB-U29 里管理页的那一条 |
| 12 新增、编辑、合并分类的页面 | WEB-U10 到 WEB-U16；WEB-U29 里三个表单页的那几条 |
| 13 记账和编辑流水的分类选项 | WEB-U20 |
| 14 流水页的筛选、合计、空态和翻页 | WEB-U21、WEB-U22、WEB-U23、WEB-U25、WEB-U27、WEB-U28；WEB-U24 的页面部分 |
| 15 端到端用例 | E2E-15、E2E-16、E2E-17 |
| 16 文档同步 | 无 |
| 17 收尾 | 自动化之外：MAN-21 到 MAN-25 的要点写进测试与验收，合并之后由产品负责人在测试环境上核对 |
