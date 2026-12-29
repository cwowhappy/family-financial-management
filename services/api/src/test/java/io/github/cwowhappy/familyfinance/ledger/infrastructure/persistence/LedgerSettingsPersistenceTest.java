package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestLedgers;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账本设置的落库（F-005 设计 2.5 节的保存读回、设计 3.3 节的从表往返）。用例是 SET-D02、SET-D03（见
 * features/F-005-multi-currency/test-cases/账本设置.md 第 2 节；SET-D03 兑现 F-001
 * 执行记录留的“聚合出现修改方法时补一个往返用例”）。
 *
 * <p>照 {@code FamilyLockingTest} 的写法直接造行、经聚合与仓储操作、断库的落法。 本位币是账本的属性、不写死人民币（决策 07）： {@code base USD}
 * 的账本行用 JDBC 插（{@code Ledger.create} 的包内构造造不出非人民币的本位币）， 其余的操作都经聚合与仓储走。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class LedgerSettingsPersistenceTest extends AbstractIntegrationTest {

  /** 用例里的 T0：UTC 2026-06-01，上海时区的“今天”是 2026-06-01。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  @Autowired private LedgerRepository ledgerRepository;

  @Autowired private TransactionTemplate transactions;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestLedgers testLedgers;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private Clock clock;

  /** 测试里拨动的时钟回到初始时刻，时间不漏到下一个用例。 */
  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("base USD、启用 {USD,CNY,EUR} 的账本行保存读回一致；rename 后读回名称一致（SET-D02）")
  void baseUsdLedgerRoundTripsThroughTheRepository() {
    // SET-D02（设计 2.5 节；决策 07）：本位币是账本的属性，直接插 base USD 的行再经仓储读回；
    // 改名经聚合的 rename（保存读回的往返）
    UUID ledgerId = insertUsdLedger();

    Ledger read = transactions.execute(status -> ledgerRepository.findById(ledgerId).orElseThrow());

    assertThat(read.getBaseCurrency()).isEqualTo("USD");
    assertThat(read.getEnabledCurrencies()).containsExactlyInAnyOrder("USD", "CNY", "EUR");

    transactions.execute(status -> {
      Ledger managed = ledgerRepository.findById(ledgerId).orElseThrow();
      managed.rename("美元本位账", Instant.now(clock));
      ledgerRepository.save(managed);
      return null;
    });

    Ledger renamed =
        transactions.execute(status -> ledgerRepository.findById(ledgerId).orElseThrow());
    assertThat(renamed.getName()).isEqualTo("美元本位账");
    assertThat(renamed.getBaseCurrency()).isEqualTo("USD");
    assertThat(renamed.getEnabledCurrencies()).containsExactlyInAnyOrder("USD", "CNY", "EUR");
  }

  @Test
  @DisplayName("changeSettings 对从表 ledger_currencies 的往返：停用一个、启用两个再改回来，行不多不丢（SET-D03）")
  void changeSettingsRoundTripsTheChildTable() {
    // SET-D03（需求 9、12；设计 1.3、3.3 节；F-001 执行记录的遗留）：
    // {CNY,USD} → {CNY,EUR,JPY}：USD 那行删掉、EUR 和 JPY 各插一行，恰好三行；
    // 改回 {CNY,USD}：恰好两行——EnabledCurrency 从表（orphanRemoval = true）按传入集合增删
    TestAccounts.TestAccount account =
        testAccounts.create("setd" + UUID.randomUUID().toString().substring(0, 8));
    testLedgers.enableCurrencies(account.ledgerId(), "CNY", "USD");

    transactions.execute(status -> {
      Ledger managed = ledgerRepository.findById(account.ledgerId()).orElseThrow();
      managed.changeSettings(new LinkedHashSet<>(List.of("CNY", "EUR", "JPY")), Instant.now(clock));
      ledgerRepository.save(managed);
      return null;
    });

    Ledger afterFirst =
        transactions.execute(status -> ledgerRepository.findById(account.ledgerId()).orElseThrow());
    assertThat(afterFirst.getEnabledCurrencies()).containsExactlyInAnyOrder("CNY", "EUR", "JPY");
    assertThat(enabledCurrencyRows(account.ledgerId()))
        .extracting(row -> row.get("currency_code"))
        .containsExactlyInAnyOrder("CNY", "EUR", "JPY");

    transactions.execute(status -> {
      Ledger managed = ledgerRepository.findById(account.ledgerId()).orElseThrow();
      managed.changeSettings(new LinkedHashSet<>(List.of("CNY", "USD")), Instant.now(clock));
      ledgerRepository.save(managed);
      return null;
    });

    Ledger afterSecond =
        transactions.execute(status -> ledgerRepository.findById(account.ledgerId()).orElseThrow());
    assertThat(afterSecond.getEnabledCurrencies()).containsExactlyInAnyOrder("CNY", "USD");
    assertThat(enabledCurrencyRows(account.ledgerId()))
        .extracting(row -> row.get("currency_code"))
        .containsExactlyInAnyOrder("CNY", "USD");
  }

  /** 直接用 JDBC 插一本 base USD、启用 {USD,CNY,EUR} 的个人账本（列照 V0006 的表定义；归属用户先插）。 */
  private UUID insertUsdLedger() {
    UUID ledgerId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        ownerId.toString(),
        "setd" + UUID.randomUUID().toString().substring(0, 8),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC));
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status, owner_user_id, created_by,
            created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '美元本位账', 'default', 'USD', 'ACTIVE', ?::uuid, ?::uuid, ?, ?)
        """,
        ledgerId.toString(),
        ownerId.toString(),
        ownerId.toString(),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC),
        java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC));
    for (String code : List.of("USD", "CNY", "EUR")) {
      jdbcTemplate.update(
          """
          INSERT INTO ledger_currencies (id, ledger_id, currency_code, created_at, updated_at)
          VALUES (?::uuid, ?::uuid, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          ledgerId.toString(),
          code,
          java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC),
          java.time.OffsetDateTime.ofInstant(T0, java.time.ZoneOffset.UTC));
    }
    return ledgerId;
  }

  /** ledger_currencies 里一个账本的行（代码列表在断言里取）。 */
  private List<Map<String, Object>> enabledCurrencyRows(UUID ledgerId) {
    return jdbcTemplate.queryForList(
        "SELECT currency_code FROM ledger_currencies WHERE ledger_id = ?::uuid",
        ledgerId.toString());
  }
}
