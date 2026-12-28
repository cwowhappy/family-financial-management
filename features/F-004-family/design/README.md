# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.3 |
| 日期 | 2026-12-29 |
| 状态 | 已通过（2026-12-28） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做设计时比较过的做法和取舍记在[技术决策记录](../adr/README.md)里，这里不重复。

## 1. 领域模型

### 1.1 涉及的模块

| 模块 | 这次做什么 |
|---|---|
| `family` | 新模块。家庭（聚合根，成员关系和邀请在聚合内）、成员档案（聚合根）、应用服务、接口、仓储，三张迁移 |
| `ledger` | 家庭账本的角色经端口问 `family`（`LedgerAccessService.roleIn`）；建家庭账本的工厂和应用服务；账本列表加上家庭账本；`ledgers.family_id` 补外键 |
| `bookkeeping` | 交易加成员档案的列；查找加成员条件；记账默认值的响应加上成员档案；按账本清数据的应用服务 |
| `account` | 审计日志加五个动作（迁移放宽约束）；限流加查看和接受邀请的两条路径；按标识批量读用户 |
| `shared` | 账本的时区和“今天”从 `bookkeeping` 挪到这里（`family` 也要用）；从请求里读客户端信息的小工具从 `account.api` 挪到 `shared.api` |

`currency` 不动。

### 1.2 `family`：家庭

聚合根 `Family`（表 `families`）。聚合内部有两个实体：`FamilyMembership`（成员关系，表 `family_memberships`）和 `Invitation`（邀请，表 `invitations`），照总体架构 3.5 节的划分。

| 对象 | 字段 |
|---|---|
| `Family` | 标识、名称（2 到 20 个字）、头像（预置图标集里的键，缺省 `default`）、状态（`ACTIVE` 正常、`DISSOLVED` 已解散）、创建人、创建时间、修改时间；`memberships`、`invitations` 两个集合 |
| `FamilyMembership` | 标识、家庭、用户、角色（`ADMIN` 管理员、`MEMBER` 成员、`READ_ONLY` 只读）、状态（`ACTIVE` 正常、`LEFT` 已退出、`REMOVED` 已移除）、加入方式（`CREATED` 创建家庭、`INVITED` 接受邀请）、加入时间、离开时间、离开原因（`VOLUNTARY` 主动退出、`REMOVED` 被移除、`DISSOLVED` 家庭解散）、创建人、创建时间、修改时间 |
| `Invitation` | 标识、家庭、邀请码（8 位，数字和大写字母，不含 0、O、1、I）、创建人（生成邀请的管理员）、状态（`ACTIVE` 有效、`USED` 已使用、`INVALID` 已失效）、有效期至（创建时间加 7 天）、使用人、创建时间、修改时间 |

状态怎么变（和总览第 3 章的状态图一致，聚合里有断言，数据模型 3.8 节）：

- 成员关系：`[*] → ACTIVE`（创建家庭、接受邀请）；`ACTIVE → LEFT`（主动退出）；`ACTIVE → REMOVED`（被移除、家庭解散）。已结束的记录不再变，“再次加入”是新增一条记录（决策 05）。
- 邀请：`[*] → ACTIVE`（生成）；`ACTIVE → USED`（有人凭它加入）；`ACTIVE → INVALID`（重新生成、生成它的人不再是管理员、移除成员、家庭解散）。过期不改状态：`ACTIVE` 且 `有效期至` 早于现在的，按无效处理。
- 家庭：`[*] → ACTIVE`（创建）；`ACTIVE → DISSOLVED`（解散）。

`Family` 的方法（规则在聚合里断言；不满足时抛 `FamilyException`，错误码见 2.5 节）：

| 方法 | 做什么 | 规则 |
|---|---|---|
| `Family.create(id, name, avatar, creatorUserId, now)` | 建家庭（正常、创建人是本人）和本人的成员关系（管理员、正常、加入方式“创建家庭”） | 名称去掉首尾空白后 2 到 20 个字 |
| `change(name, avatar, now)` | 改名称和头像 | 同上；家庭是已解散的不能再改 |
| `requireActiveMembership(userId)` | 取这个用户状态正常的成员关系 | 不是状态正常的成员：`ACC_NOT_A_MEMBER` |
| `issueInvitation(actor, code, now)` | 作废现有的有效邀请，加一条新的（有效期 7 天） | 操作人是管理员（`ACC_ADMIN_REQUIRED`）；状态正常的成员少于 10 个（`ACC_MEMBER_LIMIT_EXCEEDED`） |
| `acceptInvitation(actor, code, now)` | 邀请变为已使用、记下使用人；加一条成员关系（成员、正常、接受邀请） | 邀请是这个家庭的、状态有效、没过期（`ACC_INVITATION_INVALID`）；这个人不是状态正常的成员（`ACC_ALREADY_MEMBER`）；少于 10 个（`ACC_MEMBER_LIMIT_EXCEEDED`） |
| `transferAdmin(actor, successorId, now)` | 接任的人成为管理员，操作人成为成员；作废现有的有效邀请（生成它的管理员不再是管理员，需求 12） | 操作人是管理员；家庭里另有状态正常的成员，否则 `ACC_ADMIN_TRANSFER_LAST_MEMBER`；接任的是这个家庭里状态正常的成员，否则 `ACC_ADMIN_TRANSFER_TARGET_INVALID` |
| `removeMember(actor, targetId, now)` | 目标变为已移除（被移除）；作废现有的有效邀请 | 操作人是管理员（`ACC_ADMIN_REQUIRED`）；目标是这个家庭里状态正常的成员（不是的抛 `ACC_NOT_A_MEMBER`），且不是管理员（`ACC_ADMIN_CANNOT_BE_REMOVED`） |
| `leave(actor, now)` | 操作人的成员关系变为已退出（主动退出） | 操作人是状态正常的成员且不是管理员（`ACC_ADMIN_CANNOT_LEAVE`） |
| `dissolve(actor, now)` | 家庭变为已解散；状态正常的成员关系全部变为已移除（家庭解散）；有效邀请变为已失效 | 操作人是管理员 |
| `activeMemberships()`、`activeInvitation(now)` | 查询 | — |

仓储 `FamilyRepository`：`save`、`saveAndFlush`、`findById`、`findForUpdate`（锁家庭的行）、`findByInvitationCode(code)`（只找出家庭的标识，之后按标识加锁再读）、`invitationCodeExists(code)`、`findActiveMembershipOf(userId)`（返回只读的 `ActiveMembershipView`：家庭的标识和角色；给 `ledger` 的端口实现用）、`existsActiveMembershipOf(userId)`。

应用服务 `FamilyService`（每个公开方法第一行是权限判定，事务的边界在公开方法上；写操作先 `findForUpdate`）：

| 方法 | 编排 |
|---|---|
| `create(userId, request)` | 先查这个人没有状态正常的成员关系（`ACC_ALREADY_IN_FAMILY`）；`Family.create`；保存；建创建人的档案并绑定（1.3 节的 `create`、`bind`；姓名取用户的昵称、与本人关系“本人”，FS-ACC-03 处理逻辑第 3 步）；调 `LedgerService.createFamilyLedger`；把当前账本切到家庭账本（`LedgerSelectionService.select`） |
| `current(userId)` | 找状态正常的成员关系，没有是 404；装 `FamilyResponse`（成员数、档案数、家庭账本的标识） |
| `update(userId, request)` | 锁家庭的行；不是管理员 403；`change`；保存 |
| `listMemberships(userId)` | 取家庭里状态正常的成员；用户一次取齐（`UserService.listByIds`），绑定的档案按成员关系的标识一次取齐 |
| `removeMember(userId, membershipId)` | 锁家庭的行；不是管理员 403；目标不是本家庭里状态正常的成员关系是 404；`removeMember`（作废有效邀请在聚合里）；目标绑定的档案解绑；保存；审计“移除成员” |
| `leave(userId)` | 锁家庭的行；`leave`；解绑档案；保存 |
| `transferAdmin(userId, membershipId)` | 锁家庭的行；不是管理员 403；接任的成员关系不是本家庭里状态正常的是 404；`transferAdmin`（作废有效邀请在聚合里）；保存；审计“转让管理员” |
| `dissolve(userId, request)` | 锁家庭的行；不是管理员 403；输入的名称去掉首尾空白后和家庭名称不一样是 `ACC_DISSOLVE_NAME_MISMATCH`；`dissolve`；保存；找家庭账本（`LedgerService.findFamilyLedger`）；`LedgerDataPurgeService.purge`；删这个家庭的全部档案；`LedgerService.markDeleted`；审计“解散家庭” |

应用服务 `InvitationService`：

| 方法 | 编排 |
|---|---|
| `issue(userId)` | 锁家庭的行；不是管理员 403；生成一个没被用过的邀请码（`InvitationCodeGenerator` 加 `invitationCodeExists`）；作废旧的邀请并立即刷出去，再加新的（见下）；保存 |
| `active(userId)` | 不是管理员 403；有效且没过期的邀请，没有是 404 |
| `check(userId, code)` | 规范化邀请码；按码找到家庭（不加锁）；依次判：邀请有效（`ACC_INVITATION_INVALID`）、这个人是不是已经有状态正常的成员关系（在本家庭是 `ACC_ALREADY_MEMBER`，在别的家庭是 `ACC_ALREADY_IN_FAMILY`）、家庭满不满（`ACC_MEMBER_LIMIT_EXCEEDED`）；通过后返回家庭名称、有效期至、还没有绑定的状态正常的档案 |
| `accept(userId, request)` | 规范化；按码找到家庭、锁它的行；`check` 的三项再判一遍；档案二选一：带 `profileId` 时取档案、核对是本家庭的、没有绑定、状态正常（`ACC_PROFILE_NOT_BINDABLE`）再 `bind`；带 `newProfile` 时数上限（`ACC_PROFILE_LIMIT_EXCEEDED`）、`create` 再 `bind`；都没带或都带了是 `VALIDATION_FAILED`；`acceptInvitation`；先保存家庭并刷出、再保存绑定（档案的插入不能先于成员关系的插入，否则撞外键 `fk_member_profiles_membership_id`）；把当前账本切到家庭账本；审计“成员加入”；返回 `familyId`、`ledgerId`。撞了 BR-01 的唯一索引转成 `ACC_ALREADY_IN_FAMILY` |

