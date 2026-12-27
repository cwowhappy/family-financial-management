# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 17 个，共 17 个 |
| 提交的范围 | 分支 `feature/f-003-categories-and-search`，从 `main` 的 `bf66c11` 之后起；2026-12-27 把 `main` 的 `74543b0`（F-001、F-002 文档更正的 PR #25）并了进来（`4160826`） |
| PR | [#26](https://github.com/cwowhappy/family-financial-management/pull/26)（`feat: 实现 F-003 分类标签与流水查找`）：2026-12-28 四项检查通过后用 squash 合并，`main` 上是 `b3db8bc`；合并后 `main` 的全量运行通过（端到端 18 条），见[测试与验收](../testing/README.md)第 1 节 |

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后选定，和 F-001、F-002 相同）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。每个任务的记录写明执行人是实现它的子代理、评审的结果、和计划不一致的地方。

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

这一遍核对在计划评审之前由独立的评审者对着代码做过一次（[计划评审](../plan/评审.md)），开工前又按下面的表复核了一遍。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 12 | `useFormSubmit({ onSubmit, onError })` 返回的 `pending`、`submit` | 一致。Task 12 的新表单直接用它 |
| 2 → 6、7、8 | 集成测试的公共件（请求、解析、断言） | 一致。名字和签名由 Task 2 定下并写进它的报告，后面的任务照报告用；Task 2 还要在现有的 `support/TestRequests` 和新公共件之间二选一（计划评审 P-15） |
| 3 → 4、6、8 | `Category.create`、`change`、`hide`、`unhide`；`CategoryPolicyDomainService` 的九个方法；`CategoryRepository.save`、`findAllForUpdate`、`delete`；`CategoryErrorCode` | 一致。Task 4 用 `findAllForUpdate`，Task 8 只用 `withDescendants` |
| 4 → 6 | `TransactionRepository` 的 `recategorize`、`applyPrincipalAmount`、`clearPrincipalAmount`、`existsByCategory` | 一致 |
| 5 → 7 | `Tag.create`、`rename`；`TagRepository` 的六个方法；`TagErrorCode` | 一致。计划评审 P-10 之后仓储方法的名字照设计 1.3 节 |
| 6 → 11、12、13 | `CategoryService`、`CategoryResponse`（加 `status`、`isPreset`）、`LedgerAccessService.requireManageCategory` | 一致 |
| 7 → 11 | `TagService`、`TagResponse`、`TagListResponse` | 一致 |
| 8 → 14 | `TransactionFilter.of(…)`、`TransactionService.list(userId, ledgerId, filter, page, pageSize)`、`TransactionListResponse`（加 `incomeTotal`、`expenseTotal`） | 一致 |
| 9 → 10 | `services/api/openapi.json` 定稿、`src/lib/api/types.gen.ts` | 一致。Task 10 一开始先跑 `pnpm gen:api` |
| 10 → 11、12、13、14 | `firstParam`、`listParam`、`transferSign`、`buildCategoryTree`、`flattenTree`、`descendantIds`、`indentLabel`、分类图标集 | 一致 |
| 11 → 12 | `features/categories/api.ts`、公共的“动作失败”状态 | 一致。Task 12 往同一个 `api.ts` 加三个方法 |
| 11 ↔ F-002 的账户页 | `AccountManageList`、`ArchivedAccounts` 换成公共的“动作失败”状态 | 一致。行为不变 |
| 6 ↔ F-002 的分类只读列表 | `CategoryQueryService` 并进 `CategoryService`，`CategoryController` 改用它；TXN-I51 到 TXN-I54 沿用 | 一致 |
| 8 ↔ F-002 的流水列表 | 删 `findAllByLedgerId(ledgerId, accountId, page, pageSize)`、`LIST_CONDITIONS`、`selectPage`、`countPage`；`TransactionQueriesTest`、`TransactionServiceTest`、`AccountEndpointsIntegrationTest`、`TransactionEndpointsIntegrationTest` 里的调用一起改 | 一致。后三个类是计划评审 P-01 补上的 |

核对中没有发现签名对不上的地方。

### 整体评审

全部任务完成后，对整条分支做一次评审，结论记在这里。结论填通过、修复后通过或不通过。延后处理的问题同时登记到[测试与验收](../testing/README.md)的遗留问题，并写进 PR 的描述。

| 项目 | 内容 |
|---|---|
| 评审人 | 四路只读的子代理评审，各管一个范围：接口服务的主代码与迁移、接口服务的测试、前端、横切面（提交、持续集成、收尾的文档、公开仓库）。每个评审者拿到一份“之前延后的事项”清单（接口服务 A1 到 A7、前端 W1 到 W15、横切面 X1 到 X7），逐条判断这条分支里就修、延后到哪个 feature，还是接受不改。修复之后由另一个子代理复审接口服务测试的改动 |
| 结论 | 通过。四路的结论都是通过：主代码（轻微 2 条，都是设计层面的观察）、测试（轻微 4 条）、前端（轻微 6 条）、横切面（轻微 5 条），没有严重和重要的问题。轻微 17 条里改了 12 条，接受 2 条，等产品负责人定 2 条，1 条只关乎提交的历史；修复之后复审通过 |
| 修复的问题 | 接口服务的测试（`3a4b802`）：① 名称和关键词“恰好不超上限”的边界原来只有被拒的行，补上分类名称 10 个字、标签名称 20 个字、关键词 200 个字被接受的正向用例（切片测试断言请求走到了应用服务，领域测试断言构造出了对象）；② `postTransaction` 里一处到不了的分支（`owner` 为 `null` 时路径是 `null`，真走到会在 `URI.create` 上抛出原因含混的 `IllegalArgumentException`）删掉；③ 分类和标签的四个 422 参数化用例补上“应用服务没有被调到”的断言；④ SRCH-I21 补上两种情形的收支合计，一处内联的全限定名去掉。前端（`0a03f44`）：⑤ 分类表单导出前叠着的两段注释合成一段；⑥ 提交的公共骨架写明 `onError` 自己抛错时两条路径的去向。文档（`cd6d89e`、`70dcae7`）：⑦ SRCH-I29 的测试名补上编号（原来写着“用例表里没有”，用例表 v0.7 才补上这一条）；⑧ 用例入口第 2 节里分类与标签的条数改成 133（v0.5 加了 CAT-U05a 之后没有跟着改），表头缺的一个竖线补上；⑨ WEB-U26 和 E2E-17 里正数的记法改成和页面的实际渲染一致（用例表升到 v0.9）；⑩ 技术设计 1.7 节的包结构按实际更正（标签的写接口在 `features/categories/api.ts`，清单补上 `use-item-action.ts`、`TransactionTotals.tsx`；升到 v0.6）；⑪ 计划 Task 16 的调整注补全 |
| 搁置的发现及理由 | 接口服务：父分类已隐藏时服务端不拒（和设计 1.2 节一致，前端的选择里没有已隐藏的；要不要补等产品负责人定）；编辑流水的表单打开之后分类被合并，提交会把这一笔写回已隐藏的来源分类（验收 46 允许流水挂着已隐藏的分类，接受）；标签按码点序排、架构规则的口径、包装的 `Boolean`——都等产品负责人定。前端：标签的新增和改名没有客户端的预校验（规则只在接口边缘一份，接受）；筛选栏两个日期都清空又没勾“全部日期”时变回本月（等产品负责人定口径）；图标下拉的中文标签、日期选择器、`"use client"` 的约定写不写进规范——等产品负责人定；W1、W4、W10、W13、W14 留到 F-006。横切面：三个文档的提交缺脚注、一个提交不止做一件事——用 squash 合并，不留在 `main` 上；F-001、F-002 的几处文档和 `docs/technical/README.md` 的版本号——产品负责人确认过的文档，没有动，列进了等确认的清单 |
| 延后处理的问题 | 和[测试与验收](../testing/README.md)第 3 节的遗留问题是同一份清单（20 条）：F-006（第 6、7、9、16、17 条），等产品负责人定的（第 1、2、3、4、8、10、11 的后半、14、15 条），其余接受 |

## 2. 每个任务的执行记录

每个任务一个小节，标题的编号和计划里的一致。写明下面几项，边执行边记。记录多了，每个任务一个文档，在本节登记索引。

### Task 1：收拢四个表单的提交骨架

- **执行人**：实现它的子代理；另一个子代理评审，另一个子代理复审。
- **时间**：2026-12-27。
- **提交**：`fabfd6f` `refactor(web): 收拢四个表单的提交骨架并加上提交中的护栏`；修复轮 `a933dc9` `fix(web): 提交函数同步抛错时也复位提交状态`、`ce0c328` `test(web): 更正 WEB-U19 用例的名字`；补两条轻微 `d107f06` `fix(web): 落位函数自己抛错时也复位提交状态`。
- **测试的命令和结果**：在 `apps/web` 里 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build` 退出码都是 0；`pnpm test` 46 个文件、219 条全部通过（新增 `use-form-submit` 的 4 条、四个表单各 1 条 WEB-U19），输出干净。控制者在最终的提交上独立重跑了这五项，结果一致。
- **评审结果**：修复一轮后通过。第一轮评审的结论是“需要修”：1 条重要（`onSubmit` 在返回 promise 之前同步抛错时，异常冲出 `submit`，标记和 `pending` 都不复位，表单从此卡死），3 条轻微（四条 WEB-U19 的名字写“再按一次回车”、实际是注入提交事件；“等一个宏任务让校验跑完”的写法在四个测试里重复；报告说格式化只动了两个文件、diff 里是四个）。修掉重要那条并加了 WEB-U18 的用例（`a933dc9`），改了用例的名字（`ce0c328`）。复审“全部发现已解决，没有新的严重或重要问题”，另记两条轻微（同步路径里 `onError` 自己抛错时仍会卡死；注释里 `form.requestSubmit()` 这个例子不准），顺手补上（`d107f06`，控制者核过这两处改动，没有再开一轮评审）。记下不改的两条见“遗留的问题”。
- **和计划不一致的地方及原因**：
  1. WEB-U19 的步骤。用例写“提交函数没有返回时再按一次回车”，在自动化的环境里触发不了第二次提交：第一次提交后提交按钮已经禁用，回车的隐式提交是去点默认按钮，被禁用的按钮挡下（HTML 规范就是这么定的，浏览器里也一样；user-event 和 jsdom 照这个行为实现）；就算两次回车落在同一个事件循环里，antd（`@rc-component/form` 1.8.6）也会把重叠的两次校验合并成一次 `onFinish`。所以四条用例的第二次提交改成直接派发 submit 事件——提交函数没有返回时再来一次提交，正是用例要验的命题；红阶段的证据照旧成立（没有护栏时替身被调了两次）。测试用例升到 v0.4。
  2. 计划第 2 节第 8 项和决策 12 都写“回车不经过按钮”，和事实相反：护栏是按钮之外的第二道防线，兜住不经过按钮的提交。说法更正，做法不变；决策记录升到 v0.2，hook 的注释一并改准。
  3. 步骤里“控制者在真实运行的应用里把四个表单各提交一遍”还没有做：留到 Task 15 起端到端的环境时一起核对。
- **遗留的问题**：① 真实应用里的核对留到 Task 15（连按回车只发一次请求；想在浏览器里走到函数上的护栏，要用显式带提交按钮的 `requestSubmit(button)`）；② 四个表单的测试里“等一个宏任务让校验跑完”的写法重复了四遍，后面的分类表单还会用到，等第三个使用方出现时抽成公共的测试辅助（留给整条分支的评审）。

### Task 2：集成测试的公共件

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-27。
- **提交**：`30523bc` `refactor(api): 收拢集成测试里重复的请求和断言辅助方法`（没有修复轮）。
- **产出的接口**（Task 6、7、8 照这个用）：测试支撑里的 `support/IntegrationHttp`，用 `IntegrationHttp.create(port, objectMapper)` 建实例。`token` 为空时不带会话 Cookie；请求方法抛 `IOException`、`InterruptedException`，解析和断言的方法不抛受检异常。

  ```java
  HttpRequest.Builder builder(String path);                       // 自定义请求的起点
  HttpResponse<String> send(HttpRequest request);
  HttpResponse<String> get(String path, String token);
  HttpResponse<String> postJson(String path, String token, Map<String, Object> body);
  HttpResponse<String> putJson(String path, String token, Map<String, Object> body);
  HttpResponse<String> postRaw(String path, String token, String body, Map<String, String> headers);
  HttpResponse<String> putRaw(String path, String token, String body, Map<String, String> headers);
  HttpResponse<String> postNoBody(String path, String token, Map<String, String> headers);
  HttpResponse<String> delete(String path, String token, Map<String, String> headers);
  <T> T read(HttpResponse<String> response, Class<T> type);
  ErrorResponse assertError(HttpResponse<String> response, int status, String code);
  Set<String> bodyKeys(HttpResponse<String> response);
  static String json(Map<String, Object> pairs);
  static String suffix();
  ```

  在集成测试类里，实例放在 `@BeforeEach` 里建（`port`、`objectMapper` 是注入的字段，不能写字段初始化器）；`assertError` 断言状态码、`Content-Type` 是 JSON、`code`、`message` 非空、`details` 非空、`requestId` 等于响应头 `X-Request-Id`。
- **测试的命令和结果**：`./gradlew test --tests '*bookkeeping*'` BUILD SUCCESSFUL；`./gradlew spotlessApply check` 81 个测试类 827 条全部通过。控制者在 `30523bc` 上独立重跑 `./gradlew cleanTest spotlessCheck check`，BUILD SUCCESSFUL，81 个测试类 827 条 0 失败（测试是实际执行的）。四个类的 `@Test` 数（55、59、4、8）和 `@DisplayName` 的清单与改动前逐字一致，控制者用脚本比对过；四个类删 628 行，公共件增 173 行。
- **评审结果**：通过，四条轻微，都没有改代码：① `TestRequests.getWithCookie` 传空 `token` 时原来无条件发 `Cookie: ffm_session=null`，转调后不带 Cookie——现有两处这样调用的用例（会话、用户两个端点类各一处）断言的 401 不变；② 实现者的报告把 `json()` 的调用点数成 19 处，实际 18 处（值只有字符串和 UUID，结论不变）；③ 报告说“同一件事全仓库只有一处实现”言过其实，F-001、F-002 的另外四个测试类还有各自的请求辅助，不在本任务的范围，没有动；④ `TransactionEndpointsIntegrationTest.postTransaction` 里 `owner == null` 的分支是既有的死代码，没有调用方，没有动。
- **和计划不一致的地方及原因**：
  1. 公共件的 API 比计划多三个方法：`putRaw`（账户的跨站编辑 ACT-I33a 要带自定义请求头的 PUT，计划的清单只列了 `postRaw`）、`builder(path)` 和 `send(request)`（让 `TestRequests` 整个建在 `IntegrationHttp` 上，用它的 9 个 F-001 测试类不用动，拼 `http://localhost:port` 只有一处）。
  2. 和 `TestRequests` 的关系（计划评审的 P-15）：另建 `IntegrationHttp`，`TestRequests` 留认证专用的部分（三个请求体、带客户端地址的 POST），通用的几个方法改成一行转调，公开的签名一个没变——解析和断言放进“认证请求”的类里名不副实。
- **过程中的返工**：实现者把 `postTransaction` 改成转调时，把请求头里的参数 `idempotencyKey` 写成了每次生成新值的 `idempotencyKey()`，5 条幂等用例失败；对照改动前的代码找到后改回。是转写时的错，不是公共件的问题；评审者复核过改对了。
- **遗留的问题**：无。

### Task 3：分类的聚合、领域服务和仓储的写方法

- **执行人**：实现它的子代理；另一个子代理评审，另一个子代理复审。
- **时间**：2026-12-27。
- **提交**：`10e20c8` `feat(api): 加上分类的修改方法、领域服务和行锁`；修复轮 `e30c280` `fix(api): 挪动分类时连同下级一起检查三级上限`；控制者补两处：`6134898` `fix(api): 写准超过三级时给人看的提示`、`3c71ab6` `docs(api): 写准分类领域服务类注释里的一句`。
- **产出的接口**（Task 4、6、8 照这个用；完整的签名在实现者的报告里）：
  - `Category`：`create(id, ledgerId, type, name, parentId, icon, passiveIncome, principalFlow, createdBy, sortOrder, now)`、`change(parentId, sortOrder, name, icon, passiveIncome, principalFlow, now)`（类型和状态不改，先全部校验再赋值）、`hide(now)`、`unhide(now)`（已是目标状态时不做任何事，`updatedAt` 不变）。名称先去掉首尾空白，按码点数最多 10 个（和 `Account.checkName` 是同一种数法）。
  - `CategoryPolicyDomainService`，九个公开方法。`checkParent(category, newParentId, ledgerCategories)`：**挂成一级时 `newParentId` 传 `null`**（没有父分类可查，也不判深度）；层级检查是“新父分类的层数 + 本分类子树的高度大于 3”就抛 `CAT_DEPTH_EXCEEDED`，所以带着下级挪动、下级会超过三级的也被拦下。`checkMergeTarget` 检查的次序是 不在账本里 → 已隐藏 → 类型 → 自己 → 下级（用例 CAT-U10 的表要求同时犯了“已隐藏”和“类型不一致”时报“已隐藏”）。其余是 `checkName`、`checkNoActiveChildren`、`checkNoChildren`、`checkParentActive`、`withDescendants`、`depthOf`、`nextSortOrder`（在内存里算，没有写派生查询）。
  - `CategoryRepository`：`save`（没保存过的 persist、保存过的 merge，然后 `flush`，唯一约束的违例在这里就抛出来）、`findAllForUpdate(ledgerId, ids)`（悲观写锁，按标识从小到大；空集合不发查询；不自己包事务）、`delete`。Hibernate 7.4 的 `PESSIMISTIC_WRITE` 发到 PostgreSQL 是 `for no key update`，和账户上相同（测试里轮询 `pg_stat_activity` 试出来的）。
  - `CategoryErrorCode` 九个码、`CategoryException(CategoryErrorCode, message)`；`config/DomainConfig` 里装配了 `categoryPolicyDomainService`。
- **测试的命令和结果**：实现者：`./gradlew test --tests '*bookkeeping*'` BUILD SUCCESSFUL，`./gradlew spotlessApply check` 通过。控制者先在并进 `main` 之后的 `4160826` 上重跑 `./gradlew cleanTest spotlessCheck check`，84 个测试类 877 条 0 失败；修复轮之后在 `6134898` 上再跑一次，84 个测试类 881 条 0 失败（比 Task 2 多 3 个类、54 条），`Category` 和 `CategoryPolicyDomainService` 的分支覆盖率都是 100%。之后的 `3c71ab6` 只改了一句注释，编译和 `spotlessCheck` 通过。
- **评审结果**：第一轮“需要修”，修复一轮后复审“全部发现已解决，没有新的严重或重要问题”。
  - 重要的一条：`checkParent` 的层级检查只看新父分类的深度，漏了“被移动的分类自己有下级”的情形——餐饮 → 早餐 → 豆浆，把 早餐 挪到二级的 公交 下面，豆浆 成了第四级，原来会放行。需求第 8 条写的是“改父分类……造成超过三级……都阻止保存”，设计 1.6 节把“最多三级”指给 `checkParent`，这是这条规则的份内事；改成连同下级一起核对（`e30c280`）。
  - 轻微五条：`depthOf`、`isDescendantOf` 对父链成环的数据会死循环（写路径造不出环，加了“访问过的标识”做防御）；`findAllForUpdate` 没有 `DEBUG` 日志（设计第 5 章第 7 条，补上）；`Category.create` 的 `createdBy` 没有判空（补上）；CAT-U04 用例表的措辞和设计矛盾（改用例表）；类注释里“其余的检查只看状态正常的”不准（`3c71ab6` 改准）。
- **和计划不一致的地方及原因**：
  1. 计划的文件清单漏了 `config/DomainConfig.java`：新的领域服务不加 Spring 的注解，要在这里装配成 bean，Task 6 才注入得到。
  2. 计划接口块里 `checkParent` 的注释写“挂上去超过三级”，只看了新父分类的深度；需求第 8 条是“造成超过三级”。实现改成连同下级一起核对；计划的那句注释加了一句更正，设计 2.3 节里 `CAT_DEPTH_EXCEEDED` 的说明写全（技术设计升到 v0.4），用例表升到 v0.5：CAT-U05 的前置条件加上二级的 公交、补两行（挪到它下面拒绝、挪到一级 交通 下面通过），加 CAT-U05a（挂成一级不做深度的判断），CAT-I38 的前置条件原来写错了（新父 交通 是一级，挪过去并不超三级）改成二级的 公交，CAT-U04 的“修改时间每次都更新”改成只在状态变化时更新。共 200 条。
  3. 本记录“开工前的核对”里写“`CategoryPolicyDomainService` 的十个方法”，计划的接口块列的是九个，实现也是九个；已更正。
  4. `CategorySetupServiceTest` 不在计划的文件清单里：它的替身实现了 `CategoryRepository`，接口加方法后必须补上三个方法的实现。
- **过程中的发现**：修复轮先写测试时照出两件事——第一版的修复里挂成一级（`newParentId` 为空）会抛空指针（原来这里是对参数判空），所以 `checkParent` 改成“为空就是挂成一级”；环防御的测试没有单独的红阶段（没有保护时是死循环，拿不到干净的红证据），测试和保护同一步落地。
- **遗留的问题**：`delete` 和它的游离分支没有单元或数据层的测试，Task 6 的删除流程会覆盖到，到时核对。

### Task 4：交易的批量更新和记账时的分类锁

- **执行人**：实现它的子代理；另一个子代理评审，另一个子代理复审。
- **时间**：2026-12-27。
- **提交**：`d20f5c0` `feat(api): 加上交易的批量更新并在记账时锁住分类的行`；修复轮 `49bbadf` `test(api): 断言领域的检查在两把锁之后`、`47f6ca4` `docs(api): 写明批量更新在写侧的约定`。
- **产出的接口**（Task 6 照这个用）：`TransactionRepository` 加了四个方法——`recategorize(ledgerId, fromCategoryId, toCategoryId)`（含已删除未清除的，返回改了几笔）、`applyPrincipalAmount(ledgerId, categoryId)`、`clearPrincipalAmount(ledgerId, categoryId)`、`existsByCategory(ledgerId, categoryId)`。三条批量更新可以在外层事务里调用（加入），也可以单独调（自己一个事务）；它们绕过持久化上下文——所在的事务里既不要把 `Transaction` 的聚合当成最新的来读，也不要先改交易的聚合再调它们（接口的注释里写明了；按设计，合并和重算只经批量更新碰交易的行，所以没有加 `flushAutomatically`）。`TransactionService.record`、`update` 的签名不变，取分类一律走 `categories.findAllForUpdate`，在锁账户之后、改任何一行之前；转账不调。JPQL 的参数名是 `fromCategoryId`、`toCategoryId`（`from` 是 JPQL 的保留字，计划示例里的 `:from` 没有采用）。JPQL 里把一列置成 `null`（`set t.principalAmount = null`）翻译成 SQL 的 `set principal_amount=null`，没有绑定参数（样本在实现者的报告里）。
- **测试的命令和结果**：实现者：`./gradlew test --tests '*bookkeeping*'` BUILD SUCCESSFUL（431 条），`./gradlew spotlessApply check` 通过（886 条）。控制者在 `d20f5c0` 上和修复轮之后的 `47f6ca4` 上各独立重跑一次 `./gradlew cleanTest spotlessCheck check`，都是 85 个测试类 886 条 0 失败，输出里没有告警。
- **评审结果**：第一轮“需要修”，修复一轮后复审“全部发现已解决，没有新的严重或重要问题”。
  - 重要的一条：两条次序用例的 `InOrder` 只排了替身（账户 → 分类 → 保存），“领域的检查在两把锁之后”靠推理而不是断言——把检查和保存两行对调，用例照样通过。修法是用 Mockito 的 `spy` 包住真实的 `TransactionPolicyDomainService`，`InOrder` 扩成四步（锁账户 → 锁分类 → 领域的检查 → 保存）；取证的证据是临时对调两行后两条用例都被拦下（`49bbadf`）。
  - 轻微两条：仓储接口上“绕过持久化上下文”的约定只写了读侧，补上写侧（`47f6ca4`）；CAT-D06 没有断言 apply 之前本金金额是空，补上（`49bbadf`）。
- **和计划不一致的地方及原因**：
  1. 编辑流水时只要这一笔有分类就锁它，改没改都锁（计划写的是“编辑时只锁改动过的分类”）。原因：编辑时 `transaction.change(…)` 的本金往来标记取自读出来的分类快照，不锁的话，和“改分类的本金往来标记后批量重算”交错时，编辑会带着旧的标记保存，把批量更新刚算好的 `principal_amount` 又写回旧值。锁了不改变 F-002 的规则：能不能用的检查仍然只针对改动过的引用。
  2. JPQL 的参数名没有用计划示例里的 `:from`、`:to`（理由见上）。
  3. 计划只写了“用 `InOrder` 断言这次序”；领域服务是真实例，`InOrder` 排不了，要用 `spy` 包住——后面的任务再要求对真实例断言调用次序时照这个写法。
  4. CAT-D07 的测试补了“名下没有交易的分类是假”的另一半（用例表只写了“真”的一半），用例表没有加行。
- **遗留的问题**：无。

### Task 5：标签的表、聚合和仓储

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`6346651` `feat(api): 新增标签的表、聚合和仓储`（没有修复轮）；控制者补两处：`909eb2c` `test(api): 让标签改名失败的断言能区分次序`、`7881e26` `docs(api): 写清标签按名称查询要先去空白`。
- **产出的接口**（Task 7 照这个用）：
  - 迁移 `V0012__create_tags.sql`：`tags` 表六列（`id`、`ledger_id`、`name varchar(20)`、`created_by` 可空、`created_at`、`updated_at`），唯一约束 `ux_tags_ledger_id_name (ledger_id, name)`、索引 `ix_tags_created_by`，外键到 `ledgers`、`users`；没有状态、没有逻辑删除（决策 10，删除是物理删除）。业务表十三张，表结构测试的清单和两个 CSV 已同步。
  - `Tag.create(id, ledgerId, name, createdBy, now)`（名称去掉首尾空白后 1 到 20 个字，按码点数；`createdBy` 判空）、`rename(name, now)`（先校验再赋值）、`getCreatedBy()` 返回 `Optional<UUID>`。
  - `TagRepository` 六个方法：`save`（persist 或 merge 之后 `flush`）、`findByLedgerId`（按名称排，Java 字符串的自然序，名称相同按标识兜底）、`findByLedgerIdAndId`、`findByLedgerIdAndName`（**不替调用方去首尾空白**，应用服务查重名前自己先去）、`countByLedgerId`、`delete`（物理删除）。
  - `TagErrorCode`：`TAG_NAME_DUPLICATE`、`TAG_LIMIT_EXCEEDED`（枚举的构造参数是错误码本身，给人看的说明只在注释里）；`TagException(TagErrorCode, message)`。
- **测试的命令和结果**：实现者：`./gradlew test --tests '*bookkeeping*'` BUILD SUCCESSFUL（439 条），`./gradlew spotlessApply check` 通过（87 个测试类 894 条，`Tag` 的分支覆盖率 100%）。控制者在 `6346651` 上独立重跑 `./gradlew cleanTest spotlessCheck check`，87 个测试类 894 条 0 失败，输出里没有告警。之后的两个打磨提交只跑了 `TagTest`（5 条）、编译和 `spotlessCheck`，没有再跑全量。
- **评审结果**：通过，五条轻微：① TAG-U03 里失败的那次改名和上一次成功改名用同一个时刻，“修改时间不变”的断言测不出次序（已改，`909eb2c`）；② 实现者报告里“给 Task 7 用的接口”把 `TagErrorCode` 的构造参数写成了给人看的说明（报告已更正）；③ `TagException` 注释里的节号写错（已改）；④ `findByLedgerIdAndName` 要不要先去空白没写在任何地方——仓储不替调用方去，带空白的名称会查不到、放过重名（接口注释和 Task 7 的任务说明都写明了，`7881e26`）；⑤ 排序的口径见“遗留的问题”。
- **和计划不一致的地方及原因**：
  1. `TagsMigrationTest` 比计划多一个没有编号的用例（仓储的六个方法在真实表上走一遍）：TAG-D01、D02 是纯 JDBC 插行，不依赖仓储，实现仓储之前就能通过，“先写失败的测试”落不了红；照 `CategoriesMigrationTest` 的先例加的。
  2. `Tag.create` 对 `createdBy` 判空（列本身可空）：和 `Category.create` 一致，自定义标签一定有创建人。
  3. `getCreatedBy` 返回 `Optional<UUID>`（计划的接口块没定类型，照 `Category`）。
- **遗留的问题**：① 标签列表“按名称排”现在是 Unicode 码点序（中文不是拼音序），设计没有定排序规则，等产品负责人定要不要改成拼音序（放进下一次的确认清单）；② `TagRepositoryImpl.delete` 里“传进来的已是受管实例”的分支这个任务没有走到，Task 7 的应用服务在同一事务里删受管实例时覆盖。

### Task 6：分类的应用服务和接口

- **执行人**：实现它的子代理；评审按范围拆成两路（主代码加单元和切片测试一路，集成测试一路），各一个子代理；另一个子代理复审。
- **时间**：2026-12-28。
- **提交**：`b845bfd` `feat(api): 加上分类的管理接口`；修复轮 `b308516` `test(api): 更新契约清单并重新导出分类接口的文档`、`14933ee` `test(api): 补上分类列表排序和合并目标的断言`、`3500a5b` `docs(api): 写准分类应用服务的几处注释`；控制者补一处 `4bfddca` `docs(api): 补上注释里代码标记的括号`。
- **产出的接口**（Task 7 到 14 照这个用）：
  - `CategoryService` 七个方法：`list(userId, ledgerId, includeHidden)`、`create`、`update`、`hide`、`unhide`、`merge`（返回来源，已隐藏）、`delete`；原来的 `CategoryQueryService` 并进来之后删掉了。每个公开方法第一行是权限判定（`list` 是 `requireRead`，其余是 `LedgerAccessService.requireManageCategory`），事务的边界在公开方法上。
  - 编排里两处后来者要知道的：`create` 先用生成的标识和一个临时的排序值（0）构造实例做 `checkParent`、`checkName`、`nextSortOrder`，算出真正的排序再 `change` 落位；`update` 先在一个只用于检查的候选实例上落位新值、过了检查再改锁住的真正实例——锁住的实例和读回来的全账本列表是同一批受管实例，先改再算排序会把自己数进去（单元测试试出来的）。本金往来标记变了才调交易的批量更新。
  - 请求对象里两个标记（`passiveIncome`、`principalFlow`）是包装的 `Boolean`，缺省是假（见下面第 2 条）。控制器七个接口：列表多了 `includeHidden`，六个写接口的 `operationId` 是 `createCategory`、`updateCategory`、`hideCategory`、`unhideCategory`、`mergeCategory`、`deleteCategory`，状态码 201、200、200、200、200、204；`CategoryResponse` 多了 `status`、`isPreset`。
  - `services/api/openapi.json` 已经按这些接口重新导出（Task 10 的 `pnpm gen:api` 可以用），契约测试的端点清单是 29 个。
- **测试的命令和结果**：实现者：`./gradlew test --tests '*bookkeeping*'` BUILD SUCCESSFUL（563 条），修复轮之后 `./gradlew spotlessApply check` 全绿（1018 条）。控制者独立重跑 `./gradlew cleanTest spotlessCheck check` 三次：`b845bfd` 上 90 个测试类 1018 条、只红契约测试 API-C01 一条（导出文件过期）；`3500a5b` 上全绿；`4bfddca` 上（只改了一处注释）全绿，都是 90 个测试类 1018 条 0 失败，覆盖率门槛通过，输出里没有告警。
- **评审结果**：主代码那一路“通过”（三条轻微：注释的措辞、类注释把没钉住的次序说成钉住了、一处可选的断言）；集成测试那一路“需要修”：两条重要——CAT-I04、I05 用例明写的“同一类型里按排序值”只断言了首尾元素的类型；CAT-I87 的前置把目标自己藏起来了，按检查的次序报的是“已隐藏”，“目标不能是下级”这条规则在接口层够不到——五条轻微。修复一轮之后复审：重要的两条、契约导出和其余轻微都已解决，剩一处注释里代码标记少了括号（实现者的报告说补了，其实没有），控制者补上（`4bfddca`）。实现者单列的三处用例出入和两处设计判断（包装 `Boolean`、`update` 的锁集合、合并的目标取不到时传 `null`）两路评审都独立核实成立。
- **和计划不一致的地方及原因**：
  1. **OpenAPI 的导出和契约清单提前到这个任务做**（计划留到 Task 9）：契约测试 API-C01 比的是导出文件和接口服务现生成的文档是否一致，接口一变、文件没变，全量检查就是红的；照原计划 Task 6 到 Task 8 都过不了自己的验证。改成每个接口任务收尾时各自重新导出、把自己新增的端点加进清单（Task 7 加标签的四个，Task 8 重新导出流水列表的参数和响应字段），Task 9 只做最后的核对。
  2. 请求对象里两个标记用包装的 `Boolean` 加缺省假的方法（计划写基本类型）：这个版本（Spring Boot 4.1.4、Jackson 3.1.9）反序列化默认开着 `FAIL_ON_NULL_FOR_PRIMITIVES`，请求体缺了基本类型的字段直接 400，到不了缺省值；评审者反汇编核过。集成测试第一批全红就是撞在这上面。
  3. `update` 的锁集合是“请求里带了父分类、且和本分类不同就一起锁”（计划写“换了父分类时加上新的父分类”）：锁之前不读就没有办法知道换没换，多锁一行不改变语义。
  4. 用例表升到 v0.6（条数不变）：CAT-I87 的前置改成三级链、隐藏中间那级、目标保持正常；CAT-I101 改用两个自定义分类（预置的先被 `CAT_PRESET` 拦下，到不了交易的检查）；CAT-I64、CAT-I93 去掉默认值接口并不存在的 `type` 参数；CAT-I06 的前置按实际的测试写准（52 项）。
  5. CAT-I87 的前置状态（已隐藏的 早餐 名下还有正常的 豆浆）走接口造不出来（会被 CAT-I60 拦），测试里用聚合加仓储直接落库。
- **过程中的发现**：单元测试抓到 `update` 的一个真实缺陷（上面“产出的接口”里说的先改后算排序）；并发用例 CAT-I50、I50a 都在 `pg_stat_activity` 里观察到了等锁的会话（`wait_event = 'transactionid'`，语句带 `for no key update`）。
- **遗留的问题**：“请求对象里可选的布尔用包装类型”这条要写进 `CLAUDE.md` 或代码规范，放进下一次给产品负责人的确认清单。

### Task 7：标签的应用服务和接口

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`d1fc019` `feat(api): 加上标签的管理接口`、`e5df49d` `test(api): 更新契约清单并重新导出标签接口的文档`（没有修复轮）；控制者补一处 `9fd84be` `test(api): 补齐标签用例的几处断言`。
- **产出的接口**（Task 11、12 照这个用）：
  - `TagService` 四个方法：`list(userId, ledgerId)`、`create`、`rename`、`delete`；`list` 是 `requireRead` 加只读事务，其余第一行 `requireManageCategory`。查重名收在一个私有方法里（新增传 `null`、改名传自己的标识），查重名之前应用服务自己先去掉名称的首尾空白；重名在查上限之前拦；保存时唯一约束被违反翻成 `TAG_NAME_DUPLICATE`；上限是 `countByLedgerId >= 50`。
  - 控制器四个接口：`GET`/`POST /api/v1/ledgers/{ledgerId}/tags`、`PUT`/`DELETE …/tags/{tagId}`，`operationId` 是 `listTags`、`createTag`、`updateTag`、`deleteTag`，状态码 200、201、200、204。`TagResponse(id, name, createdAt, updatedAt)`、`TagListResponse(items)`。
  - `services/api/openapi.json` 已导出（纯新增 188 行），契约测试的端点清单是 33 个。
- **测试的命令和结果**：实现者：`./gradlew spotlessApply check` 全绿（1052 条）。控制者在 `e5df49d` 上和打磨之后的 `9fd84be` 上各独立重跑一次 `./gradlew cleanTest spotlessCheck check`，都是 93 个测试类 1052 条 0 失败，覆盖率门槛通过，输出里没有告警。
- **评审结果**：通过，四条轻微，都由控制者改了（`9fd84be`）：① TAG-I11 只比了流水的条数和标识，改成逐项比较全部内容；② TAG-I03 只核对了四个响应里两个的正文键；③ TAG-I04 只断言了第一个响应的四个字段；④ 两个切片测试里参数化用例显示名用的参数序号错位（Task 6 的模板带过来的，四个注解一起改）。实现者单列的两处执行口径评审者都认可：TAG-I02 的 PUT、DELETE 用随机标识（必须先改密码的账号在过滤链就被拦下，也造不出标签）；TAG-I06 的表驱动对 POST、PUT 各跑一遍。
- **和计划不一致的地方及原因**：
  1. OpenAPI 的导出和契约清单在这个任务收尾时做（同 Task 6 的调整）。
  2. CAT-I110、CAT-I111 里标签的三个写接口接在 Task 6 的跨站用例后面（`crossSiteWrites` 扩到九个写接口），没有另写。
- **遗留的问题**：TAG-I11 里“合计不变”的那一半要等 Task 8 给流水列表加上合计字段之后补上（测试的注释里写明了）。（已在 Task 8 的修复轮补上。）

### Task 8：流水的查找

- **执行人**：实现它的子代理（一轮修复）；两个子代理分范围评审（主代码和数据层；单元、切片和集成测试）；另一个子代理复审修复轮。
- **时间**：2026-12-28。
- **提交**：`096eb6e` `feat(api): 加上流水列表的筛选条件和收支合计`、`3847a3f` `test(api): 重新导出流水列表接口的文档`；修复轮 `acf9d1d` `test(api): 把接口层的领域依赖改成放行名单`、`8efab2b` `test(api): 补齐查找和标签用例的几处断言`；控制者补一处 `1154c14` `test(api): 写准展开分类用例里的两处计数`。
- **产出的接口**（Task 10、11 照这个用）：
  - `GET /api/v1/ledgers/{ledgerId}/transactions` 多了查询参数：`accountId`、`categoryId`、`type`（`INCOME`、`EXPENSE`、`TRANSFER`）都可以重复，`keyword`（最长 200 个字，只含空白等于没传，`%`、`_`、`\` 当普通字符，匹配备注、分类名称、转出和转入账户的名称，不分大小写），`dateFrom`、`dateTo`（`YYYY-MM-DD`），`amountMin`、`amountMax`（原币金额），`principal`；只传一个 `accountId` 的调用照旧可用（决策 08）。多个条件是“并且”。
  - 响应在 `total` 之后多了 `incomeTotal`、`expenseTotal`：字符串，两位小数，按全部符合的结果算（不是当前页），转账不计，没有时是 `"0.00"`。
  - 区间颠倒是 422 `VALIDATION_FAILED`，明细恰好一项，`code` 是 `RANGE`，`field` 是 `dateTo` 或 `amountMax`；参数的值不合法（枚举、标识、日期、金额）是 422 `VALIDATION_FAILED`、`INVALID_FORMAT`，`field` 是参数名；关键词超过 200 个字是 `SIZE`。
  - 领域和仓储：`TransactionFilter`（`of(...)` 做规范化：空集合和空值都当成不筛，关键词去首尾空白、转小写、转义后包上 `%`，只含空白是 `null`）、`TransactionSearchPage(items, total, incomeTotal, expenseTotal)`、`TransactionRepository.search(ledgerId, filter, page, pageSize)`（Criteria 拼条件，一页、总数和合计三条查询共用同一组条件，为空的项不进 SQL；页码从 0 起）。`TransactionService.list(userId, ledgerId, filter, page, pageSize)` 第一行 `requireRead`，校验两个区间，在账本的分类列表上调 `CategoryPolicyDomainService.withDescendants` 展开分类后再查。`findAllByLedgerId`、`JpaTransactions` 的 `LIST_CONDITIONS`、`selectPage`、`countPage` 删掉。
  - `services/api/openapi.json` 已重新导出（只有 `listTransactions` 的参数和响应的两个字段）；契约清单还是 33 个端点。
- **测试的命令和结果**：实现者：`./gradlew spotlessApply check` 全绿（修复轮之后 1096 条）。控制者独立重跑 `./gradlew cleanTest spotlessCheck check`：`3847a3f` 上 96 个测试类 1094 条 0 失败；`8efab2b` 和 `1154c14` 上都是 96 个类 1096 条 0 失败，覆盖率门槛通过。
- **评审结果**：
  - 主代码和数据层：实现不用改。一条重要是报告里的证据：全部条件的 SQL 样本是探针拆开写的，把关键词的四个来源写成了四条“并且”，代码是拼成一个“或者”组，修复轮改成对真实的 `search` 方法取样。轻微两条：SRCH-D02 的样本（10.005 对 10.01）靠实现里“不舍入”的细节才分辨得出两个列，样本改成 10.20 对 10.01；架构规则的 javadoc 里有一句自拟的口径，随规则一起重写。
  - 单元、切片和集成测试：通过。SRCH-I04 到 I28 逐行对上，断言精确到值、次序和合计的字符串。轻微两条（展开分类那条的捕获器没断 `accountIds`；没选分类时仓储收到空集没在单元层钉住）和到期的 TAG-I11 合计断言，修复轮都补了。
  - 复审：五件事都解决了；报告里残留的三处旧说法由控制者改过，测试注释里两处计数由控制者改（`1154c14`）。
- **和计划不一致的地方及原因**：
  1. **架构规则的口径（暂定，等用户确认）**。计划让控制器调用 `TransactionFilter.of(...)`、查询参数 `type` 用领域的枚举，这和 ArchUnit 的规则“接口层不碰领域模型”（接口层不依赖任何领域类，只豁免 shared 的异常）冲突；计划评审和任务说明里都漏对了（说明里还写了“接口层可以依赖领域层”）。实现者先把规则放宽成“放行全部领域的 record 和枚举”，修复轮按控制者的意见改成放行范围最小的形态：领域的枚举放行，值对象只放行一张写死的名单 `API_VISIBLE_VALUE_OBJECTS`（现在只有 `TransactionFilter`），实体、仓储接口、领域服务、领域异常和名单之外的 record（包括包着实体的 `TransactionPage`、`TransactionSearchPage`）照旧拦；`ArchitectureRulesTest` 加了两条边界测试。已经问过用户（三个选项），还没有答复，先按这个形态继续。连带要定的一处：《代码规范》3.5 第 5 条写的是“用例的入参是 `XxxRequest`”，而 `list` 的入参是 `TransactionFilter`；3.6 第 2 条没有说值对象和枚举算不算。规范不动，放进文档同步任务的提案。
  2. `TransactionEndpointsIntegrationTest` 没有改：只传一个 `accountId=` 的调用照旧可用，TXN-I05 到 I09 的断言不变。
  3. `TransactionService` 多了一个依赖 `CategoryPolicyDomainService`（展开分类用）。
  4. 用例表升到 v0.7（201 条）：补 SRCH-I29（关键词超过 200 个字的切片用例，设计 2.3 节写了上限、用例表里原来没有）；SRCH-D02 的样本改成 10.20 对 10.01。
- **执行中核实的事实**（文档同步时用）：
  - 合计的 `sum(case when … then base_amount else 0 end)` 里，`else` 是整数时 PostgreSQL 求出来的标度是 0（输出 `"0"`）；`else` 写成 0.00 才是 `"0.00"`。仓储里两种都做了（字面量 0.00，结果再归一成两位）。
  - `List<UUID>`、`List<枚举>` 这类查询参数的值不合法时，走的也是 `MethodArgumentTypeMismatchException`，现有的处理器接得住。
  - 查询参数绑 `LocalDate` 要显式写 `@DateTimeFormat(iso = DATE)`，仓库里原来没有先例。
  - Criteria 里枚举的 `in` 绑的是字符串；跨表的名称匹配用相关子查询 `exists`（交易的实体和账户、分类之间没有关联映射）；`lower` 加 `like` 带转义字符生成的是 `like ? escape '\'`。
- **遗留的问题**：
  - 架构规则的口径等用户定（上面第 1 条）。
  - 标签列表按名称的排序是 Unicode 码点序，不是拼音序（Task 5 起挂着），等用户定。

### Task 9：接口服务的收尾核对

- **执行人**：实现它的子代理。这个任务只做核对、没有改动，所以没有另派评审；第三件核对里的全量检查控制者在前一个提交 `1154c14` 上独立重跑过（接口服务的代码没有变），第二件核对里对 `main` 的差异控制者用脚本独立比对了一遍。
- **时间**：2026-12-28。
- **提交**：没有。核对下来没有要改的，接口服务的最后一个提交还是 Task 8 的。
- **核对的结果**：
  1. 导出的文档没有漂移：`./gradlew exportOpenApi` 之后 `services/api/openapi.json` 没有变化（文件被重写，内容和提交的逐字节一致）。
  2. 33 个端点对着设计第 2 章逐个核过，全部一致：`operationId`；请求对象的约束（分类的名称最长 10、标签最长 20、必填项；可选的布尔不在必填里）；响应的必填字段（`CategoryResponse` 含 `status`、`isPreset`，`TransactionListResponse` 含两个合计）；`listCategories` 的 `includeHidden`；`listTransactions` 的查询参数（三个可重复的数组、关键词最长 200、日期是 `date`、两个金额、本金往来、翻页照旧）；状态码（新增 201、删除 204、其余 200）。对 `main` 的差异只有 F-003 的：新增 10 个操作，2 个操作变了（分类列表、流水列表），新增 7 个 schema，2 个 schema 变了（`CategoryResponse`、`TransactionListResponse`），F-001、F-002 已有的接口一个都没变。
  3. 全量检查 `./gradlew cleanTest spotlessCheck check jacocoTestReport` 通过：96 个测试类 1096 条 0 失败；领域层有分支的类 19 个都不低于 90%，最低的是 `Transaction`（92.86%，Task 8 之前就这样），F-003 新加的四个类都是 100%；输出里只有 JVM 的 CDS 提示和 Gradle 的弃用提示，都不是这个分支引入的。
- **备案的两条观察**（不是这个 feature 引入的，这次不动）：接口文档里所有接口都只声明成功响应，不声明错误响应（F-001 起的口径，错误码在设计 2.4 节的表里）；流水列表的 `page` 没有上限（F-002 起）。
- **和计划不一致的地方及原因**：这个任务从“导出 OpenAPI、往契约清单加 10 个端点”改成了收尾核对，导出和加清单提前到 Task 6 到 8 各自收尾时做了（见计划里的调整）。
- **留给后面 feature 的事**：“接口文档不声明错误响应”和 F-002 遗留表里“响应的媒体类型都是 `*/*`”是同一类，到时一起评估要不要补。

### Task 10：前端的纯函数

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`e704c0d` `feat(web): 加上读地址栏参数、转账正负和分类树的公共函数`；控制者补一处 `21eb49c` `fix(web): 宠物图标换成心形并补上两处注释`。
- **产出的接口**（Task 11 到 14 照这个用）：
  - `apps/web/src/lib/query-params.ts`：`Param`、`firstParam`（取第一个）、`listParam`（可重复的全收）。读地址栏的读法只在这一处。
  - `apps/web/src/features/transactions/transfer-direction.ts`：`AmountSign`（`positive`、`negative`、`neutral`）、`transferSign(transaction, selectedAccountIds)`。
  - `apps/web/src/features/categories/category-tree.ts`：`CategoryTypeValue`、`CategoryNode`、`buildCategoryTree`、`flattenTree`、`descendantIds`、`indentLabel`；同目录的 `test-fixtures.ts`。
  - `apps/web/src/features/categories/category-icons.tsx`：`CATEGORY_ICONS`（16 个键：`food`、`coffee`、`car`、`home`、`shopping`、`entertainment`、`medical`、`education`、`travel`、`gift`、`pet`、`baby`、`phone`、`salary`、`investment`、`other`）、`CategoryIconKey`、`categoryIcon(key)`；只能从客户端组件里引。
  - `apps/web/src/lib/api/types.gen.ts` 重新生成（接口服务在 Task 6 到 8 的变化）；`features/transactions/test-fixtures.ts` 的两个工厂补上了新增的必填字段（合计的缺省值是 `"0.00"`）。
  - 行为变化：记一笔、转账两页里重复出现的查询参数取第一个（决策 14，F-002 遗留第 7 条）；流水列表页读 `page` 和 `accountId` 的行为不变。
- **测试的命令和结果**：实现者：`format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check` 七项退出码都是 0，49 个文件 247 条。控制者在 `e704c0d` 和 `21eb49c` 上各独立重跑一遍（`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`），退出码都是 0，247 条全过。
- **评审结果**：通过，没有必须修的。四条轻微，前三条由控制者改了（`21eb49c`）：① 宠物的图标用了 GitHub 的标志（第三方品牌，和语义无关），库里也没有猫狗的图形，换成心形 `HeartOutlined`；② 文件头没有记下放弃的 `drink`、`transport` 两个键，补上原因；③ `listParam` 对空串的行为只写在报告里，补进注释。第四条不改：`buildCategoryTree` 遇到环状的父子引用会丢节点，超出任务的要求，数据源头有三级上限和下级检查防环。
- **和计划不一致的地方及原因**：
  1. 图标键：任务说明建议的 17 个键里去掉 `drink`、`transport`（图标库 6.3.4 里没有饮品、公共交通的图形，两个键共用一个图形在选择器里像缺陷），加上用例 WEB-U01 用到的 `coffee`，一共 16 个；控制者和评审者各自对着库核过。
  2. `features/transactions/test-fixtures.ts` 的两个工厂补字段：重新生成类型之后 `aCategory` 缺 `status`、`isPreset`，`aTransactionListResponse` 缺两个合计，类型检查过不了；实现者中途请示，控制者同意补上，现有用例没有因此变。
  3. 流水列表页原来内联的一处读法（`accountIdFilter`）也换成 `firstParam`，行为不变。
- **遗留的问题**：无。

### Task 11：分类与标签的管理页

- **执行人**：实现它的子代理；另一个子代理评审；控制者在真实运行的应用里核对了这一页。
- **时间**：2026-12-28。
- **提交**：`76c124f` `refactor(web): 收拢列表上动作失败的状态`、`fee6025` `feat(web): 加上分类与标签的管理页`；控制者补两处：`92dbe8a` `test(web): 清掉表单提交钩子测试里没用到的参数`、`f4f4aba` `fix(web): 改输入时撤掉新增标签的失败提示，补上管理页的几处断言`。
- **产出的接口**（Task 12 照这个用）：
  - 路由 `/settings/categories`：服务端取数（`requireUser`、`currentLedgerId`，并行取带 `?includeHidden=true` 的分类和标签），交给客户端组件。页头“新增分类”和每一项的“编辑”“合并”指向 `/settings/categories/new`、`/settings/categories/{id}/edit`、`/settings/categories/{id}/merge`（Task 12 实现）。
  - `features/categories/api.ts` 八个函数：`listCategories(ledgerId, { includeHidden })`、`hideCategory`、`unhideCategory`、`deleteCategory`、`listTags`、`createTag`、`renameTag`、`deleteTag`（给客户端组件用；服务端取数照旧走 `serverRequest`）。
  - 组件：`features/categories/components/CategoryManageList.tsx`（收入组在前、支出组在后，下级缩进，预置的标“预置”，状态正常的每一项有“编辑”“合并”“隐藏”，自定义的还有“删除”）、`HiddenCategories.tsx`（折叠的“已隐藏（N）”，每一项有“取消隐藏”“编辑”“合并”；没有已隐藏的时不显示）、`features/tags/components/TagManager.tsx`（标签列表、就地改名、删除、新增、“N / 50”）。`features/tags/test-fixtures.ts` 新建；分类的夹具用 Task 10 建的。
  - `lib/use-item-action.ts`：`useItemAction()` 返回 `pendingId`、`actionError`、`run(id, action)`，成功后 `router.refresh()`、失败时把接口的说明显示在这一项旁边；账户的两个列表也换成它，行为不变。确认框（`Popconfirm`）在调用方。
  - 导航多一项“分类与标签”。
- **测试的命令和结果**：实现者：52 个文件 261 条，七项退出码都是 0。控制者独立重跑（`fee6025` 和 `f4f4aba` 上）：`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check` 退出码都是 0，261 条全过。
- **在真实应用里核对**（本地的数据库、接口服务和前端开发服务器，在浏览器里实际操作）：导航里“账户”后面有“分类与标签”；页面的布局看过截图（组标题、“预置”标记、每一项的动作）。标签：新增成功后列表和“N / 50”刷新、输入框清空；重名时接口的说明显示在输入框旁边；改名是就地改，保存后列表更新；删除先弹确认，确认后才删。分类：隐藏“宠物”要先确认，成功后它进入“已隐藏（1）”一栏（带“取消隐藏”“编辑”“合并”），取消隐藏后回到正常列表。接口日志里对应的请求都在。发现一处：新增失败后的说明会一直留到下一次点“新增”，已改成输入框一有改动就撤掉（`f4f4aba`）。
- **评审结果**：通过，没有必须修的。四条轻微由控制者改了（`f4f4aba`）：hook 的注释把“先确认”写成了骨架的一部分，改成写明确认框在调用方；合并入口的地址没有断言；页面取数没有断言次数；WEB-U05 没断言输入框清空。实现者对 WEB-U01“咖啡还有删除”的读法（自定义的都有“删除”，带下级的也有，点了服务端会以 `CAT_HAS_CHILDREN` 拒绝）评审者认为符合设计 4.2 节。
- **和计划不一致的地方及原因**：
  1. 公共的“动作失败”状态做成了 hook `useItemAction`（放在 `src/lib/`），不是组件；任务原文把形态留给实现者定。
  2. `pnpm lint` 的 3 条警告是 Task 1 的测试文件里没用到的参数，控制者顺手清掉（`92dbe8a`），现在 lint 没有警告。
- **遗留的问题**：无。

### Task 12：新增、编辑、合并分类的页面

- **执行人**：实现它的子代理（一轮修复）；另一个子代理评审；控制者在真实运行的应用里把三条流程各走了一遍。
- **时间**：2026-12-28。
- **提交**：`3c9ab4a` `feat(web): 加上新增、编辑、合并分类的页面`；修复轮 `45d08af` `fix(web): 编辑父分类已隐藏的下级时显示父分类的名称，补上表单的断言`。
- **产出的接口**：
  - 三个路由，各自 `requireUser`：`/settings/categories/new`（取 `GET /categories`，读地址栏的 `?type=` 预选类型，默认支出）、`/settings/categories/[categoryId]/edit` 和 `/merge`（取 `?includeHidden=true`，从列表里找路径里的标识；找不到时抛错交给错误边界，没有引入 `notFound()`）。
  - `features/categories/api.ts` 加了 `createCategory`、`updateCategory`、`mergeCategory`。
  - `features/categories/components/CategoryForm.tsx`（新增、编辑两种模式）和 `MergeForm.tsx`。表单的要点：类型编辑时不能改，提交的正文里没有 `type`；名称必填、最多 10 个字、去首尾空白再提交；父分类的选项是同类型、状态正常、不是自己和自己的下级、没到第三级的分类，一级在前、下级缩进，“无”表示一级；当前值的父分类已隐藏时（先隐藏下级、再隐藏父分类之后编辑这个下级）作为选项注明“（已隐藏）”留在选择框里，提交时原样；图标选填，不选或清掉时正文里没有 `icon`；被动收入只有收入分类显示，支出分类提交 `passiveIncome: false`；错误落位：重名落名称，和父分类有关的四个错误码落父分类，其余落表单上方；成功回管理页。
- **测试的命令和结果**：实现者：57 个文件 283 条（修复轮之后 286 条），全链退出码都是 0。控制者独立重跑：`3c9ab4a` 上 283 条、`45d08af` 上 286 条，六项退出码都是 0。
- **在真实应用里核对**：新增下级分类“早茶”（挂在餐饮下、选了 coffee 图标），保存后回到管理页，缩进和图标都对；打开它的编辑页不改任何字段直接保存成功；合并页的提示和目标选项（只列同类型、状态正常、不是来源和它的下级的分类）对，确认后来源变为已隐藏；先隐藏“夜宵”再隐藏它的父分类“娱乐”，打开“夜宵”的编辑页，父分类的选择框显示“娱乐（已隐藏）”（修复之后），不改字段直接保存成功。接口日志里对应的新增、修改、合并请求都在。
- **评审结果**：通过，没有必须修的。六条轻微：第一条是上一段那个显示瑕疵（修复之前选择框里显示一串标识），连同三条测试缺口（名称去空白没有测试、编辑时清掉图标没有测试、一条用例的名字比断言多）由实现者在修复轮改了；两段相似的选项构建代码（父分类和合并目标的选项）不收拢，再出现第三处再收到 `category-tree.ts` 旁；设计 4.1 合并页那一格留到文档同步。
- **和计划不一致的地方及原因**：
  1. 设计 4.1 的路由表写合并页取 `GET /categories`，实现照计划和任务说明取 `?includeHidden=true`（已隐藏的分类在管理页也有“合并”入口，来源可以是已隐藏的）。设计那一格是笔误，文档同步时改。
  2. 新增页按设计 4.1 读了 `?type=`，现在没有入口带这个参数。
  3. 两处文案是实现者定的：父分类的“无”（一级）、合并页的按钮“确认合并”。
  4. 名称的输入框没有设 `maxLength`（和账户的表单不同），让“输入 11 个字”的校验用例能触发。
- **遗留的问题**：图标下拉的选项只有图形，读屏软件读到的名字是图标的内部名称（`apple`、`heart` 这类），不是键名或中文名。要不要加中文标签是产品细节，等用户定。

### Task 13：记账和编辑流水的分类选项到三级

- **执行人**：实现它的子代理；另一个子代理评审；控制者在真实运行的应用里把记一笔和编辑两处都走了一遍。
- **时间**：2026-12-28。
- **提交**：`c3fbda4` `feat(web): 显示记账的三级分类选项`。
- **产出的接口**：没有新文件。`features/transactions/components/TransactionFields.tsx` 的 `categoryOptions(categories, type)` 重写：转账照旧没有分类；先只留状态正常的（接口只回正常的，传进来的列表带不带已隐藏的都不影响结果）；用 Task 10 的 `buildCategoryTree` 加 `flattenTree` 排到三级、按深度缩进（每级一个全角空格）；有图标的带图标，键不在图标集里的不带。`TransactionForm.tsx`、`RecordTransactionForm.tsx` 没有改；`withCurrentOption`（F-002 的做法：当前值不可用时补回、注明、提交时原样带回）没有动。
- **测试的命令和结果**：实现者：57 个文件 289 条，六项退出码都是 0。控制者独立重跑（`c3fbda4` 上）：`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check` 退出码都是 0，289 条全过。
- **在真实应用里核对**：记一笔（支出）：分类的下拉里 餐饮、　早餐（带 coffee 图标）、　　豆浆 依次出现，预置的一级分类跟在后面；选 豆浆 记 3.50，保存后接口里这一笔的分类是 豆浆。编辑“早饭”那笔（分类 豆浆）：不改字段直接保存成功。通过接口把 豆浆 隐藏之后再打开它的编辑页：选择框显示“豆浆（已隐藏）”，下拉里是状态正常的分类（已经没有 豆浆）加末尾补回的这一项，不改字段直接保存成功，分类还是 豆浆（接口返回的修改时间前进了）。核对完把 豆浆 取消隐藏。
- **评审结果**：通过，没有必须修的，没有修复轮。四条轻微都不改：图标用例断的是 antd 图标的类名（和分类管理页的测试同一断法；设计 4.2“有图标的显示图标”只有这一处自动断言，保留）；“没有图标的不带”只断了一处（其余由现有用例的文本断言覆盖）；编辑用例的夹具没有放已隐藏的分类（筛选由记一笔的用例对同一个函数负责）；图标和缩进的名称之间没有间距（视觉上的打磨归 F-006）。
- **和计划不一致的地方及原因**：
  1. 多了一条图标用例（WEB-U20 的原文没有图标断言），理由见上。
  2. 排序比原来多了两条保证：同级的 `sortOrder` 相同时按标识、父分类不在列表里时当一级不丢——来自共用的 `buildCategoryTree`，不是这个任务新写的规则。
- **遗留的问题**：无。

### Task 14：流水页的筛选、合计、空态和翻页

- **执行人**：实现它的子代理（一轮修复，两个提交）；两个子代理分范围评审（主代码、测试）；另一个子代理复审修复轮；控制者在真实运行的应用里把流水页走了一遍，改了两处。
- **时间**：2026-12-28。
- **提交**：`09f226a` `feat(web): 加上流水页的筛选、合计和新的空态`；修复轮 `640bb1f` `fix(web): 流水页的筛选栏改成栅格横排，补上几处测试`、`b728b8a` `fix(web): 从流水详情保存后回到带条件的列表`；控制者补 `f01a583` `fix(web): 合计行恢复成客户端组件`、`7704040` `docs(features): 更正 WEB-U28 的字面地址，记下 Task 14 的计划调整`。
- **产出的接口**（Task 15 照这个用）：
  - 地址栏的参数（设计 4.3 节）：`q`、`from`、`to`、`range=all`、`type`（可重复，大写的枚举）、`min`、`max`、`category`（可重复）、`accountId`（可重复）、`principal`（`true`、`false`）、`page`。不带 `from`、`to`、`range` 时默认本月。
  - `features/transactions/search-params.ts`：`readSearch`、`toApiQuery`、`toHref`、`hasUserFilter`，类型 `TransactionSearch`（比计划“产出的接口”一栏多一个 `defaultDates`：页面补的本月翻页时不写进地址、也不算条件，用户在筛选栏里确认过的本月照带、算条件）。
  - 筛选栏的控件和名字：关键词（提示“备注、分类或账户名称”）、复选框“全部日期”、“开始日期”“结束日期”（`YYYY-MM-DD` 的文本框）、“交易类型”“分类”“资金账户”（多选）、“最小金额”“最大金额”、“本金往来”（是、否）、按钮“查询”“重置”。桌面上三行，窄屏自动换行。
  - 合计“收入合计 X”“支出合计 X”，只在有结果时显示。
  - 两种空态：“本月还没有流水”（带“记一笔”“查看全部”）、“没有找到符合条件的结果”（带“清除筛选”）。
  - 列表带了条件或者不在第 1 页时，行链接是 `/transactions/{id}?next=<编码后的列表地址>`；详情页读 `next`，保存、删除成功之后回到它；没有 `next` 或者不是站内地址时回 `/transactions`。
  - 页码越界（有数据时）由服务端重定向到最后一页；`page` 不是正整数按 1。
- **测试的命令和结果**：实现者：`09f226a` 上 61 个文件 339 条，修复轮之后 352 条，六项退出码都是 0。控制者独立重跑：`09f226a` 上 339 条、`b728b8a` 上 352 条、控制者补的两处之后 352 条，六项退出码都是 0。
- **在真实应用里核对**（本地库里造了 64 笔流水，62 笔在本月；账户“旧账户”的开户日在上个月，有两笔上个月的流水）：默认视图是本月（共 62 笔，收入合计 3,500.00、支出合计 4,808.50，两页）；关键词、类型（转账）、金额区间、账户、全部日期、分类（含下级）、本金往来各筛一次，条数和合计都和接口对得上；最小大于最大时提示“最小金额不能大于最大金额”、地址不变；只选储蓄卡时转账显示正数；从账户页“已归档”一栏的“看流水”进来默认本月、显示“没有找到符合条件的结果”，勾上全部日期后是那两笔；翻页只换 `page`；`?page=9` 跳到第 2 页，`?q=午饭&page=5` 跳回 `/transactions?q=午饭`；新注册的用户看到“本月还没有流水”，点“查看全部”是“没有找到符合条件的结果”。发现两处、已改：筛选栏纵向一列时高 837px，要滚过整屏才看得到合计和列表（改成栅格横排，1280 宽下 267px、三行）；从带条件的列表点进详情、不改字段保存后回到的是不带条件的列表（现在回到带条件的列表，核对过）。
- **评审结果**：两路都通过，没有必须修的。十条轻微里修复轮改了七条（`TransactionTotals` 的 `"use client"`、`range=all` 时清掉日期、钉住筛选栏重挂的 `key`、跨年那一刻、两处顺手防御的测试、初始值回填），三条记录在案不改（`from`、`to`、`min`、`max` 不清洗；重定向在三个请求之后；几条 `it` 没带用例编号）。复审：七项都解决了，并指出“去掉合计行的 `"use client"`”会让真实应用的页面报错——控制者在真实应用里也撞上了（有结果的页面 500、没结果的正常，六项检查全绿），已改回（`f01a583`）；`Typography.Text` 这类挂在对象上的组件在服务端组件里取不到，单元测试和构建照不到这条边界，记进了计划第 1 节。
- **和计划不一致的地方及原因**：
  1. `TransactionSearch` 多了 `defaultDates`（理由见上）。
  2. 文件清单漏了流水详情：保存、删除之后要回到带条件的列表（需求第 43 条、E2E-16），行链接带 `next`。
  3. 筛选栏改成栅格横排；日期范围用两个文本框加格式校验，不用 `RangePicker`（`dayjs` 只是 antd 的传递依赖，不引新的依赖）。
  4. `TransactionAmount` 的 `sign` 做成可选，详情页不用改。
  5. F-002 用例表的 WEB-U11（越界页码显示“第 999 页，共 1 页”）由 WEB-U28 的重定向接替；F-002 的用例文档没改，放进给用户的确认清单。
  6. 用例表升到 v0.8：WEB-U28 回到第 1 页的地址不写 `page`。
- **遗留的问题**：
  1. 日期范围是两个手输的文本框，没有日期选择器；要不要加 `dayjs` 换成 antd 的日期控件，留给 F-006 打磨时定。
  2. `from`、`to`、`min`、`max` 不清洗，坏值由接口的 422 挡下、进错误边界（设计允许）。
  3. 带条件时每个行链接都带着编码后的列表地址，比较长；功能和安全上没有问题，可读性一般。

### Task 15：端到端用例

- **执行人**：实现它的子代理；另一个子代理评审；评审指出的一条重要和四条轻微由控制者改（实现者已结束）；实现者在真浏览器里核过 E2E-15 的三步，控制者独立重跑整套端到端两遍。
- **时间**：2026-12-28。
- **提交**：`7196c68` `test(web): 加上分类管理和流水查找的三条端到端用例`；控制者补 `05011f9` `test(web): 端到端里进详情后等导航完成再操作`、`2904bfe` `test(web): 端到端里按金额定位改成精确匹配，补上正数的断言`。
- **产出的接口**：无。新文件 `apps/web/e2e/categories-and-search.spec.ts`：E2E-15（`@smoke`）、E2E-16、E2E-17 在同一个 `describe` 里串行，`beforeAll` 经接口注册一次、建现金 1000 和储蓄卡 200 两个账户，三条各自经页面登录同一个账号。注册预算的注释三处改成 PR 冒烟 8 次（最坏 13）、全量 11 次（最坏 19）；本机一整套 9 次。
- **测试的命令和结果**：实现者：新文件单独跑 4 次全绿；全套 14 条通过、3 条跳过、1 条失败（F-002 的 E2E-12，见下面第 1 条）。控制者独立重跑（修了 E2E-12 之后）：15 条通过、3 条跳过（E2E-05、E2E-09、E2E-10 要整套环境），修评审的那条之前和之后各跑一遍都是；跑完 3000 端口没有残留。故意失败的运行（实现者做的）：`--retries=1` 只跑新文件，库里的用户数前后差 3（这个文件第一次 1 次、整组重试再加 1，加 globalSetup 的共用账号 1 次），和预算的算法一致。
- **评审结果**：需要修，一条重要：E2E-16 从列表点进详情后填金额，拿地址和内容的断言当屏障不是确定性的（Next.js 先改地址、后换页面内容，备注在旧的列表行上也看得见），按“金额”的子串定位仍可能落在筛选栏的两个输入框上。改成精确匹配（E2E-12 和 E2E-16 一起改，`2904bfe`）。四条轻微由控制者顺手改了：正数的断言排除加号、局部变量不再遮蔽同名的辅助函数、“重置”一步注明是用例表之外的、凭证的变量挪进 `describe`；一条只关乎报告（用例表里“−300.00／+300.00”的记法和页面的实际渲染不一致，实现按页面的实际渲染断言）。评审认可 E2E-16 结尾的清理步（三条共用一个账本，不删的话 E2E-17 的合计会把它算进去）。
- **和计划不一致的地方及原因**：
  1. F-002 的 E2E-12 跟着改了（计划的文件清单里只有两个旧文件的文件头注释）：Task 14 给流水页加了筛选栏之后，E2E-12 从列表点进详情就按“金额”的子串定位，落在旧页面上命中“最小金额”“最大金额”两个输入框，严格模式冲突，本机必现；不改的话合并后 `main` 的全量运行会红。空态的文案同步成“本月还没有流水”。
  2. E2E-16 比用例表多两步：中间点一次“重置”（不清掉关键词就成了组合查询），结尾把这一笔删掉（三条共用一个账本）。
  3. 用例表里 E2E-17 的“−300.00／+300.00”是记法，页面实际是带连字符的负数、不带加号的正数；用例按页面的实际渲染断言，用例表不改。
  4. 多选下拉的选项用下拉列表的标识限定（`#types_list` 这类），和 F-002 遗留第 14 条是同一类，F-006 一起改。
- **遗留的问题**：
  1. 贴着 antd 内部结构的选择器又多了十几处（`#字段_list`、`.ant-listy-item`），和 F-002 遗留第 14 条一起留到 F-006。
  2. `pnpm start` 在 `output: standalone` 下的提示仍在（F-002 已记录，F-006）。

### Task 16：文档同步

- **执行人**：文档的同步由一个子代理完成，评审由另一个子代理完成；评审指出的两条轻微由控制者改（实现者已结束）
- **时间**：2026-12-28
- **提交**：`04aa140` `docs: 同步 F-003 涉及的文档`（11 份文档）；控制者的 `3b1fa9d`（评审后的两处）
- **测试的命令和结果**：实现之后和控制者改完之后各跑了 `python3 scripts/check-docs.py`：四项核对通过，退出码都是 0（81 份文档、675 个相对链接、42 个实体、模块表 55 个归属）；评审者也独立跑过一遍，数字一致。只改文档，没有跑构建和测试
- **改了什么**：按技术设计第 6 章已确认的清单。问题与澄清记录新增 Q-42（v0.12，照 Q-41 的体例：7 个产品规则和这份清单的确认）。《通用与设置》（v0.2）：2.3 节和 FS-SET-02 的标签名称改成 1 到 20 字。《数据模型》（v0.6）：第 4 章里标签的里程碑改成 M1 并加一条说明，3.9 节写明分类的行锁，第 5 章登记。《接口契约》（v0.7）：第 3 章补 12 个接口（分类 7 个、标签 4 个、流水列表 1 个），第 5 章登记，2.2 节“乐观锁”那一行改成和数据模型 3.9 节一致。《总体架构》（v0.5）：3.3 节 `bookkeeping` 那一格、3.7 节记一笔的第 6 步。《代码规范》（v0.6）：3.9 节第 9 条（用 Criteria 拼条件、三条查询共用同一组条件）。两个代码库的 README 和 `CLAUDE.md` 的目录与说法。本 feature 的技术设计升到 v0.5（4.1 节合并页的取数补上 `includeHidden=true`），它的评审记录升到 v0.5（补问题 10、11 和 v0.4、v0.5 的来历）
- **评审结果**：通过，一轮。评审者逐句对着代码、迁移和 `openapi.json` 核了新写的每一句事实：12 行的方法、路径、参数（`includeHidden`、`status`、`isPreset`、可重复的 `accountId`、`categoryId`、`type`、两个合计）和权限（`MANAGE_CATEGORY`、写分类和标签不带 `Idempotency-Key`、无权 403 且正文不带数据）；行锁的次序；`V0012` 建的表；`search` 的三条查询共用条件；标签名 20 字（`@Size(max = 20)`；分类仍是最多 10 字，所以 FS-SET-02 里分类那句不改）；合并页的取数；两个 README 的目录树和导出名。Q-42 的 7 条规则和需求规格第 3 章逐字对照没有走样；版本、日期、修订记录三者一致；提交说明合规。清单之外该同步而没有同步的，没有发现。轻微 2 条，控制者都改了：《数据模型》3.9 节列举加锁的操作时漏了“新增”（实现里新增分类也先锁父分类的行）；Q-42 里一处并列写成了逗号
- **和计划不一致的地方及原因**：
  1. 问题与澄清记录和数据模型各多升一个小版本：写计划时是 v0.11 和 v0.5，PR #25 已经升过，实际升到 v0.12 和 v0.6
  2. 技术设计的评审记录连日期一起改成 2026-12-28（计划只点了版本）：照仓库“升一个小版本并记上日期”的约定，实现者在报告里写明了
  3. 任务说明里提到的未跟踪文件 `apps/web/AGENTS.md` 开工时已经不存在（Task 15 之前控制者删了），工作区是干净的
- **清单之外发现、没有改的**（都等产品负责人定）：
  - 《代码规范》3.5 第 5 条（“用例的入参是 `XxxRequest`……领域对象不出 `application` 层”）和 3.6 第 2 条（“Controller 只接收和返回 DTO”），和 `TransactionController` 在接口边缘构造领域的值对象 `TransactionFilter` 传给应用服务的做法对不上。Task 8 时已经发现，和架构规则 `apiDoesNotTouchTheDomainModel` 的口径是同一件事
  - `services/api/README.md` “功能范围”表里模块 13 的服务端职责写的是“账本设置、分类管理、意见反馈”，漏了标签（清单只点了“代码结构”的目录树）

### Task 17：收尾

- **执行人**：全量检查、真实运行的应用里的核对、文档和 PR 由控制者做；整条分支的评审由四个只读的子代理完成（各管一个范围）；评审指出的轻微，接口服务测试的四条由一个子代理修（`3a4b802`），前端的注释和文档由控制者改；修复之后由另一个子代理复审接口服务测试的改动
- **时间**：2026-12-28 05:10 到 05:55（第一次全量检查和真实应用里的核对与 Task 16 并行做，到 05:27；四路评审 05:27 到 05:34，修复到 05:42，复审到 05:51；修复之后的重跑 05:43 到 05:48，收尾的文档到 05:55）
- **提交**：控制者的 `cd6d89e`（SRCH-I29 的编号）、`0a03f44`（两处注释）、`70dcae7`（用例表和设计的更正）；接口服务的测试 `3a4b802`；收尾的文档是这次提交
- **测试的命令和结果**（全部在最后一轮修复之后重跑过）：
  - 接口服务：`./gradlew cleanTest spotlessCheck check jacocoTestReport`，退出码 0。96 个测试类 1103 个用例（修复前 1096 个），0 失败、0 错误、0 跳过。领域层有分支的 19 个类，分支覆盖率最低的是 `Transaction` 92.9%，其次 `Ledger` 93.8%、`Account` 96.7%，其余都是 100%；整体行 98.0%、分支 94.5%。注意两点：这台机器上要带上 Testcontainers 的两个环境变量（`DOCKER_HOST`、`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`），第一次漏了，487 个用例因为起不了数据库而失败，带上之后通过；不带 `cleanTest` 时 Gradle 会把上一次的结果当成这一次的
  - 前端：`pnpm format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`、`audit --audit-level high`，退出码都是 0。61 个测试文件 352 个用例。高危的漏洞 0 条
  - 端到端：`pnpm test:e2e` 15 条通过、3 条跳过（E2E-05、E2E-09、E2E-10 要整套环境）。这一轮注册请求 9 次（库里新增 8 个用户：E2E-03 填错邀请码的那一次被拒，不建用户，但算一次注册请求），限流 20；跑完 3000 端口没有残留
  - 文档：`python3 scripts/check-docs.py` 四项核对通过
- **合并之前持续集成的失败**：PR #26 的第一次运行里，接口服务的检查失败 1 条（`TagsMigrationTest` 的仓储往返用例），端到端因此没有跑。原因是用例拿 `Instant.now()` 当保存的时间，再和从库里读出来的比：持续集成的 Linux 上系统时钟带纳秒，数据库只存到微秒，读出来就不相等；本机 Mac 的时钟只到微秒，本机一直是绿的。改成从应用里截断到微秒的 `Clock` 取时间（`677fc76`），和 `LedgersMigrationTest`、样例模块的做法一致；改后本机重跑接口服务的全量检查通过（96 个测试类 1103 个用例）。同类的写法在这个分支的测试里只此一处（其余几处 `Instant.now()` 只是写进去、不读出来比）
- **真实运行的应用里核对的结果（控制者；前端的生产构建 `pnpm build` 加 `pnpm start`、接口服务的 jar、开发库）**：
  - 页面：分类与标签的管理页、新增分类页、合并分类页、流水页、记一笔页、转账页、首页、账户管理、账号安全都打开过，内容对得上，没有错误边界
  - 编辑流程不改字段直接保存：编辑自定义分类（早餐，带图标）、编辑预置分类（工资收入）、编辑流水、标签改名——都回到原处，没有报错，数据没有变
  - 分类和标签的其他动作：取消隐藏（先弹确认）后 早茶 回到列表、带一级缩进，标题变成“已隐藏（2）”；再隐藏（先弹确认）后回到“已隐藏（3）”；新增一个标签、再删除（先弹确认），计数从 1 / 50 变成 2 / 50 再回到 1 / 50
  - 流水页：默认本月的合计和笔数；四个下拉的选项——分类 57 项（已隐藏的三项标“（已隐藏）”、排在最后，层级用缩进表示），资金账户 3 项（已归档的标“（已归档）”），本金往来 是／否，交易类型三项。关键词“午饭”查询后地址带着 `q`、`from`、`to`；点第一行进详情，地址带着 `next`；编辑表单里的分类下拉 30 项，没有已隐藏的；保存后回到带条件的列表，关键词框里还是“午饭”
  - 记一笔页：支出的分类 30 项（树形缩进、自定义的带图标、没有已隐藏的），切到收入后 24 项（已隐藏的 娱乐 不在内），资金账户只有两个状态正常的
  - `useFormSubmit` 的护栏（F-002 遗留的 W2）：在详情页同一拍里连点两次保存，浏览器记录到的接口请求只有 1 条
  - 合并页只打开看了表单和提示，没有提交（真实的合并在 Task 12 的真实应用核对里走过）
- **和计划不一致的地方及原因**：
  1. 全量检查和真实应用里的核对在四路评审之前就做了（计划写的次序是全量检查 → 四路评审 → 修复、复审）：Task 16 的实现者在改文档的同时，控制者并行做这几件；修复之后全部重跑，以重跑的为准
  2. 整条分支评审的三路（接口主代码、接口测试、前端）在 Task 16 定稿之前就派了：Task 16 只改文档，不在它们三路的范围里；横切面那一路等 Task 16 定稿再派
  3. SRCH-I29 的测试名补上编号（`cd6d89e`，计划之外）：收尾时按用例编号逐条核落点，脚本找不到这一条——测试在 Task 8 就写了，名字里却写着“用例表里没有”（用例表 v0.7 才补上）
  4. 用例入口第 2 节的条数、两处正数的记法、设计 1.7 节的包结构在收尾的文档里更正（评审指出）：用例表升到 v0.9、设计升到 v0.6
  5. 名片的状态、`features/README.md` 的索引、根 README 和 CLAUDE.md 的进度（计划列在这个任务里）：合并之后单独提交，照 F-001、F-002 的做法——合并之前分支上的状态仍然是“开发中”
  6. 分支上三个文档的提交（`221538b`、`5f1ad82`、`ea1104b`）缺脚注两行：提交已建、不改写历史，squash 合并之后不留在 `main` 上
- **遗留的问题**：见[测试与验收](../testing/README.md)第 3 节（20 条）。最要紧的两件等产品负责人定：标签按什么排（第 1 条）、架构规则的口径和连带的两条规范（第 2 条）

