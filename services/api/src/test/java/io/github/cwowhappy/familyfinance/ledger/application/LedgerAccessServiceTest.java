package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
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
 * 账本访问权限的判定。用例是 LGR-U05（设计 1.3；接口设计 4.3、4.4），见 test-cases/个人账本.md。
 *
 * <p>仓储用替身，不连数据库：P 属于 zhang，Q 属于 li，R 不存在。
 */
class LedgerAccessServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final UUID ZHANG = UUID.randomUUID();

  private static final UUID LI = UUID.randomUUID();

  /** zhang 的个人账本 P。 */
  private UUID p;

  /** li 的个人账本 Q。 */
  private UUID q;

  /** 不存在的账本 R。 */
  private UUID r;

  private LedgerAccessService service;

  private StubLedgerRepository ledgers;

  @BeforeEach
  void setUp() {
    ledgers = new StubLedgerRepository();
    p = ledgers.putPersonal(UUID.randomUUID(), ZHANG);
    q = ledgers.putPersonal(UUID.randomUUID(), LI);
    r = UUID.randomUUID();
    service = new LedgerAccessService(ledgers, new PermissionMatrixDomainService());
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
    // 不存在的账本 R 和别人的账本 Q 上 zhang 都没有角色，任何一档都是“没有”
    assertThat(service.canAccess(ZHANG, r, LedgerPermission.READ)).isFalse();
    assertThat(service.canAccess(ZHANG, q, LedgerPermission.READ)).isFalse();
    assertThat(service.canAccess(ZHANG, r, LedgerPermission.MANAGE_MEMBER_PROFILE)).isFalse();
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
    public List<Ledger> findByOwnerUserId(UUID ownerUserId) {
      return rows.values().stream()
          .filter(ledger -> ledger.getOwnerUserId().map(ownerUserId::equals).orElse(false))
          .toList();
    }
  }
}