生成邀请分两步保存的原因：Hibernate 刷出去的次序是先插入、后更新。作废旧邀请和加入新邀请放在同一步里，新邀请的插入会先于旧邀请的更新发出去，撞上 `ux_invitations_family_active`。所以先作废、`saveAndFlush`，再加新的。聚合的方法因此拆成 `beginInvitationIssue`（操作人是管理员、人数没到上限、作废现有的有效邀请）和 `completeInvitationIssue`（加一条新的），原来的 `issueInvitation` 保留为依次调这两个——应用服务要在两步之间 `saveAndFlush`。

`findActiveMembershipOf`、`existsActiveMembershipOf` 用 JPQL（Spring Data 的派生查询或 `@Query`），不用原生 SQL：创建家庭、接受邀请之后紧接着调 `LedgerSelectionService.select`，它的权限判定要看到刚插入的成员关系，JPQL 之前 Hibernate 会自动刷出待写入的插入。保险起见，这两处在调 `select` 之前先 `saveAndFlush`。

每个家庭成员最多 10 个、档案最多 20 个（ACC-R01）：人数在聚合里数；档案是另一个聚合，由应用服务先锁住家庭的行再数（1.3、1.7 节）。一个用户同时只能有一个状态正常的成员关系（BR-01）由应用服务先查、数据库的带条件的唯一索引兜底（决策 03）。

### 1.3 `family`：成员档案

聚合根 `MemberProfile`（表 `member_profiles`）：标识、家庭、姓名（1 到 20 个字）、与本人关系（`SELF` 本人、`SPOUSE` 配偶、`CHILD` 子女、`PARENT` 父母、`SIBLING` 兄弟姐妹、`OTHER` 其他）、出生日期（可空）、绑定的成员关系（可空，指向 `family_memberships` 的标识）、状态（`ACTIVE` 正常、`ARCHIVED` 已归档）、创建人、创建时间、修改时间。

| 方法 | 规则 |
|---|---|
| `MemberProfile.create(id, familyId, name, relationship, birthDate, createdBy, today, now)` | 姓名去掉首尾空白后 1 到 20 个字；出生日期不晚于今天。`today` 是账本时区（`Asia/Shanghai`）的今天，由应用服务从 `BusinessDates` 取了传进来——`now` 是时刻，聚合自己推不出“今天” |
| `change(name, relationship, birthDate, today, now)` | 同上 |
| `bind(membershipId, now)` | 还没有绑定、状态正常（`ACC_PROFILE_NOT_BINDABLE`） |
| `unbind(now)` | 把绑定清掉（成员离开时由应用服务调） |
| `archive(now)`、`unarchive(now)` | 归档要求没有绑定（`ACC_PROFILE_IN_USE`）；已经是目标状态时不做任何事 |

仓储 `MemberProfileRepository`：`save`、`findById`、`findByFamilyId(familyId, includeArchived)`、`findByFamilyIdAndId`、`findByIds`、`findByMembershipId`、`findByMembershipIds`、`countByFamilyId`、`delete`、`deleteByFamilyId`。

应用服务 `MemberProfileService`（写操作先锁家庭的行，再 `requireActiveMembership`；管理员和成员都能做）：

| 方法 | 编排 |
|---|---|
| `list(userId, includeArchived)` | 取家庭；档案列表；绑定了的成员一次取齐用户 |
| `create(userId, request)` | 数量到 20 个是 `ACC_PROFILE_LIMIT_EXCEEDED`；`create`；保存 |
| `update(userId, profileId, request)` | 不在本家庭是 404；`change`；保存 |
| `archive(userId, profileId)`、`unarchive(userId, profileId)` | 不在本家庭是 404；`archive`、`unarchive`；保存 |
| `delete(userId, profileId)` | 不在本家庭是 404；绑定中是 `ACC_PROFILE_IN_USE`；名下有交易（`LedgerDataPurgeService.memberProfileInUse`）也是 `ACC_PROFILE_IN_USE`；删除 |

归档和删除是两回事（数据模型 3.7 节）：归档是状态，数据保留；删除是物理删除，条件由应用服务核对（没有绑定、名下没有任何交易，含已删除还没清除的，GR-19）。

### 1.4 `ledger`：家庭账本的角色、创建和列表

F-001 的决策 12 留的口子在这里接上：`ledger` 里定义一个查询的端口，`family` 提供实现，两个模块不互相依赖。

```java
// ledger.application（别的模块只能引用这个模块的应用层，代码规范 3.4）
public enum FamilyRoleView { ADMIN, MEMBER, READ_ONLY }

/** 用户状态正常的成员关系（BR-01：一个用户同时最多一个）。 */
public record ActiveFamilyMembership(UUID familyId, FamilyRoleView role) {}

/** 查家庭成员的角色（F-001 决策 12）：由 family 模块实现。 */
public interface FamilyMembershipQuery {
  Optional<ActiveFamilyMembership> activeMembershipOf(UUID userId);
}
```

`LedgerAccessService`（权限判定的唯一入口，不改它的公开方法）：

- `roleIn`（改成包内可见，测试要直接调它）：家庭账本先问端口。这个用户状态正常的成员关系在这个家庭里时，`ADMIN`、`MEMBER`、`READ_ONLY` 对应到 `LedgerRole` 的同名取值；不在这个家庭、或者没有家庭，就没有角色。个人账本和示例账本照旧是 `OWNER`。F-001 为家庭账本预留的 `LedgerRole.OWNER` 不用于家庭账本（决策 02），它的注释改成只指个人账本和示例账本。
- `allows` 加一条：账本的状态不是正常的一律没有权限。解散家庭之后账本是已删除的，这时成员关系也已经结束，这一条是第二道保险。
- `PermissionMatrixDomainService` 不动：家庭账本的 `OWNER` 和 `ADMIN` 两列本来就一样。

`Ledger` 加一个工厂 `createFamily(id, enabledCurrencyId, familyId, name, createdBy, now)`：类型家庭账本、名称取家庭名称（不超过 20 个字）、图标 `default`、本位币和启用的币种是人民币、状态正常。`LedgerService` 加：

| 方法 | 做什么 |
|---|---|
| `LedgerResponse createFamilyLedger(UUID familyId, String name, UUID createdBy, Instant now)` | 建家庭账本，复制预置分类（和 `createPersonalLedger` 同一个做法） |
| `Optional<LedgerResponse> findFamilyLedger(UUID familyId)` | 这个家庭状态正常的家庭账本（创建之后回给前端、解散时找出来） |
| `List<LedgerResponse> listAccessibleLedgers(UUID userId)` | 取代 `listOwnedLedgers`：自己的账本，加上有状态正常的成员关系的那个家庭的家庭账本；排序照旧（创建时间、标识） |
| `void markDeleted(UUID ledgerId, Instant now)` | 账本变为已删除（解散家庭时） |

`Ledger` 加 `delete(now)`：状态正常变成已删除，别的不改。

`LedgerSelectionService` 加 `Optional<UUID> remembered(UUID userId)`：只读出记下的账本，不做回退。账本列表的响应多一个字段 `fellBackToPersonal`：记下的账本访问不了、这次返回的是个人账本时为真（需求补充说明第 24 条，决策 09）。`current` 的回退逻辑不变。

### 1.5 `bookkeeping`：交易的成员档案、查找、清数据

**交易的成员档案**。`Transaction` 加一个字段 `memberProfileId`（可空；列 `member_profile_id`）。三个写入的入口各加一个参数，原样保存，聚合里不判空（必填与否取决于账本的类型，由应用服务判）：

| 方法 | 变化 |
|---|---|
| `Transaction.record(id, ledgerId, type, amount, exchangeRate, transactionDate, accountId, categoryId, categoryIsPrincipalFlow, memberProfileId, note, createdBy, now)` | `categoryIsPrincipalFlow` 之后多一个 `memberProfileId` |
| `Transaction.transfer(id, ledgerId, amount, exchangeRate, transactionDate, fromAccountId, toAccountId, memberProfileId, note, createdBy, now)` | `toAccountId` 之后多一个 `memberProfileId` |
| `change(type, amount, exchangeRate, transactionDate, accountId, toAccountId, categoryId, categoryIsPrincipalFlow, memberProfileId, note, now)` | 同 `record` |

应用服务 `TransactionService` 里的规则（决策 07）：

- 账本的类型从 `LedgerService.getLedger(ledgerId).type()` 来（权限判定已经通过，账本一定在）。
- 家庭账本：请求里带了 `memberProfileId` 就用它；没带用本人绑定的档案（`MemberProfileAccess.boundProfileId`）；本人也没有绑定档案是 `VALIDATION_FAILED` 的 `REQUIRED`（明细 `memberProfileId`）——加入家庭时一定绑定了档案，没有只可能是数据出了问题，照“缺必填项”处理。
- 个人账本：带了 `memberProfileId` 是 `VALIDATION_FAILED` 的 `UNEXPECTED`（照 F-002 对“类型用不到的引用字段”的做法）；不带就是空。
- 引用能不能用（家庭账本）：`MemberProfileAccess.isUsable(ledgerId, profileId, allowArchived)`——档案是这个账本所属家庭的、状态正常的；编辑时带的还是这一笔原来的档案，已归档的也算能用（需求 36）。不能用是 `TXN_MEMBER_PROFILE_NOT_USABLE`。
- 转账：家庭账本里固定是操作人绑定的档案——记账时是记账的人，编辑一笔转账时是编辑的人（请求里带不了成员；Task 9 的裁决），操作人没有绑定的档案时和记账一样按 `REQUIRED` 处理；个人账本里是空。请求里带了 `memberProfileId` 是 `VALIDATION_FAILED` 的 `UNEXPECTED`——转账和记账共用 `RecordTransactionRequest`，和“转账带了分类”是同一条规则（`checkConditionalRequired`）。

