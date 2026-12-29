package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRole;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerAccessDeniedException;
import io.github.cwowhappy.familyfinance.ledger.domain.service.PermissionMatrixDomainService;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 账本访问权限的判定。用例是 LGR-U05（设计 1.3；接口设计 4.3、4.4），见 test-cases/个人账本.md； 家庭账本的角色解析是 PER-U01 到
 * PER-U04、PER-U07 （设计 1.4 节；决策 02），见 test-cases/账本与权限.md。
 *
 * <p>仓储用替身，不连数据库：P 属于 zhang，Q 属于 li，F1 的家庭账本归属 F1，R 不存在。 端口（{@link FamilyMembershipQuery}）用 Mockito
 * 的替身： zhang 在 F1 是管理员，li 是成员，wang 没有家庭（替身的默认返回空）。
 */
class LedgerAccessServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final UUID ZHANG = UUID.randomUUID();

  private static final UUID LI = UUID.randomUUID();

  /** 没有家庭的人。 */
  private static final UUID WANG = UUID.randomUUID();

  /** zhang 是管理员、li 是成员的家庭 F1（“张家”）。 */
  private static final UUID F1 = UUID.randomUUID();

  /** zhang 的个人账本 P。 */
  private UUID p;

  /** li 的个人账本 Q。 */
  private UUID q;

  /** F1 的家庭账本。 */
  private UUID familyLedger;

  /** 不存在的账本 R。 */
  private UUID r;

  private LedgerAccessService service;

  private StubLedgerRepository ledgers;

  private final FamilyMembershipQuery familyMemberships = mock(FamilyMembershipQuery.class);

  @BeforeEach
  void setUp() {
    ledgers = new StubLedgerRepository();
    p = ledgers.putPersonal(UUID.randomUUID(), ZHANG);
    q = ledgers.putPersonal(UUID.randomUUID(), LI);
    familyLedger = ledgers.putFamily(UUID.randomUUID(), F1);
    r = UUID.randomUUID();
    // zhang 是 F1 的管理员，li 是成员；wang 没有家庭——替身对没替的返回空
    when(familyMemberships.activeMembershipOf(ZHANG))
        .thenReturn(Optional.of(new ActiveFamilyMembership(F1, FamilyRoleView.ADMIN)));
    when(familyMemberships.activeMembershipOf(LI))
        .thenReturn(Optional.of(new ActiveFamilyMembership(F1, FamilyRoleView.MEMBER)));
    service =
        new LedgerAccessService(ledgers, new PermissionMatrixDomainService(), familyMemberships);
  }

  @Test
  @DisplayName("所有者访问自己的账本通过（GR-02）")
  void ownerPasses() {
    // LGR-U05：(zhang, P, READ)、(li, Q, READ)、(zhang, P, MANAGE_CATEGORY) 都是通过；
    // 个人账本的所有者是 OWNER，所以 MANAGE_CATEGORY 这一档也放行
    assertThatCode(() -> service.requireAccess(ZHANG, p, LedgerPermission.READ))
        .doesNotThrowAnyException();
    assertThatCode(() -> service.requireAccess(LI, q, LedgerPermission.READ))
        .doesNotThrowAnyException();
    assertThatCode(() -> service.requireAccess(ZHANG, p, LedgerPermission.MANAGE_CATEGORY))
        .doesNotThrowAnyException();
    // 不抛异常的判定和 requireAccess 是同一个口径
    assertThat(service.canAccess(ZHANG, p, LedgerPermission.READ)).isTrue();
    assertThat(service.canAccess(LI, q, LedgerPermission.READ)).isTrue();
    assertThat(service.canAccess(ZHANG, p, LedgerPermission.MANAGE_CATEGORY)).isTrue();
  }

  @Test
  @DisplayName("别人的账本和不存在的账本抛同一个异常，说明也一样，不泄露账本是否存在（GR-03）")
  void othersLedgerAndUnknownLedgerRaiseTheSameException() {
    // LGR-U05：(zhang, Q, READ) 和 (zhang, R, READ) 都抛 LedgerAccessDeniedException，
    // 说明都是同一句“没有权限做这个操作”，从响应上看不出账本是否存在
    assertThatThrownBy(() -> service.requireAccess(ZHANG, q, LedgerPermission.READ))
        .isInstanceOf(LedgerAccessDeniedException.class)
        .hasMessage("没有权限做这个操作");
    assertThatThrownBy(() -> service.requireAccess(ZHANG, r, LedgerPermission.READ))
        .isInstanceOf(LedgerAccessDeniedException.class)
        .hasMessage("没有权限做这个操作");
    // 查询的判定同样分不出这两种情况：都是“没有”
    assertThat(service.canAccess(ZHANG, q, LedgerPermission.READ)).isFalse();
    assertThat(service.canAccess(ZHANG, r, LedgerPermission.READ)).isFalse();
  }

  @Test
  @DisplayName("角色不够抛异常：个人账本的所有者也没有成员档案的权限（GR-05）")
  void insufficientPermissionRaises() {
    assertThatThrownBy(
            () -> service.requireAccess(ZHANG, p, LedgerPermission.MANAGE_MEMBER_PROFILE))
        .isInstanceOf(LedgerAccessDeniedException.class)
        .hasMessage("没有权限做这个操作");
    assertThat(service.canAccess(ZHANG, p, LedgerPermission.MANAGE_MEMBER_PROFILE)).isFalse();
  }

  @Test
  @DisplayName("没有角色的账本（不存在的、别人的）都访问不了")
  void ledgerWithoutRoleIsNotAccessible() {
    // 没有“角色查询”的公开入口可断言（角色判定收进了权限判定里），直接断言判定的结果：
    // 不存在的账本 R 在判定的空值短路处就是“没有”，别人的账本 Q 上 zhang 没有角色，也是“没有”
    assertThat(service.canAccess(ZHANG, r, LedgerPermission.READ)).isFalse();
    assertThat(service.canAccess(ZHANG, q, LedgerPermission.READ)).isFalse();
  }

  @Test
  @DisplayName("判一次权限只查一次账本：取到的账本直接用来定角色，不回头再查")
  void accessCheckQueriesTheLedgerOnce() {
    service.canAccess(ZHANG, p, LedgerPermission.READ);
    assertThat(ledgers.findByIdCalls()).isEqualTo(1);

    ledgers.resetFindByIdCalls();
    service.requireAccess(ZHANG, p, LedgerPermission.READ);
    assertThat(ledgers.findByIdCalls()).isEqualTo(1);
  }

  @Test
  @DisplayName("家庭账本的角色经端口解析出来之后按矩阵判权限（PER-U01）")
  void familyLedgerPermissionsFollowTheResolvedRole() {
    // PER-U01：zhang 是管理员、li 是成员；管理员的两档全放行，成员除改账本设置外都放行
    record Row(
        String description,
        UUID userId,
        UUID ledgerId,
        LedgerPermission permission,
        boolean expected) {}
    List<Row> rows =
        List.of(
            new Row("管理员读家庭账本", ZHANG, familyLedger, LedgerPermission.READ, true),
            new Row("成员读家庭账本", LI, familyLedger, LedgerPermission.READ, true),
            new Row("成员记一笔", LI, familyLedger, LedgerPermission.RECORD_TRANSACTION, true),
            new Row("成员改流水", LI, familyLedger, LedgerPermission.MODIFY_TRANSACTION, true),
            new Row("成员管资金账户", LI, familyLedger, LedgerPermission.MANAGE_ACCOUNT, true),
            new Row("成员管分类和标签", LI, familyLedger, LedgerPermission.MANAGE_CATEGORY, true),
            new Row("成员管成员档案", LI, familyLedger, LedgerPermission.MANAGE_MEMBER_PROFILE, true),
            new Row("成员改账本设置", LI, familyLedger, LedgerPermission.MANAGE_LEDGER_SETTINGS, false),
            new Row("管理员改账本设置", ZHANG, familyLedger, LedgerPermission.MANAGE_LEDGER_SETTINGS, true),
            new Row("所有者读自己的个人账本", ZHANG, p, LedgerPermission.READ, true),
            new Row("别人读个人账本", LI, p, LedgerPermission.READ, false),
            new Row("没有家庭的人读家庭账本", WANG, familyLedger, LedgerPermission.READ, false),
            new Row("不存在的账本", LI, r, LedgerPermission.READ, false));

    assertThat(rows)
        .allSatisfy(row ->
            assertThat(service.canAccess(row.userId(), row.ledgerId(), row.permission()))
                .as(row.description())
                .isEqualTo(row.expected()));
  }

  @Test
  @DisplayName("账本的状态不是正常的一律没有权限：已删除的家庭账本连成员也读不了（PER-U02）")
  void deletedLedgerGrantsNoAccess() {
    // PER-U02（设计 1.4 节）：解散家庭之后账本是已删除的，这一条是第二道保险
    Ledger deleted = Ledger.createFamily(UUID.randomUUID(), UUID.randomUUID(), F1, "张家", ZHANG, T0);
    deleted.delete(T0.plusSeconds(60));
    ledgers.put(deleted);

    assertThat(service.canAccess(LI, deleted.getId(), LedgerPermission.READ)).isFalse();
  }

  @Test
  @DisplayName("只读成员只能读和看报表（PER-U03）")
  void readOnlyMemberCanOnlyReadAndViewReports() {
    // PER-U03（补充说明第 15 条）：只读的一列 M1 不赋值，映射保留
    when(familyMemberships.activeMembershipOf(LI))
        .thenReturn(Optional.of(new ActiveFamilyMembership(F1, FamilyRoleView.READ_ONLY)));

    assertThat(service.canAccess(LI, familyLedger, LedgerPermission.READ)).isTrue();
    assertThat(service.canAccess(LI, familyLedger, LedgerPermission.RECORD_TRANSACTION)).isFalse();
    assertThat(service.canAccess(LI, familyLedger, LedgerPermission.VIEW_REPORT)).isTrue();
  }

  @Test
  @DisplayName("家庭角色视图和账本角色的取值同名（OWNER 只在账本这一边）")
  void familyRoleViewsAndLedgerRolesShareNames() {
    // roleIn 靠取值的名字把 FamilyRoleView 换成 LedgerRole，名字对不上会抛异常；新增角色时两边同步
    for (FamilyRoleView view : FamilyRoleView.values()) {
      assertThat(LedgerRole.valueOf(view.name())).as(view.name()).isNotNull();
    }
    for (LedgerRole role : LedgerRole.values()) {
      if (role != LedgerRole.OWNER) {
        assertThat(FamilyRoleView.valueOf(role.name())).as(role.name()).isNotNull();
      }
    }
  }

  @Test
  @DisplayName("个人账本的两种结果不变：所有者不能管成员档案、能改账本设置（PER-U04）")
  void personalLedgerRulesAreUnchanged() {
    // PER-U04（决策 02）：个人账本的角色照旧是 OWNER，矩阵的“个人账本”一列不动
    assertThat(service.canAccess(ZHANG, p, LedgerPermission.MANAGE_MEMBER_PROFILE)).isFalse();
    assertThat(service.canAccess(ZHANG, p, LedgerPermission.MANAGE_LEDGER_SETTINGS)).isTrue();
  }

  @Test
  @DisplayName("角色经端口解析：管理员、成员、OWNER、没有家庭各归各位，家庭账本上不是 OWNER（PER-U07）")
  void roleInResolvesThroughThePort() {
    // PER-U07（决策 02）：包内可见的 roleIn 供测试直接调；
    // 家庭账本上解析出的是 ADMIN、MEMBER、空，任何情况下都不是 OWNER
    assertThat(service.roleIn(ledgers.get(familyLedger), ZHANG)).contains(LedgerRole.ADMIN);
    assertThat(service.roleIn(ledgers.get(familyLedger), LI)).contains(LedgerRole.MEMBER);
    assertThat(service.roleIn(ledgers.get(p), ZHANG)).contains(LedgerRole.OWNER);
    assertThat(service.roleIn(ledgers.get(familyLedger), WANG)).isEmpty();
  }

  /** 账本仓储的替身：账本放在内存的表里，findById 记下被调用的次数。 */
  private static final class StubLedgerRepository implements LedgerRepository {

    private final Map<UUID, Ledger> rows = new HashMap<>();

    private int findByIdCalls;

    /** findById 被调用的次数（核对权限判定的查询次数用）。 */
    int findByIdCalls() {
      return findByIdCalls;
    }

    /** 把 findById 的计数清零。 */
    void resetFindByIdCalls() {
      findByIdCalls = 0;
    }

    /** 造一本个人账本放进表里（归属用户就是创建人），返回标识。 */
    UUID putPersonal(UUID id, UUID ownerUserId) {
      rows.put(id, Ledger.createPersonal(id, UUID.randomUUID(), ownerUserId, ownerUserId, T0));
      return id;
    }

    /** 造一本家庭账本放进表里（归属传入的家庭），返回标识。 */
    UUID putFamily(UUID id, UUID familyId) {
      rows.put(
          id, Ledger.createFamily(id, UUID.randomUUID(), familyId, "张家", UUID.randomUUID(), T0));
      return id;
    }

    /** 把一本账本放进表里。 */
    void put(Ledger ledger) {
      rows.put(ledger.getId(), ledger);
    }

    /** 取出账本（断言角色解析用）。 */
    Ledger get(UUID id) {
      return rows.get(id);
    }

    @Override
    public Ledger save(Ledger ledger) {
      rows.put(ledger.getId(), ledger);
      return ledger;
    }

    @Override
    public Optional<Ledger> findById(UUID id) {
      findByIdCalls++;
      return Optional.ofNullable(rows.get(id));
    }

    @Override
    public Optional<Ledger> findForUpdate(UUID id) {
      // 账本设置的排它锁（F-005 设计 1.6 节）：内存替身没有锁，行为同 findById
      return findById(id);
    }

    @Override
    public List<Ledger> findByOwnerUserId(UUID ownerUserId) {
      return rows.values().stream()
          .filter(ledger -> ledger.getOwnerUserId().map(ownerUserId::equals).orElse(false))
          .toList();
    }

    @Override
    public Optional<Ledger> findByFamilyId(UUID familyId) {
      return rows.values().stream()
          .filter(ledger -> ledger.getFamilyId().map(familyId::equals).orElse(false))
          .findFirst();
    }

    @Override
    public List<Ledger> findAllActive() {
      return rows.values().stream()
          .filter(ledger -> ledger.getStatus() == LedgerStatus.ACTIVE)
          .toList();
    }
  }
}
