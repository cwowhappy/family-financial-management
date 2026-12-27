package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 实体的时间戳从注入的时钟取（设计 1.2 节，F-001 遗留 5 的回归用例）：拨到 T1 建账号， 注册带出的用户、账本、启用的币种、预置分类，创建时间都是 T1； 拨到 T2
 * 改一次当前选择， ledger_selections 的 created_at、updated_at 都是 T2——没有任何实体再绕过注入的时钟自己取系统时间。
 *
 * <p>账本和分类在这个 feature 里没有修改方法，“改一个账本、一个分类”落不到 updated_at 上； 它们的 created_at
 * 等于拨到的时刻同样证明时间不再绕过时钟（补充说明里写明的口径）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class EntityTimestampsIntegrationTest extends AbstractIntegrationTest {

  /** T1：造数据的时刻。 */
  private static final Instant T1 = Instant.parse("2026-06-01T00:00:00Z");

  /** T2：改当前选择的时刻。 */
  private static final Instant T2 = Instant.parse("2026-06-01T01:00:00Z");

  @Autowired private TestAccounts testAccounts;

  @Autowired private LedgerSelectionService ledgerSelectionService;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("注册带出的各行创建时间都是拨到的 T1，改选择写下的时间都是拨到的 T2")
  void timestampsFollowTheTestClock() {
    TestClock.set(T1);
    TestAccounts.TestAccount account = testAccounts.create("tst" + TestNames.randomSuffix());

    // T1 建出来的：用户、账本、启用的币种、预置分类，创建时间都是 T1
    assertThat(createdAtOf("users", account.userId())).isEqualTo(T1);
    assertThat(createdAtOf("ledgers", account.ledgerId())).isEqualTo(T1);
    assertThat(createdAtsOf("ledger_currencies", "ledger_id", account.ledgerId()))
        .isNotEmpty()
        .containsOnly(T1);
    assertThat(createdAtsOf("categories", "ledger_id", account.ledgerId()))
        .isNotEmpty()
        .containsOnly(T1);

    // T2 改一次当前选择：这一行的创建和修改时间都是 T2
    TestClock.set(T2);
    ledgerSelectionService.select(account.userId(), account.ledgerId());

    assertThat(selectionCreatedAt(account.userId())).isEqualTo(T2);
    assertThat(selectionUpdatedAt(account.userId())).isEqualTo(T2);
  }

  /** 用户那行选择的 created_at（每个用户最多一行，决策 05）。 */
  private Instant selectionCreatedAt(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT created_at FROM ledger_selections WHERE user_id = ?::uuid",
        (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        userId.toString());
  }

  /** 用户那行选择的 updated_at。 */
  private Instant selectionUpdatedAt(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT updated_at FROM ledger_selections WHERE user_id = ?::uuid",
        (rs, rowNum) -> rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
        userId.toString());
  }

  /** 某张表里一行（按 id 查）的 created_at。 */
  private Instant createdAtOf(String table, UUID id) {
    return jdbcTemplate.queryForObject(
        "SELECT created_at FROM " + table + " WHERE id = ?::uuid",
        (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        id.toString());
  }

  /** 某张表里一行（按 id 查）的 updated_at。 */
  private Instant updatedAtOf(String table, UUID id) {
    return jdbcTemplate.queryForObject(
        "SELECT updated_at FROM " + table + " WHERE id = ?::uuid",
        (rs, rowNum) -> rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
        id.toString());
  }

  /** 某张表里按归属列查出的所有行的 created_at。 */
  private List<Instant> createdAtsOf(String table, String ownerColumn, UUID ownerId) {
    return jdbcTemplate.query(
        "SELECT created_at FROM " + table + " WHERE " + ownerColumn + " = ?::uuid",
        (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        ownerId.toString());
  }
}