`MemberProfileAccess`（`family.application` 里给 `bookkeeping` 用的只读查询；按账本的标识找家庭用 `LedgerService.getLedger`，`LedgerResponse` 加一个可空的 `familyId`）：

```java
/** 这个用户在这个账本所属的家庭里绑定的档案；个人账本、不是成员或者没有绑定时为空。 */
Optional<UUID> boundProfileId(UUID ledgerId, UUID userId);

/** 档案能不能被这个账本的流水引用：属于账本所属的家庭，状态正常（allowArchived 为真时已归档的也算）。 */
boolean isUsable(UUID ledgerId, UUID profileId, boolean allowArchived);

/** 一批档案的姓名，给响应填名称用；空集合不发查询。 */
Map<UUID, String> namesOf(Collection<UUID> profileIds);
```

**请求和响应**。`RecordTransactionRequest`（新建和编辑共用）加 `memberProfileId`，可空，不加 `@NotNull`。`TransactionResponse` 加 `memberProfileId`、`memberProfileName`（都可空），`TransactionResponse.of` 多一个参数（档案的姓名按标识索引的映射，由应用服务一次取齐，照账户名、分类名的做法）。`TransactionDefaultsResponse` 加一个顶层的 `memberProfileId`（可空）：家庭账本里是本人绑定的档案，个人账本里是空，三个类型共用。默认值的账户和分类不用改：`findLastRecorded` 本来就按记账人过滤，家庭账本里取的就是本人记的最近一笔（核对过 F-002 决策 07 的影响已经落实）。

**查找**。`TransactionFilter` 加一个组件 `memberProfileIds`（`Set<UUID>`，空是不筛）。跟着改的四处：`TransactionFilter.of`、`TransactionService.list` 里重建条件的那处、`TransactionController.list` 里的调用、`TransactionRepositoryImpl.conditions`（`member_profile_id in (…)`）。

**按账本清数据**。新的应用服务 `LedgerDataPurgeService`（`bookkeeping.application`，只依赖本模块的仓储）：

```java
/** 删除一个账本下的全部数据：交易（含已删除还没清除的）、账户、分类、标签。按外键要求的次序，都是批量删除。 */
int purge(UUID ledgerId);

/** 名下有没有交易引用这个成员档案，含已删除还没清除的（删除档案之前的核对，GR-19）。 */
boolean memberProfileInUse(UUID memberProfileId);
```

四个仓储各加一个 `deleteAllByLedgerId`（批量删除，照 `recategorize` 的写法）；`TransactionRepository` 加 `existsByMemberProfile`。

### 1.6 `account` 和 `shared`

- 审计日志（安全与隐私规范第 7 章第 1 条）：`AuditAction` 加五个取值 `FAMILY_INVITATION_CREATED`、`FAMILY_MEMBER_JOINED`、`FAMILY_MEMBER_REMOVED`、`FAMILY_ADMIN_TRANSFERRED`、`FAMILY_DISSOLVED`；`AuditLogService` 加五个公开方法，一一对应，对象是家庭的标识。迁移 `V0015` 放宽 `ck_audit_logs_action`（现在的 CHECK 只认 5 个动作，而已经合并的迁移不能改，决策 11）。
- 限流：`RateLimitProperties` 加 `joinPerMinute`（默认 10），`RateLimitFilter` 加两条路径 `POST /api/v1/invitations/accept`、`POST /api/v1/invitations/check`，共用一个限流器（决策 13）。注册、登录的不动。
- `UserService` 加 `List<UserResponse> listByIds(Collection<UUID> userIds)`：成员列表一次取齐昵称和用户名。
- `shared.domain.BusinessDates`：把 `LedgerDates` 的时区和“今天”挪过来，`LedgerDates` 只留转发（调用方不用改）。全局约束要求“今天”只在一个地方算，`family` 判“出生日期不晚于今天”也要用它，而 `family` 引用不了 `bookkeeping` 的领域层。
- `shared.api.ClientRequests` 和 `shared.application.ClientInfo`：把 `account.api` 里包内可见的 `ClientRequests.of(request)` 挪成公开的（它的注释本来就写着 F-004 的家庭接口要再用这份映射），它返回的 `ClientInfo` 从 `account.application` 一起挪过来——只挪前一个的话共享内核就依赖了 `account` 模块（架构规则）；`account` 里用到它们的地方改为引用新的位置。

### 1.7 并发

- **凡是写家庭的，先锁家庭的行**（`FamilyRepository.findForUpdate`，`PESSIMISTIC_WRITE`，和账户、分类的做法一样），锁完再读聚合、再检查、再改。锁的次序固定：家庭的行在最前，之后才是成员档案、账本的数据。
- 为什么要锁：几条规则要看到“同一时刻”的状态才成立——接受邀请时“少于 10 个成员”和“这个人没有别的家庭”，生成邀请时“同时只有一个有效邀请”，转让时“有且只有一位管理员”，加档案时“少于 20 个”，解散时“没有并发的写入”。不锁的话，两个请求交错会多出第 11 个成员、两个有效邀请或者两位管理员。
- 管理员唯一由聚合在锁下保证，数据库不加带条件的唯一索引：转让要在同一个事务里先把一个人降成成员、再把另一个人升成管理员，唯一索引在第一个人升上去、第二个人还没降下来时会立刻报错（PostgreSQL 的带条件的唯一索引不能推迟到提交时检查）。
- 账本的数据不动：账户和分类已经有行锁（F-002、F-003 的决策 04）。家庭账本里两个人同时改同一笔流水，后提交的会把先提交的覆盖掉，这次不给交易加 `version`（决策 10，评估的结论和理由在决策记录里）。
- 解散和并发的写入：解散时先结束全部成员关系，再删账本的数据。这时如果还有一个成员的记账请求已经过了权限判定，有两种交错。解散的删除先拿到账户的行：记账等解散提交之后因为账户已经不存在而失败（500）。记账先拿到账户的行（它一进来就锁账户）：解散等记账提交，记账返回 201，随后这一笔被解散的清数据一并删掉（用户看到的是保存成功，刷新之后不在了）。两种结果都不留下孤儿数据；解散本身是管理员确认过的，碰上的可能性很小，都接受。

### 1.8 业务规则落在哪里

| 规则 | 位置 |
|---|---|
| 家庭名称 2 到 20 个字、档案姓名 1 到 20 个字（需求 1、28） | 接口边缘的 Bean Validation；聚合里再断言一次；数据库的 `CHECK` |
| 出生日期不晚于今天（需求 28） | `MemberProfile.create`、`change`，`today` 由应用服务从 `BusinessDates` 取了传进来 |
| 已属于家庭不能再创建、不能再加入别的家庭（BR-01，需求 4、17） | `FamilyService.create`、`InvitationService.accept` 先查 `FamilyRepository.existsActiveMembershipOf`；`ux_family_memberships_active_user` 兜底，撞了转成 `ACC_ALREADY_IN_FAMILY`（照 `AccountService` 处理 `ACT_NAME_DUPLICATE` 的写法） |
| 最多 10 个成员（ACC-R01，需求 10、17） | `Family.issueInvitation`、`acceptInvitation` |
| 最多 20 个档案（ACC-R01，需求 17、29） | `MemberProfileService.create` 和 `InvitationService.accept`（新建档案）：锁住家庭的行之后 `MemberProfileRepository.countByFamilyId` |
| 同时只有一个有效邀请（ACC-R02，需求 8） | `Family.issueInvitation` 先作废旧的；`ux_invitations_family_active` 兜底 |
| 邀请码 8 位、字符集、全局唯一（需求 7、13） | `InvitationCodeGenerator`（`SecureRandom`，32 个字符）；生成前查重；`ux_invitations_code`、`ck_invitations_code` 兜底 |
| 有且只有一位管理员（FS-ACC-05，需求 21） | `Family.transferAdmin`、`removeMember`，在家庭的行锁下 |
| 管理员才能做管理操作（GR-05，需求 11、24、48、57） | 聚合里断言操作人的角色；应用服务先 `requireActiveMembership`，不是成员是 404 |
| 管理员不能退出、不能移除自己（BR-04，需求 46、48） | `Family.leave`、`removeMember` |
| 档案的绑定、归档、删除的条件（BR-03、GR-19，需求 31、32） | `MemberProfile.bind`、`archive`；删除由 `MemberProfileService.delete` 核对绑定和交易 |
| 家庭账本的交易必须带本家庭的档案，个人账本不能带（BR-08，需求 34、35） | `TransactionService`，引用由 `family` 的应用服务核对（1.5 节） |
| 解散时全部数据删除（FS-ACC-09，需求 55） | `FamilyService.dissolve` 编排（决策 06） |

### 1.9 包结构

接口服务新增（都在 `io.github.cwowhappy.familyfinance` 下）：

