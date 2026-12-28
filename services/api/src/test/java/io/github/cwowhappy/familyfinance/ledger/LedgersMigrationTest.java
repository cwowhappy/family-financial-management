package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code currencies}、{@code ledgers}、{@code ledger_currencies}、{@code ledger_selections}
 * 四张表的迁移和账本仓储这条链路。 用例是 ACC-D10、ACC-D11、ACC-D12 和 LGR-D03、LGR-D04、LGR-D08、LGR-D11，见
 * test-cases/账号安全.md 和 test-cases/个人账本.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class LedgersMigrationTest extends AbstractIntegrationTest {

  @Autowired private LedgerRepository ledgerRepository;

  @Autowired private TestAccounts testAccounts;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("预置了人民币一行（设计 3.3 节）")
  void cnyIsSeeded() {
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT code, numeric_code, name, decimals, symbol"
                + " FROM currencies WHERE code = 'CNY'");

    assertThat(row.get("code")).isEqualTo("CNY");
    assertThat(row.get("numeric_code")).isEqualTo("156");
    assertThat(row.get("name")).isEqualTo("人民币");
    assertThat(row.get("decimals")).isEqualTo(2);
    assertThat(row.get("symbol")).isEqualTo("¥");
  }

  @Test
  @DisplayName("每个用户最多一个正常的个人账本：插第二个被拒绝，改成已删除后能插")
  void oneActivePersonalLedgerPerUser() {
    // LGR-D03（BR-02；设计 3.2 节的 ux_ledgers_owner_user_id_active）
    TestAccounts.TestAccount account = testAccounts.create("lgp" + randomSuffix());
    dropTestAccountsLedger(account.userId());
    UUID firstLedgerId = UUID.randomUUID();

    assertThatCode(() -> insertLedger(firstLedgerId, "PERSONAL", null, account.userId()))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> insertLedger(UUID.randomUUID(), "PERSONAL", null, account.userId()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_ledgers_owner_user_id_active");

    // 把第一个改成已删除，名额就腾出来了（数据库规范 6.3：带条件的唯一索引）
    jdbcTemplate.update(
        "UPDATE ledgers SET status = 'DELETED' WHERE id = ?::uuid", firstLedgerId.toString());
    assertThatCode(() -> insertLedger(UUID.randomUUID(), "PERSONAL", null, account.userId()))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("每个家庭最多一个正常的家庭账本")
  void oneActiveFamilyLedgerPerFamily() {
    // LGR-D04（BR-02；设计 3.2 节的 ux_ledgers_family_id_active）。F-004 建了 families 表，
    // ledgers.family_id 有外键（V0013），归属家庭要真实存在
    UUID familyId = newFamily();

    assertThatCode(() -> insertLedger(UUID.randomUUID(), "FAMILY", familyId, null))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> insertLedger(UUID.randomUUID(), "FAMILY", familyId, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_ledgers_family_id_active");
  }

  @Test
  @DisplayName("账本类型的约束生效：家庭账本不能归属用户，个人账本不能归属家庭、必须有归属用户")
  void ownerOrFamilyCheckIsEnforced() {
    // LGR-D11（设计 3.2 节的 ck_ledgers_owner_or_family）
    assertThatThrownBy(
            () -> insertLedger(UUID.randomUUID(), "FAMILY", UUID.randomUUID(), UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_ledgers_owner_or_family");
    assertThatThrownBy(
            () -> insertLedger(UUID.randomUUID(), "PERSONAL", UUID.randomUUID(), UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_ledgers_owner_or_family");
    assertThatThrownBy(() -> insertLedger(UUID.randomUUID(), "PERSONAL", null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_ledgers_owner_or_family");
  }

  @Test
  @DisplayName("同一个账本不能重复启用一个币种")
  void duplicateEnabledCurrencyIsRejected() {
    // LGR-D08（设计 3.2 节的 ux_ledger_currencies_ledger_id_currency_code）
    TestAccounts.TestAccount account = testAccounts.create("lgc" + randomSuffix());
    dropTestAccountsLedger(account.userId());
    UUID ledgerId = UUID.randomUUID();
    assertThatCode(
            () -> {
              insertLedger(ledgerId, "PERSONAL", null, account.userId());
              insertEnabledCurrency(UUID.randomUUID(), ledgerId, "CNY");
            })
        .doesNotThrowAnyException();

    assertThatThrownBy(() -> insertEnabledCurrency(UUID.randomUUID(), ledgerId, "CNY"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_ledger_currencies_ledger_id_currency_code");
  }

  @Test
  @DisplayName("外键列都有索引：三张表的索引和设计 3.2 节一致")
  void foreignKeyColumnsAreIndexed() {
    // 数据库规范 6.1：外键的列要有索引，主键和唯一约束自带的除外。ledger_currencies.ledger_id 由
    // ux_ledger_currencies_ledger_id_currency_code 覆盖，ledger_selections.user_id 由
    // ux_ledger_selections_user_id 覆盖；ledgers.family_id 的外键（F-004 的 V0013）由 ix_ledgers_family_id 覆盖
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT tablename, indexname FROM pg_indexes WHERE schemaname = current_schema()"
                + " AND tablename IN ('ledgers', 'ledger_currencies', 'ledger_selections')");
    Map<String, Set<String>> indexesByTable = new HashMap<>();
    for (Map<String, Object> row : rows) {
      indexesByTable
          .computeIfAbsent(String.valueOf(row.get("tablename")), key -> new HashSet<>())
          .add(String.valueOf(row.get("indexname")));
    }

    assertThat(indexesByTable.get("ledgers"))
        .containsExactlyInAnyOrder(
            "ledgers_pkey",
            "ix_ledgers_base_currency",
            "ix_ledgers_owner_user_id",
            "ix_ledgers_created_by",
            "ix_ledgers_family_id",
            "ux_ledgers_owner_user_id_active",
            "ux_ledgers_family_id_active");
    assertThat(indexesByTable.get("ledger_currencies"))
        .containsExactlyInAnyOrder(
            "ledger_currencies_pkey",
            "ux_ledger_currencies_ledger_id_currency_code",
            "ix_ledger_currencies_currency_code");
    assertThat(indexesByTable.get("ledger_selections"))
        .containsExactlyInAnyOrder(
            "ledger_selections_pkey",
            "ux_ledger_selections_user_id",
            "ix_ledger_selections_ledger_id");
  }

  @Test
  @DisplayName("保存后读回，启用的币种跟着回来；按归属用户查只取状态正常的")
  void repositoryRoundTripsLedger() {
    // ACC-D11、ACC-D12 的账本部分（数据库规范 6.1；数据模型 3.7 第 1 条）
    TestAccounts.TestAccount account = testAccounts.create("lgd" + randomSuffix());
    dropTestAccountsLedger(account.userId());
    Instant now = Instant.now(clock);
    Ledger ledger =
        Ledger.createPersonal(
            idGenerator.next(), idGenerator.next(), account.userId(), account.userId(), now);

    ledgerRepository.save(ledger);

    assertThat(ledgerRepository.findById(ledger.getId()))
        .hasValueSatisfying(loaded -> {
          assertThat(loaded.getId()).isEqualTo(ledger.getId());
          assertThat(loaded.getType()).isEqualTo(LedgerType.PERSONAL);
          assertThat(loaded.getName()).isEqualTo("我的账本");
          assertThat(loaded.getIcon()).isEqualTo("default");
          assertThat(loaded.getBaseCurrency()).isEqualTo("CNY");
          assertThat(loaded.getEnabledCurrencies()).containsExactly("CNY");
          assertThat(loaded.getStatus()).isEqualTo(LedgerStatus.ACTIVE);
          assertThat(loaded.getOwnerUserId()).contains(account.userId());
          assertThat(loaded.getFamilyId()).isEmpty();
          assertThat(loaded.getCreatedBy()).contains(account.userId());
          assertThat(loaded.getCreatedAt()).isEqualTo(now);
        });
    assertThat(ledgerRepository.findByOwnerUserId(account.userId()))
        .extracting(Ledger::getId)
        .containsExactly(ledger.getId());

    // 别人的账本查不到；状态改成已删除的也不算（只取 ACTIVE）
    TestAccounts.TestAccount other = testAccounts.create("lgo" + randomSuffix());
    dropTestAccountsLedger(other.userId());
    assertThat(ledgerRepository.findByOwnerUserId(other.userId())).isEmpty();
    UUID deletedLedgerId = UUID.randomUUID();
    insertLedger(deletedLedgerId, "PERSONAL", null, other.userId());
    jdbcTemplate.update(
        "UPDATE ledgers SET status = 'DELETED' WHERE id = ?::uuid", deletedLedgerId.toString());
    assertThat(ledgerRepository.findByOwnerUserId(other.userId())).isEmpty();
  }

  /** 直接插一行账本，列的取值和迁移的约束对应；创建人跟随归属用户，时间用当前时刻。 */
  private void insertLedger(UUID id, String type, UUID familyId, UUID ownerUserId) {
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, ?, '测试账本', 'default', 'CNY', 'ACTIVE', ?::uuid, ?::uuid, ?::uuid, ?, ?)
        """,
        id.toString(),
        type,
        familyId == null ? null : familyId.toString(),
        ownerUserId == null ? null : ownerUserId.toString(),
        ownerUserId == null ? null : ownerUserId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行账本启用的币种。 */
  private void insertEnabledCurrency(UUID id, UUID ledgerId, String currencyCode) {
    jdbcTemplate.update(
        """
        INSERT INTO ledger_currencies (id, ledger_id, currency_code, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        currencyCode,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接造一个用户和家庭（F-004 的 V0013 起 {@code ledgers.family_id} 有外键，家庭账本的归属要真实存在）， 返回家庭的标识。 */
  private UUID newFamily() {
    UUID familyId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        createdBy.toString(),
        "lgf" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        """
        INSERT INTO families (id, name, avatar, status, created_by, created_at, updated_at)
        VALUES (?::uuid, '测试家庭', 'default', 'ACTIVE', ?::uuid, ?, ?)
        """,
        familyId.toString(),
        createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return familyId;
  }

  /**
   * Task 9 起 {@code TestAccounts} 造账号时会顺带建一本状态正常的个人账本；把它标记成已删除， 本用例的名额和按归属用户的查询就只看自己造的账本 （BR-02
   * 的唯一索引和仓储的查询都只算状态正常的）。
   */
  private void dropTestAccountsLedger(UUID userId) {
    jdbcTemplate.update(
        "UPDATE ledgers SET status = 'DELETED' WHERE owner_user_id = ?::uuid AND type = 'PERSONAL'",
        userId.toString());
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
