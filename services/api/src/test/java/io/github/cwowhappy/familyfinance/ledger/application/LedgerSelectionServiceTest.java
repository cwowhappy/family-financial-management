package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelection;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelectionRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.service.PermissionMatrixDomainService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 记住当前选中的账本。用例是 LGR-U04（FS-ACC-07 处理逻辑第 2 步；决策 05），见 test-cases/个人账本.md。
 *
 * <p>仓储用替身，不连数据库：zhang 的个人账本是 P，记下的是已经访问不了的 F（li 的账本）。
 */
class LedgerSelectionServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final UUID ZHANG = UUID.randomUUID();

  private static final UUID LI = UUID.randomUUID();

  /** zhang 的个人账本 P。 */
  private UUID p;

  /** zhang 记下的、已经访问不了的账本 F（li 的账本）。 */
  private UUID f;

  private LedgerSelectionService service;

  private StubLedgerSelectionRepository selections;

  private StubLedgerRepository ledgers;

  @BeforeEach
  void setUp() {
    ledgers = new StubLedgerRepository();
    p = ledgers.putPersonal(UUID.randomUUID(), ZHANG);
    f = ledgers.putPersonal(UUID.randomUUID(), LI);
    selections = new StubLedgerSelectionRepository();
    service =
        new LedgerSelectionService(
            selections,
            ledgers,
            new LedgerAccessService(ledgers, new PermissionMatrixDomainService()),
            new PermissionMatrixDomainService(),
            new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC)));
  }

  @Test
  @DisplayName("记下的账本访问不了时，当前账本退回个人账本")
  void fallsBackToPersonalLedgerWhenSelectionIsInaccessible() {
    // LGR-U04 第一次：记下的是 F（li 的账本，zhang 没有角色），当前账本是自己的个人账本 P
    selections.put(LedgerSelection.of(UUID.randomUUID(), ZHANG, f));

    assertThat(service.current(ZHANG)).isEqualTo(p);
  }

  @Test
  @DisplayName("选中的账本被记住：select 之后 current 返回它")
  void remembersSelectedLedger() {
    // LGR-U04 第二次：select(zhang, P) 之后 current 也返回 P
    UUID selected = service.select(ZHANG, p);

    assertThat(selected).isEqualTo(p);
    assertThat(service.current(ZHANG)).isEqualTo(p);
    // 记下的就是选的账本
    assertThat(selections.findByUserId(ZHANG))
        .hasValueSatisfying(row -> {
          assertThat(row.getLedgerId()).isEqualTo(p);
          assertThat(row.getUserId()).isEqualTo(ZHANG);
        });
  }

  /** 账本仓储的替身：账本放在内存的表里。 */
  private static final class StubLedgerRepository implements LedgerRepository {

    private final Map<UUID, Ledger> rows = new HashMap<>();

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
      return Optional.ofNullable(rows.get(id));
    }

    @Override
    public List<Ledger> findByOwnerUserId(UUID ownerUserId) {
      return rows.values().stream()
          .filter(ledger -> ledger.getOwnerUserId().map(ownerUserId::equals).orElse(false))
          .toList();
    }
  }

  /** 选中的账本的仓储替身：每个用户最多一行（决策 05）。 */
  private static final class StubLedgerSelectionRepository implements LedgerSelectionRepository {

    private final Map<UUID, LedgerSelection> rowsByUser = new HashMap<>();

    /** 预先放一行选择。 */
    void put(LedgerSelection selection) {
      rowsByUser.put(selection.getUserId(), selection);
    }

    @Override
    public LedgerSelection save(LedgerSelection selection) {
      rowsByUser.put(selection.getUserId(), selection);
      return selection;
    }

    @Override
    public Optional<LedgerSelection> findByUserId(UUID userId) {
      return Optional.ofNullable(rowsByUser.get(userId));
    }
  }
}