- `family/domain/`：`Family`、`FamilyMembership`、`Invitation`、`MemberProfile`、`FamilyStatus`、`FamilyRole`、`MembershipStatus`、`JoinMethod`、`LeaveReason`、`InvitationStatus`、`Relationship`、`ProfileStatus`、`ActiveMembershipView`、`FamilyRepository`、`MemberProfileRepository`、`exception/FamilyErrorCode`、`exception/FamilyException`。
- `family/domain/service/`：`InvitationCodeGenerator`。
- `family/application/`：`FamilyService`、`InvitationService`、`MemberProfileService`、`FamilyMembershipQueryImpl`（实现 `ledger` 的端口）、`MemberProfileAccess`（给 `bookkeeping` 用的查询）、`dto/`。
- `family/api/`：`FamilyController`、`InvitationController`、`MemberProfileController`。
- `family/infrastructure/persistence/`：`FamilyRepositoryImpl`、`MemberProfileRepositoryImpl`、`JpaFamilies`、`JpaFamilyMemberships`、`JpaInvitations`、`JpaMemberProfiles`。
- `ledger/`：`application/FamilyMembershipQuery`、`ActiveFamilyMembership`、`FamilyRoleView`；`Ledger`、`LedgerService`、`LedgerSelectionService`、`LedgerController` 改。
- `bookkeeping/`：`Transaction`、`TransactionFilter`、`TransactionRepository`、`TransactionRepositoryImpl`、`TransactionService`、`TransactionDefaultsService`、交易的相关 DTO 改；`application/LedgerDataPurgeService` 新增；`shared/domain/BusinessDates` 新增、`LedgerDates` 改成转发。
- `account/`：`AuditAction`、`AuditLogService`、`UserService`、`RateLimitProperties`、`RateLimitFilter` 改。
- `shared/api/ClientRequests`、`shared/application/ClientInfo` 新增，`account/api/ClientRequests`、`account/application/ClientInfo` 删掉。

前端新增：`src/features/family/`（`api.ts`、`server-api.ts`、`components/`、`family-avatars.tsx`、`test-fixtures.ts`）、`src/features/app-shell/components/LedgerSwitcher.tsx`、`src/app/(app)/family/page.tsx`、`src/app/(public)/join/page.tsx`（和登录页、注册页同一个分组，用公开页的外壳：居中的卡片、不带导航；这个分组不做登录的跳转，要登录的保护放在页面里）；`features/transactions/` 的表单、列表、筛选和 `features/ledger/` 的首页改；`app-shell` 的导航加“家庭”。`family-avatars.tsx` 照 `category-icons.tsx`：家庭头像和分类图标一样走预置的图标集（`@ant-design/icons`），只能从客户端的模块树引入、不给它加 `"use client"`（原因见 `category-icons.tsx` 开头的注释）。

## 2. 接口

家庭相关的接口不在 `/ledgers/{ledgerId}` 下（接口契约 2.3 节要求这类接口在设计里说明权限怎么校验，见 2.7 节）。家庭用“当前用户的家庭”指代，路径里不带家庭的标识：一个用户同时最多在一个家庭里（BR-01），服务端按当前的用户找（决策 04）。错误码里 `ACC_` 开头的一律 422（接口设计第 5 章），403、404 用通用的。

### 2.1 家庭

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `POST` | `/api/v1/families` | 已登录，不属于任何家庭 | `{ name, avatar? }` | 201：`FamilyResponse` | `VALIDATION_FAILED`（名称 2 到 20 个字；`avatar` 不超过 64 个字符，明细 `SIZE`）；`ACC_ALREADY_IN_FAMILY` |
| `GET` | `/api/v1/families/current` | 状态正常的成员 | — | 200：`FamilyResponse` | 404（没有加入家庭） |
| `PUT` | `/api/v1/families/current` | 管理员 | `{ name, avatar? }` | 200：`FamilyResponse` | 404；403（成员）；`VALIDATION_FAILED` |
| `GET` | `/api/v1/families/current/memberships` | 状态正常的成员 | — | 200：`{ items: [MembershipResponse] }`，只含状态正常的；管理员在前，其余按加入时间、标识 | 404 |
| `DELETE` | `/api/v1/families/current/memberships/{membershipId}` | 管理员 | — | 204 | 404（不是本家庭的）；403；`ACC_ADMIN_CANNOT_BE_REMOVED` |
| `DELETE` | `/api/v1/families/current/memberships/me` | 状态正常的成员 | — | 204 | 404；`ACC_ADMIN_CANNOT_LEAVE` |
| `PUT` | `/api/v1/families/current/admin` | 管理员 | `{ membershipId }` | 200：`FamilyResponse` | 404（接任的不在本家庭）；403；`ACC_ADMIN_TRANSFER_LAST_MEMBER`、`ACC_ADMIN_TRANSFER_TARGET_INVALID` |
| `POST` | `/api/v1/families/current/invitations` | 管理员 | — | 201：`InvitationResponse` | 403；`ACC_MEMBER_LIMIT_EXCEEDED` |
| `GET` | `/api/v1/families/current/invitations/active` | 管理员 | — | 200：`InvitationResponse`；没有有效邀请是 404 | 403 |
| `POST` | `/api/v1/families/current/dissolve` | 管理员 | `{ name }`：输入的家庭名称 | 200：`{}` | 403；`ACC_DISSOLVE_NAME_MISMATCH` |

| 响应 | 字段 |
|---|---|
| `FamilyResponse` | `id`、`name`、`avatar`、`status`、`myRole`（`ADMIN`、`MEMBER`、`READ_ONLY`）、`myMembershipId`、`ledgerId`（家庭账本的标识）、`memberCount`、`profileCount`、`createdAt`、`updatedAt` |
| `MembershipResponse` | `id`、`userId`、`username`、`nickname`、`profile`（`{ id, name }`，没有绑定时为空）、`role`、`joinMethod`、`joinedAt` |
| `InvitationResponse` | `id`、`code`、`status`、`createdAt`、`expiresAt` |

写接口都不要求 `Idempotency-Key`：它们不改资金，重复提交的结果是幂等的或者是一个明确的错误。

### 2.2 邀请的查看和接受

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `POST` | `/api/v1/invitations/check` | 已登录；按客户端地址限流（和 `accept` 共用一个限流器） | `{ code }` | 200：`{ familyName, expiresAt, unboundProfiles: [{ id, name, relationship }] }`（状态正常、没有绑定的档案） | `VALIDATION_FAILED`（格式）；`ACC_INVITATION_INVALID`；`ACC_ALREADY_IN_FAMILY`；`ACC_MEMBER_LIMIT_EXCEEDED` |
| `POST` | `/api/v1/invitations/accept` | 已登录；按客户端地址限流（和 `check` 共用一个限流器） | `{ code, profileId?, newProfile?: { name, relationship? } }`，`profileId` 和 `newProfile` 二选一（都没有是明细 `profileId`、`REQUIRED`；都带了是明细 `newProfile`、`UNEXPECTED`） | 200：`{ familyId, ledgerId }` | 同上，另加 `ACC_PROFILE_NOT_BINDABLE`、`ACC_PROFILE_LIMIT_EXCEEDED`；429 |

- 两个接口都用请求体传邀请码，不放在路径或查询参数里：请求日志记路径，邀请码不该进日志。邀请链接里的邀请码只出现在前端页面的地址里。
- `check` 按规格的次序校验（FS-ACC-04 第 5 步）：邀请有效、不在别的家庭、家庭没满；都不通过时不返回家庭名称。接受时按同样的次序再校验一遍，不信任 `check` 的结果。
- 邀请码在读请求的地方规范化：去掉首尾空白、转成大写、去掉中间的连字符和空格；之后不是 8 位或者含 `2` 到 `9`、`A` 到 `Z` 之外的字符，是 `ACC_INVITATION_INVALID`。
- 过期的邀请按无效处理，不改它的状态；`GET …/invitations/active` 遇到过期的也不返回。

### 2.3 成员档案

| 方法 | 路径 | 权限 | 请求 | 响应 | 错误码 |
|---|---|---|---|---|---|
| `GET` | `/api/v1/families/current/member-profiles` | 状态正常的成员 | 查询参数 `includeArchived`（布尔，默认假） | 200：`{ items: [MemberProfileResponse] }`，状态正常的在前、已归档的在后，各自按创建时间、标识 | 404 |
| `POST` | 同上 | 状态正常的成员 | `{ name, relationship?, birthDate? }` | 201：`MemberProfileResponse` | `VALIDATION_FAILED`（姓名、日期）；`ACC_PROFILE_LIMIT_EXCEEDED` |
| `PUT` | `/api/v1/families/current/member-profiles/{profileId}` | 状态正常的成员 | `{ name, relationship?, birthDate? }`，整体替换 | 200：`MemberProfileResponse` | 同上；404 |
| `POST` | `/api/v1/families/current/member-profiles/{profileId}/archive` | 状态正常的成员 | — | 200：`MemberProfileResponse` | `ACC_PROFILE_IN_USE`；404 |
| `POST` | `/api/v1/families/current/member-profiles/{profileId}/unarchive` | 状态正常的成员 | — | 200：`MemberProfileResponse` | 404 |
| `DELETE` | `/api/v1/families/current/member-profiles/{profileId}` | 状态正常的成员 | — | 204 | `ACC_PROFILE_IN_USE`（绑定中，或名下有交易含已删除未清除的）；404 |

`MemberProfileResponse`：`id`、`name`、`relationship`、`birthDate`、`status`（`ACTIVE`、`ARCHIVED`）、`member`（`{ userId, nickname, username }`，没有绑定时为空）、`createdAt`、`updatedAt`。`relationship` 缺省是 `OTHER`。

`MembershipResponse.profile` 和 `MemberProfileResponse.member` 是项目里头两个可空的对象引用：契约里写成 `anyOf` 两支（`$ref` 一支、`type: null` 一支），不然前端生成的类型丢掉可空（Task 12a，决策 19）。

路径里的 `membershipId`、`profileId` 不在当前用户的家庭里时返回 404，不区分“不存在”和“在别的家庭”。

### 2.4 账本和交易跟着变的地方

| 方法 | 路径 | 变化 |
|---|---|---|
| `GET` | `/api/v1/ledgers` | 响应多一个字段 `fellBackToPersonal`（布尔）；`items` 里有家庭账本时它的 `type` 是 `FAMILY`；每个账本多一个可空的 `familyId` |
| `POST` | `/api/v1/ledgers/{ledgerId}/transactions` | 请求多一个可空的 `memberProfileId`：家庭账本里不传是本人绑定的档案，个人账本里不能带；响应多 `memberProfileId`、`memberProfileName` |
| `PUT` | `/api/v1/ledgers/{ledgerId}/transactions/{transactionId}` | 同上；家庭账本里必须带（整体替换） |
| `GET` | `/api/v1/ledgers/{ledgerId}/transactions` | 查询参数多 `memberProfileId`（可重复，照 `accountId` 的写法；之内是“或者”）；每项多 `memberProfileId`、`memberProfileName` |
| `GET` | `/api/v1/ledgers/{ledgerId}/transactions/{transactionId}` | 响应多 `memberProfileId`、`memberProfileName` |
| `GET` | `/api/v1/ledgers/{ledgerId}/transactions/defaults` | 响应多一个顶层的 `memberProfileId`（家庭账本里是本人绑定的档案，个人账本里是空）；账户和分类的默认值不改（本来就只看本人记的流水） |

转账的请求不带成员档案：家庭账本里的转账固定记本人绑定的档案，个人账本里为空；带了 `memberProfileId` 是 `VALIDATION_FAILED` 的 `UNEXPECTED`（1.5 节）。

家庭账本里成员档案的引用规则：记账、编辑时选的档案必须是这个账本所属家庭的、状态正常的档案，否则 `TXN_MEMBER_PROFILE_NOT_USABLE`（`TransactionErrorCode` 加一个取值）；编辑一笔档案已归档的流水、请求里带的还是原来那个档案时放行（需求 36）。个人账本里带了成员档案是 `VALIDATION_FAILED` 的 `UNEXPECTED`（照 F-002 对“类型用不到的引用字段”的做法）。

默认值的账户和分类不改（已经按记账人过滤，见 1.5 节）。

### 2.5 业务规则的错误码

`FamilyErrorCode`（`family/domain/exception`），一律 422。前缀用 `ACC_`：接口设计 5.3 节规定模块码和功能规格一致，家庭在功能规格的模块 01（账号、家庭与账本），那条规则的示例就是 `ACC_ALREADY_IN_FAMILY`；枚举类放在 `family` 模块里，名字还叫 `FamilyErrorCode`（决策 18）。取值：

聚合里参数不合法的（名称的长度、出生日期晚于今天）抛的是 `VALIDATION_FAILED`，明细是字段加规则的名字：`name`/`NOT_BLANK`、`name`/`SIZE`、`birthDate`/`AFTER_TODAY`（照 `Transaction.change` 抛明细的写法）。

| 取值 | 什么时候 |
|---|---|
| `ACC_ALREADY_IN_FAMILY` | 已属于家庭时创建家庭，或者接受别的家庭的邀请（BR-01） |
| `ACC_MEMBER_LIMIT_EXCEEDED` | 家庭已有 10 个成员时生成邀请、接受邀请（ACC-R01） |
| `ACC_INVITATION_INVALID` | 邀请码不是 8 位或字符不对；邀请不存在、已过期、已失效、已使用 |
| `ACC_ALREADY_MEMBER` | 已经是这个家庭成员的用户接受自家的邀请（邀请的状态不变，FS-ACC-04 异常第 4 条） |
| `ACC_ADMIN_REQUIRED` | 成员调了只有管理员能做的操作（聚合里的断言；应用服务先判了角色时接口返回 403，这个码是聚合的第二道保险） |
| `ACC_NOT_A_MEMBER` | 操作人在这个家庭里没有状态正常的成员关系（同上，接口层是 404） |
| `ACC_ADMIN_CANNOT_LEAVE` | 管理员退出家庭（BR-04） |
| `ACC_ADMIN_CANNOT_BE_REMOVED` | 移除管理员，包括管理员移除自己 |
| `ACC_ADMIN_TRANSFER_LAST_MEMBER` | 家庭只有一位成员时转让 |
| `ACC_ADMIN_TRANSFER_TARGET_INVALID` | 接任的不是本家庭里状态正常的成员 |
| `ACC_PROFILE_LIMIT_EXCEEDED` | 家庭已有 20 个档案时新增，或者加入时新建 |
| `ACC_PROFILE_NOT_BINDABLE` | 要绑定的档案不是本家庭的、已经绑定、或者已归档 |
| `ACC_PROFILE_IN_USE` | 归档一个绑定中的档案；删除一个绑定中的或者名下有交易的档案 |
| `ACC_DISSOLVE_NAME_MISMATCH` | 解散时输入的家庭名称不对 |

`bookkeeping` 的 `TransactionErrorCode` 加 `TXN_MEMBER_PROFILE_NOT_USABLE`（422）。

### 2.6 认证、授权和跨站请求伪造

- 都要登录（安全设计 4.2 节的默认拒绝）。处在“必须先改密码”状态的用户照旧只放行三个接口，新接口自然被 `PasswordChangeRequiredFilter` 拦下。
- 写接口按方法过同源校验（`SameOriginRequestFilter`），新接口不用另配。
- `POST /api/v1/invitations/accept` 和 `POST /api/v1/invitations/check` 过限流（`RateLimitFilter`），共用一个限流器：按客户端地址每分钟 `app.security.rate-limit.join-per-minute` 次，超了是 429 带 `Retry-After`。`check` 不改数据，但对有效的码会返回家庭名称和档案的姓名，不限流的话可以当猜码的探针（决策 13）。

### 2.7 每个接口的权限和账本隔离

| 接口 | 怎么校验权限 | 怎么保证不跨账本、不跨家庭 |
|---|---|---|
| `POST /families` | 已登录；用户没有状态正常的成员关系 | 新建的家庭只和当前的用户关联 |
| `/families/current/**` | 服务端按当前的用户找家庭：没有状态正常的成员关系是 404；再按 `myRole` 判管理员（不是管理员是 403） | 路径里没有家庭的标识，请求只能作用在自己的家庭；路径里的 `membershipId`、`profileId` 不在这个家庭时是 404 |
| `POST /invitations/check`、`accept` | 已登录 | 凭邀请码找到邀请，邀请带着家庭；接受时锁的是那个家庭的行，成员关系只能加到邀请所属的家庭 |
| `GET /ledgers`、账本下的全部接口 | 照旧经 `LedgerAccessService`（家庭账本的角色现在能解析出来） | 照旧：账本的标识在路径里，仓储的每个查询都带它 |
| 交易里的 `memberProfileId` | 账本的权限照旧 | `MemberProfileAccess` 核对档案属于这个账本的家庭：按账本的标识找到它的家庭（`LedgerService.getLedger`），再比对档案的 `familyId` |

需求 26 写的是“没有家庭的用户和别的家庭的成员……都是 403”。家庭的接口路径里没有家庭的标识，这两类人指不到别人的家庭：没有家庭的用户得到 404（他自己的“当前家庭”不存在），别的家庭的成员只能看到自己的家庭。所以家庭的接口按 404 和 403 的这张表验收，响应里同样没有任何数据；需求 26 的措辞随文档同步更正（第 6 章）。账本下的接口照旧是 403。

## 3. 数据

### 3.1 迁移文件

| 文件 | 做什么 |
|---|---|
| `V0013__create_families.sql` | 建 `families`、`family_memberships`、`invitations`、`member_profiles` 四张表和索引；给 `ledgers.family_id` 补外键（F-001 留下的） |
| `V0014__add_member_profile_to_transactions.sql` | `transactions` 加 `member_profile_id`（可空）和外键、索引 |
| `V0015__widen_audit_actions.sql` | 放宽 `ck_audit_logs_action`：删掉旧的约束，按新的取值重建 |

已经合并的迁移不改，只追加。没有预置数据。每个文件开头照 `V0010` 的写法加注释，写明属于 F-004（数据库规范 5.4）。

### 3.2 各表

列名、主键、时间列照数据库规范（`uuid` 主键、UUIDv7；每张表 `created_at`、`updated_at`；业务数据另有 `created_by`，列序照现有的表：标识、业务列、创建人、两个时间）。状态用 `text` 加 `CHECK`（数据模型 3.8 节）；外键的列都有索引（数据库规范 6.1）；唯一性用约束或带条件的唯一索引表达（6.4）。四张新表的 DDL 如下。`SchemaMatchesDesignMigrationTest` 的清单、`expected-columns.csv`、`expected-indexes.csv`、`EXPECTED_FOREIGN_KEYS` 照这份 SQL 登记（张数从十三张变十七张）。

`V0013__create_families.sql`：

```sql
CREATE TABLE families (
    id          uuid         PRIMARY KEY,
    name        varchar(20)  NOT NULL,
    avatar      varchar(64)  NOT NULL,
    status      text         NOT NULL,
    created_by  uuid         NOT NULL,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_families_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_families_status CHECK (status IN ('ACTIVE', 'DISSOLVED')),
    CONSTRAINT ck_families_name CHECK (char_length(name) BETWEEN 2 AND 20)
);
CREATE INDEX ix_families_created_by ON families (created_by);

CREATE TABLE family_memberships (
    id           uuid         PRIMARY KEY,
    family_id    uuid         NOT NULL,
    user_id      uuid         NOT NULL,
    role         text         NOT NULL,
    status       text         NOT NULL,
    join_method  text         NOT NULL,
    joined_at    timestamptz  NOT NULL,
    left_at      timestamptz,
    left_reason  text,
    created_by   uuid         NOT NULL,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT fk_family_memberships_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_family_memberships_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_family_memberships_role CHECK (role IN ('ADMIN', 'MEMBER', 'READ_ONLY')),
    CONSTRAINT ck_family_memberships_status CHECK (status IN ('ACTIVE', 'LEFT', 'REMOVED')),
    CONSTRAINT ck_family_memberships_join_method CHECK (join_method IN ('CREATED', 'INVITED')),
    CONSTRAINT ck_family_memberships_left CHECK (
        (status = 'ACTIVE' AND left_at IS NULL AND left_reason IS NULL)
        OR (status <> 'ACTIVE' AND left_at IS NOT NULL
            AND left_reason IN ('VOLUNTARY', 'REMOVED', 'DISSOLVED')))
);
-- 按家庭取成员（成员列表、聚合加载）和外键 fk_family_memberships_family_id
CREATE INDEX ix_family_memberships_family_id ON family_memberships (family_id, status);
-- 按用户找状态正常的成员关系（ledger 的端口、BR-01 的兜底）：一个用户同时最多一条
CREATE UNIQUE INDEX ux_family_memberships_active_user ON family_memberships (user_id)
    WHERE status = 'ACTIVE';
-- 已结束的记录按用户查（不在本 feature 的页面上，给外键 fk_family_memberships_user_id 和以后的“加入过哪些家庭”）
CREATE INDEX ix_family_memberships_user_id ON family_memberships (user_id);

CREATE TABLE invitations (
    id          uuid         PRIMARY KEY,
    family_id   uuid         NOT NULL,
    code        varchar(8)   NOT NULL,
    status      text         NOT NULL,
    created_by  uuid         NOT NULL,
    expires_at  timestamptz  NOT NULL,
    used_by     uuid,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_invitations_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_invitations_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_invitations_used_by FOREIGN KEY (used_by) REFERENCES users (id),
    CONSTRAINT ux_invitations_code UNIQUE (code),
    CONSTRAINT ck_invitations_status CHECK (status IN ('ACTIVE', 'USED', 'INVALID')),
    CONSTRAINT ck_invitations_code CHECK (code ~ '^[2-9A-HJ-NP-Z]{8}$'),
    CONSTRAINT ck_invitations_used CHECK ((status = 'USED') = (used_by IS NOT NULL))
);
-- 按邀请码找邀请（接受邀请）：ux_invitations_code
-- 按家庭取邀请（聚合加载）和外键 fk_invitations_family_id
CREATE INDEX ix_invitations_family_id ON invitations (family_id, status);
-- 同一家庭同时只有一个有效邀请（ACC-R02 的兜底）
CREATE UNIQUE INDEX ux_invitations_family_active ON invitations (family_id)
    WHERE status = 'ACTIVE';
CREATE INDEX ix_invitations_created_by ON invitations (created_by);
CREATE INDEX ix_invitations_used_by ON invitations (used_by);

CREATE TABLE member_profiles (
    id             uuid         PRIMARY KEY,
    family_id      uuid         NOT NULL,
    name           varchar(20)  NOT NULL,
    relationship   text         NOT NULL,
    birth_date     date,
    membership_id  uuid,
    status         text         NOT NULL,
    created_by     uuid         NOT NULL,
    created_at     timestamptz  NOT NULL,
    updated_at     timestamptz  NOT NULL,
    CONSTRAINT fk_member_profiles_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_member_profiles_membership_id FOREIGN KEY (membership_id) REFERENCES family_memberships (id),
    CONSTRAINT fk_member_profiles_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_member_profiles_relationship CHECK (relationship IN
        ('SELF', 'SPOUSE', 'CHILD', 'PARENT', 'SIBLING', 'OTHER')),
    CONSTRAINT ck_member_profiles_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_member_profiles_name CHECK (char_length(name) BETWEEN 1 AND 20)
);
-- 按家庭取档案（记账的成员选择、成员列表）和外键 fk_member_profiles_family_id
CREATE INDEX ix_member_profiles_family_id ON member_profiles (family_id, status);
-- 一个成员最多绑定一个档案（BR-03）；非空的 membership_id 都在里面，外键 fk_member_profiles_membership_id 也用它
CREATE UNIQUE INDEX ux_member_profiles_membership ON member_profiles (membership_id)
    WHERE membership_id IS NOT NULL;
CREATE INDEX ix_member_profiles_created_by ON member_profiles (created_by);

-- F-001 建表时留给 F-004 的外键（设计 V0006 的注释）
ALTER TABLE ledgers
    ADD CONSTRAINT fk_ledgers_family_id FOREIGN KEY (family_id) REFERENCES families (id);
-- ux_ledgers_family_id_active 是带条件的；按家庭找账本走它，这里的外键索引给 fk_ledgers_family_id
CREATE INDEX ix_ledgers_family_id ON ledgers (family_id);
```

说明：家庭的名称不唯一；`member_profiles.membership_id` 指向 `family_memberships`（聚合之间按标识引用，外键只保证被引用的对象存在）；`invitations.code` 在全部家庭的邀请里唯一；`ux_invitations_family_active` 是带条件的唯一索引，所以生成邀请要分两步保存（1.2 节）。`family_memberships`、`invitations` 是 `Family` 聚合的内部实体，数据模型 3.7.1 节说从表不单独记 `created_by`；这两张表例外，因为每一行的操作人不是聚合根，而是不同的成员（加入的人、生成邀请的管理员），有审计上的含义。

`V0014__add_member_profile_to_transactions.sql`：

```sql
ALTER TABLE transactions ADD COLUMN member_profile_id uuid;
ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_member_profile FOREIGN KEY (member_profile_id) REFERENCES member_profiles (id);
-- 按成员档案找流水（成员筛选、删除档案之前核“名下有没有交易”）
CREATE INDEX ix_transactions_member_profile_id ON transactions (member_profile_id);
```

个人账本的流水这一列永远是空。复合外键做不了（档案不带账本的标识，它属于家庭），同家庭的核对放在应用层（2.7 节）。`ck_transactions_by_type` 等现有的约束不动。

`V0015__widen_audit_actions.sql`：

```sql
ALTER TABLE audit_logs DROP CONSTRAINT ck_audit_logs_action;
ALTER TABLE audit_logs ADD CONSTRAINT ck_audit_logs_action CHECK (action IN
    ('LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGOUT', 'PASSWORD_CHANGE', 'PASSWORD_RESET_BY_OPERATOR',
     'FAMILY_INVITATION_CREATED', 'FAMILY_MEMBER_JOINED', 'FAMILY_MEMBER_REMOVED',
     'FAMILY_ADMIN_TRANSFERRED', 'FAMILY_DISSOLVED'));
```

已经合并的迁移不改，只追加这三个文件。没有预置数据。

### 3.3 清数据

解散家庭时按账本物理删除，次序：`transactions`（含已删除还没清除的）→ `accounts` → `categories` → `tags`，然后删这个家庭的全部 `member_profiles`，账本置为已删除。`families`、`family_memberships`、`invitations` 的行保留（状态已改），审计日志另记一条。

## 4. 页面与交互

### 4.1 路由

| 路由 | 内容 | 登录 |
|---|---|---|
| `/family` | 家庭页 | 要登录。没有家庭的用户看到“创建家庭”和“凭邀请码加入”；有家庭的看到家庭信息、成员、邀请（只有管理员）、成员档案、退出或解散 |
| `/join?code=…` | 加入页：查看邀请 → 选档案 → 加入 | 要登录。没登录的转去登录或注册，之后带着邀请码回到这一页：`proxy.ts` 写进 `x-pathname` 的改成路径加查询串（现在只有路径，回跳会丢掉 `code`），登录页已经支持的 `next` 参数就能带回 `/join?code=…`（带查询串之后，`lib/auth.ts` 里改密码页的守卫只比较 `?` 之前的路径，不然会无限重定向——Task 12 评审的修正）；注册页和注册表单的 `next` 随本 feature 补上（4.7 节） |
| 页头 | 账本的切换器（有家庭账本时出现） | — |

导航加一项“家庭”（`AppShell` 的 `NAV_ITEMS`，排在“分类与标签”之后、“设置”之前）。

### 4.2 家庭页：没有家庭时

两张卡片：

- **创建家庭**：家庭名称（2 到 20 个字）、头像（从内置的图标集里选，选填，不选用系统默认头像）、“创建”按钮。名称空或超长时在输入框旁边提示；已属于家庭的错误（`ACC_ALREADY_IN_FAMILY`）显示在表单上方并刷新页面。创建成功后刷新页面：当前账本已经切到家庭账本，页头变成切换器。
- **凭邀请码加入**：邀请码的输入框（8 位，输入时不区分大小写，中间可以带连字符）和“查看邀请”按钮。点按钮转到 `/join?code=…`。没有填时提示。

### 4.3 家庭页：有家庭时

从上到下五块，数据由服务端组件取（`GET /families/current`、`GET …/memberships`、`GET …/member-profiles?includeArchived=true`；管理员另取 `GET …/invitations/active`），每块里的动作是客户端组件，做完一个动作就 `router.refresh()`：

1. **家庭信息**：头像、名称、“我是管理员/成员”、成员 N/10、档案 M/20。管理员有“编辑”（改名称和头像，规则同创建）。
2. **成员**：每一行是档案的姓名、昵称（用户名）、角色、加入时间。管理员在非管理员的行上有“移除”，点了先弹确认框。
3. **邀请**（只有管理员看到）：
   - 没有有效邀请：说明文字和“生成邀请”按钮。家庭已满 10 人时按钮不能点，旁边写明原因。
   - 有有效邀请：邀请码（4 位一组显示，如 `ABCD-EFGH`）、“复制邀请码”；邀请链接、“复制链接”；二维码（256 像素的方块，旁边写“扫码打开邀请链接”）；有效期至（`YYYY-MM-DD HH:mm`）；“重新生成”按钮，点了先弹确认框（旧的邀请随之失效）。复制失败（浏览器不支持或拒绝了剪贴板）时提示“请手动复制”，码和链接仍然显示着。
4. **成员档案**：状态正常的档案每一行是姓名、与本人关系、出生日期、绑定的成员（昵称）、状态，行上有“编辑”“归档”“删除”（删除先弹确认框）；已归档的折成一栏，每一行有“编辑”“取消归档”“删除”。“新增档案”在列表上方，表单是姓名、与本人关系（默认“其他”）、出生日期（选填）。
5. **退出与解散**：非管理员的成员看到“退出家庭”（先弹确认框，写明会失去家庭账本的访问权、留下的流水保留）。管理员看到“转让管理员”（从状态正常的成员里选一个人，确认）和“解散家庭”（输入家庭名称后才能确认；确认框写明家庭账本的数据将全部删除、无法恢复）。

主动退出和解散成功之后，页面先把当前账本切到个人账本（`selectCurrentLedger`）再刷新，这样自己刚做的操作不会触发 4.6 节的提示；被移除的人靠那个提示。

各种状态：动作进行中按钮不能点（`useFormSubmit` 的护栏）；动作失败时把接口给的说明显示在表单或动作旁边（403 的“没有权限做这个操作”、422 的各种原因）；离开、被移除、解散之后刷新页面，页面变成“没有家庭”的形态，页头的切换器消失，当前账本是个人账本。

### 4.4 加入页

1. 读地址里的 `code`（规范化：去空白、转大写、去连字符）。没有 `code` 时提示“邀请码不能为空”，并给“去家庭页”的链接。
2. 调 `POST /invitations/check`。不通过时显示原因：邀请无效（“邀请已过期或已失效，请联系管理员重新生成”）、已在别的家庭（“请先退出当前家庭”）、家庭已满；并给“去家庭页”的链接。
3. 通过时显示家庭名称和有效期至，下面二选一：“绑定已有的档案”（下拉，列出还没有绑定的档案的姓名和与本人关系）或“新建档案”（姓名、与本人关系，默认“其他”）。家庭里没有未绑定的档案时默认选中“新建档案”。
4. 点“加入”调 `POST /invitations/accept`，成功后转到首页：当前账本已经是家庭账本，页头是切换器，提示一次“已加入”加上家庭的名称。

### 4.5 账本的切换器

- 页头现在只显示账本的名称（`AppShell.tsx`，只收到当前账本一个对象）。布局多交给外壳两样：账本的列表（只取 `id`、`name`、`type`，家庭账本带“家庭”的标记）和账本列表里的 `fellBackToPersonal`。列表有两项时页头换成切换器：antd 的 `Select`，选项是各账本的名称，选中项是当前账本；切换器挂在 `key={ledger.id}` 上，账本在另一个标签页或设备上切换之后本页刷新时选中项跟着换（Task 12 评审的修正）。
- 选中另一个：调 `PUT /users/me/current-ledger`，成功后 `router.refresh()`，页面上的数据整体换成新账本的；失败时提示，选中项退回原来的。
- 只有一项时保持现在的样子。切换会刷新整页的数据，页面上没保存的表单内容会丢，M1 不做提醒。

### 4.6 回退到个人账本时的提示

布局把账本列表里的 `fellBackToPersonal` 交给外壳（4.5 节）。外壳里的 `ShellLedgerSync` 在每次导航（跨路由的、只改查询串的）和整页加载之后，客户端取一次账本列表（`GET /api/v1/ledgers`），返回的 `currentLedgerId` 和上下文里的当前账本不一致时 `router.refresh()` 一次——布局重新取数，页头按新的账本渲染，`LedgerFallbackNotice` 照旧盯着布局交来的标志弹一次提示“家庭账本已无法访问，已切换到个人账本”，并调 `PUT /users/me/current-ledger` 把记住的账本改成个人账本（这一步失败不重试，下次加载属性还是真，会再提示一次）。要客户端取数比较的原因：站内导航只重新渲染页面段，布局段跨导航复用、不重新取数，被移除的成员已经停在应用里时布局交来的 `fellBackToPersonal` 不会变，光盯属性盯不到；用 `useRef` 记“这一轮已经刷过”，刷新之后上下文更新成一致时复位，刷新解决不了的不一致不再调第二次（防循环）；取数失败忽略，下一次导航再核。用户直接刷新页面时属性本来就是真，同样提示一次；另一个标签页里切换账本、页头不更新的情形也靠这次核对（Task 12b）。

### 4.7 交易页面跟着变

- **当前账本的类型**：`features/ledger/server-api.ts` 加 `currentLedger()`，返回当前账本那一项；页面按它的 `type` 决定要不要成员这一项。
- **记一笔页、转账页、详情页**：当前账本是家庭账本时多取一个 `GET /families/current/member-profiles`（记一笔页和转账页只要状态正常的；详情页带 `includeArchived=true`，编辑时这一笔的档案已归档也要留着），交给表单；个人账本不取。
- **记一笔的表单**（`RecordTransactionForm`）：拿到成员档案时显示“成员”下拉（状态正常的档案，按姓名的拼音排：`Intl.Collator("zh-CN")`，和决策 17 的标签一个口径），预选 `defaults.memberProfileId`（不在选项里就不预选），必选；个人账本没有这一项。提交时带 `memberProfileId`。
- **转账的表单**：不变（成员由接口定）。
- **编辑流水的表单**（`TransactionForm`）：同记一笔；这一笔的档案已归档时，选项里保留它并注明“已归档”（照已归档账户的做法）。
- **详情**（`TransactionDetail`）：上面的事实里多一行“成员”（档案的姓名）；个人账本里不显示这一行。
- **流水列表**（`TransactionList`）：家庭账本里每行多显示成员的姓名（账户之后）。地址栏多一个可重复的参数 `member`；`readSearch`、`toApiQuery`、`toHref`、`hasUserFilter` 各加一项。
- **筛选栏**（`TransactionFilters`）：拿到成员档案的选项时显示“成员”多选，状态正常的在前、已归档的在后并注明“已归档”，各自按姓名的拼音排；个人账本没有这一项。流水页在家庭账本下多取 `member-profiles?includeArchived=true`。
- 登录页的“注册”链接、注册页和注册表单补上 `next`（照登录表单的做法，`safeNextPath`）：现在注册之后一律回首页，没注册的被邀请人就回不到加入页了。

### 4.8 首页

账本类型的中文名补上“家庭账本”（`LEDGER_TYPE_NAMES`）；家庭账本的首页在类型后面加一句“全体成员可见”。现在的测试断言 `FAMILY` 原样显示代码，要改。

### 4.9 数据怎么取、怎么改

- 服务端取数：`src/features/family/server-api.ts`（`import "server-only"`，照 `features/ledger/server-api.ts` 的写法，按请求缓存）：`getCurrentFamily()`——404 时返回空，不抛。
- 客户端：`src/features/family/api.ts` 调 2.1 到 2.3 节的全部接口；账本的切换用已有的 `selectCurrentLedger`。
- 类型：`types.gen.ts` 由 `pnpm gen:api` 从 `openapi.json` 重新生成，不手写。
- 测试：组件测试照 F-003 的样式（接口模块用 `vi.mock` 换成替身，夹具在 `test-fixtures.ts`）；页面的服务端测试照 `(app)/layout.test.tsx` 的样式。

## 5. 横切的技术事项

- **接口文档和契约清单**：每加完一组接口就重新导出 `openapi.json`、更新 `OpenApiContractTest` 的端点清单（F-003 执行时的调整：不这样做，中间任务的全量检查一直是红的）。
- **迁移**：`V0013` 到 `V0015`，各有 `FlywayMigrationTest` 风格的测试（照 `LedgersMigrationTest`、`TagsMigrationTest`：表、列、约束在迁移之后真的存在；`ledgers.family_id` 的外键；`audit_logs` 的新旧动作都写得进去、别的写不进去）。迁移的条数核对不写死条数：FAM-D01 收口成核对正式目录的版本从 `0001` 起连续、没有空洞，另加“版本清单不为空”的断言（Task 4）。
- **写死清单的测试**：`SchemaMatchesDesignMigrationTest`（`BUSINESS_TABLES`、`TABLE_LIST`、`EXPECTED_FOREIGN_KEYS`、`expected-columns.csv`、`expected-indexes.csv`、注释里的“十三张”）要登记四张新表、交易的新列和新的索引、外键；`OpenApiContractTest` 的端点清单从 33 个加到 51 个（家庭 10、邀请 2、成员档案 6），`@DisplayName` 里的数量跟着改。
- **覆盖率**：`family.domain` 下的类同样要过“每个有分支的领域类不低于 90%”的门槛。
- **限流的环境变量**：`APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE`，部署文档的环境变量清单补一行（只有键名）。
- **审计日志的 `target`**：`varchar(64)`，家庭的标识是 36 个字符，放得下。

- **端到端的注册预算**（决策 16）：新的 `family.spec.ts` 是一个串行分组，`beforeAll` 里经接口注册两个人（管理员、成员），三条用例共用。PR 冒烟多一条（8 次变 10 次，带重试最坏 17 次，不变）；合并后的全量从 11 次变 13 次。串行分组失败后整组重跑，`beforeAll` 每重跑一遍就再注册一遍（Task 17 用一次故意失败的运行实证过）。预算按两个串行分组（`categories-and-search.spec.ts`、`family.spec.ts`）统一算：三条用例先后各失败一次时分组最多各跑四遍，分别多 3 次和 6 次，合并后的全量带重试最坏 29 次，超过现在调到的 20。所以把持续集成里注册限流的阈值从 20 调到 30，同时把各处注释（`ci.yml`、`playwright.config.ts`、各 spec 和支撑文件的文件头）的预算改成一致的说法。查看和接受邀请的限流一轮里够用（最多七八次），但分组整组重跑时两遍的 12 次落进同一个 60 秒窗口、超过默认的 10；全量一轮 15 到 18 次登录带重试也没有余量——持续集成的环境把这两个限流分别调到 30 和 60（`ci.yml` 的 `.env.ci`，Task 17）。
- **集成测试里的限流**：`accept` 的用例照 `LoginIntegrationTest` 的做法，用例之间把 `TestClock` 拨过一个窗口，不让同一个 Spring 上下文里的用例互相挤占额度。
- **端到端的用例**：`E2E-18`（`@smoke`）创建家庭、登记档案、生成邀请，另一个账号在没登录的浏览器里打开邀请链接、登录之后回到加入页、绑定档案加入，页头出现切换器，成员退出后切换器消失；`E2E-19` 成员再次加入后在家庭账本里记一笔带成员的流水，管理员按成员筛选找到它，管理员移除成员，成员下一次操作时提示并切回个人账本；`E2E-20` 成员第三次加入，管理员转让、原管理员退出，新管理员输入名称解散，两个人的账本列表只剩个人账本。
- **造数的夹具**：后端的 `newLedger()` 和前端的 `aLedger` 缺省都是个人账本，照旧不动；家庭账本的夹具另加（`aFamilyLedger`、`aFamily`、`aMemberProfile`）。`TransactionsMigrationTest` 里写死的“迁移 1 到 10”改成按目录里的迁移数核对（F-002 遗留的写法，这次迁移到 15 了）。
- **现有测试里跟着改的**：`AppShell.test.tsx` 里“页头有产品名、五个导航项和账本的名称”的断言改成六个；`LedgerOverview` 的测试里 `FAMILY` 原样显示代码的断言改成“家庭账本”；`LedgerAccessServiceTest`、`LedgerSelectionServiceTest`、`LedgerEndpointsIntegrationTest` 补家庭账本的部分。
- **编排和 compose**：`deploy/compose.yaml` 照注册限流的那一行把 `APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE` 传给接口服务（默认 10）。

## 6. 对全局设计的影响

下面是技术文档和规范要跟着改的地方。它们是已确认的文档，产品负责人已于 2026-12-28 随技术设计同意这份清单（见[设计评审](评审.md)），随这个 feature 的文档同步任务一起改，改动记入问题与澄清记录。

| 文档 | 改什么 |
|---|---|
| 接口契约 | 2.3 节路径表补一行：当前用户的家庭 `/api/v1/families/current/…`、邀请的查看和接受 `/api/v1/invitations/…`，权限在 `family` 模块按成员关系校验（决策 04）；第 3 章补 F-004 的接口（家庭 10 个、邀请 2 个、成员档案 6 个；账本列表和交易的几个接口加了字段和参数），指向 F-004 技术设计的第 2 章；第 5 章登记 F-004；2.2 节“乐观锁”一行改成：资金账户、交易和分类都用行锁、不加 `version`，家庭账本下的交易也不加（F-004 的决策 10） |
| 数据模型 | 3.9 节写明家庭账本的评估结论（交易不加 `version`，理由见 F-004 的决策 10）；3.4 节“不带 `ledger_id` 的表”核对后不变；第 4 章的对照表核对后不变（四张表都已登记）；第 5 章登记 F-004（`families`、`family_memberships`、`invitations`、`member_profiles`、`ledgers`、`transactions`、`audit_logs`） |
| 总体架构 | 3.3 节 `family` 的职责写明到 F-004 为止已经实现的部分；3.5 节的聚合划分核对后不变；3.7 节“记一笔”的走法补“核对成员档案”一步；横切组件里登记 `shared.domain.BusinessDates`、`shared.api.ClientRequests` 和 `shared.application.ClientInfo` |
| 安全设计 | 4.1 节补一句：家庭相关的接口在 `family` 模块按成员关系判，账本的权限仍只经 `LedgerAccessService`；第 10 章审计日志的动作补五个；第 11 章限流补“查看和接受邀请” |
| 部署架构 | 4.1 节的环境变量清单补 `APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE`（只有键名和默认值）；注册限流那一行里“持续集成里是 20”改成 30（决策 16） |
| 问题与澄清记录 | 新增一条：6 个产品规则的决定、29 项默认处理和这份清单的确认 |
| F-004 需求规格（已通过） | 验收 26 的“都是 403”改成：账本下的接口是 403；家庭的接口路径里没有家庭的标识，没有家庭的用户是 404、别的家庭的成员只能看到自己的家庭，响应里都没有本家庭的数据（决策 04） |
| 功能规格总览（产品规格，已确认） | 3.2 节家庭成员的状态图：`已退出 → 正常`、`已移除 → 正常` 两条边加注“再次加入是新增一条记录，已结束的记录不再变”（决策 05）。升到 v0.3 |
| 数据库规范 | 2.1 节示例里的表名 `family_members` 改成 `family_memberships`（和数据模型第 4 章登记的一致） |
| 接口设计（规范） | 5.3 节的模块码清单补 `CAT`、`TAG`（F-003 的分类和标签接口已经在用，清单里没有）；家庭规则的错误码按清单里已有的 `ACC` 编号，不加新的模块码（决策 18） |
| 账号、家庭与账本（产品规格，已确认） | 更正的提案，共 6 处，每处一句话：FS-ACC-04 异常第 4 条“创建人已离开家庭”改成“生成邀请的管理员不再是这个家庭的管理员（转让、退出、被移除）”；2.4 节“与本人关系”的说明补“以家庭的创建人为准，创建人转让或退出后不变”；FS-ACC-09 第 3 步补“确认后立即删除，不走交易删除的 30 天保留”；FS-ACC-08 的处理逻辑补“移除成员时，当前有效的邀请变为已失效”；FS-ACC-06 的异常补“不提供手动解绑，成员离开是唯一的解绑途径”；2.3 节家庭成员的说明补“再次加入时新增一条记录”。升到 v0.3 |
| 两个代码库的 README、`CLAUDE.md` | 模块清单（`family`）、目录、页面、导航、迁移的编号跟着实现更新 |

F-003 留给产品负责人定的几件事里，改规范和文档的这几件（他已随本设计确认）放进同一份清单，都是“把文档改成和实现或者和决定一致”，全表在 F-003 测试与验收第 3 节：

| 文档 | 改什么 |
|---|---|
| 代码规范（服务端部分） | 3.5 第 5 条、3.6 第 2 条：接口层的入参是 `XxxRequest`、不碰领域模型，例外是领域里的枚举和名单上的值对象（现在只有 `TransactionFilter`），照 `ArchitectureRules` 现在的实现写；`ArchitectureRules` 里“暂定、等用户确认”的注释同时去掉（F-003 遗留第 2 条） |
| 代码规范（服务端部分） | 请求对象里可选的布尔用包装的 `Boolean`：Jackson 3 对基本类型的字段遇到 `null` 会报 400（F-003 遗留第 3 条） |
| 代码规范 4.3、`CLAUDE.md` | 被服务端的页面直接引用、用了 antd 的组件必须标 `"use client"`，原因和例子照 `TransactionTotals.tsx` 的注释（F-003 遗留第 14 条） |
| F-003 的技术设计 | 2.2 节补标签列表的排序（拼音序，决策 17）；1.2 节 `checkParent` 补“父分类须是状态正常的分类”（决策 17）；流水页两个日期都清空、又没勾“全部日期”时按全部日期算（决策 17） |
| F-001、F-002 的文档 | F-001 测试与验收第 36 行的 E2E-09 应为 E2E-10；F-002 的用例 WEB-U11 标明已由 WEB-U28 接替；F-002 测试与验收的遗留问题表里 F-003 已处理的第 1、2、3、7、8、9 条和第 10 条的一半标成已处理（F-003 遗留第 15 条） |
| `services/api/README.md`、`docs/technical/README.md` | 功能范围表里模块 13 的服务端职责补上标签（F-003 遗留第 15 条）；文档一览里的版本号：F-003 遗留下来的落后（《总体架构》《数据模型》《接口契约》）和这次 F-004 自己升的（《接口契约》《数据模型》《总体架构》《安全设计》《部署架构》） |

没有涉及接口的删除；账本列表和交易的几个接口只加字段和参数，不改已有的名字。迁移只追加三个文件。

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.2 | 2026-12-28 | 设计评审通过后按评审补：2.5 节的错误码表补 `ACC_ALREADY_MEMBER`（问题 34） |
| v0.3 | 2026-12-29 | 执行中发现、属于设计细节的更正（见[执行记录](../execution/README.md)，一行一条）：FAM-D01 收口成核对“版本从 `0001` 起连续、没有空洞”，不写死迁移条数（Task 4）；`Family.issueInvitation` 拆成 `beginInvitationIssue`、`completeInvitationIssue`，应用服务在两步之间刷新（Task 8）；`accept` 的次序是先存家庭再绑档案（外键 `fk_member_profiles_membership_id`，Task 8）；编辑转账时成员取操作人（编辑的人）绑定的档案（Task 9）；契约里可空的对象引用写成 `anyOf` 两支（Task 12a，决策 19）；`x-pathname` 带查询串之后改密码页的守卫只比路径部分、切换器挂在 `key={ledger.id}` 上（Task 12）；4.6 节的机制改成外壳里的 `ShellLedgerSync` 每次导航之后客户端取账本列表比较、不一致 `router.refresh()` 一次——站内导航时布局不重新取数，原来说的“盯属性变化”不成立（Task 12b）；第 5 章的注册预算统一成两个串行分组、全量带重试最坏 29 次（Task 17），邀请和登录的限流在持续集成的环境分别调到 30 和 60；第 6 章清单里“问题与澄清记录”那一行的默认处理是 29 项，不是 30 项（Task 18 数出来的） |
