package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.currency.application.ActiveLedgerCurrenciesQuery;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 汇率端口 {@link ActiveLedgerCurrenciesQuery} 连数据库的用例： {@code LedgerRepository.findAllActive()} 的 JPQL
 * 带 {@code left join fetch l.enabledCurrencies}， 端口的实现在只读事务里读完就返回——启用的币种要跟着回来，不然一读集合就抛 {@code
 * LazyInitializationException} （任务说明的补充说明：{@code open-in-view: false}）。
 *
 * <p>用例方法自己不加 {@code @Transactional}（没有外层事务的上下文），从测试的时钟取时间戳造数；用例之间互不依赖， 账号的名字带随机后缀。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class ActiveLedgerCurrenciesQueryIntegrationTest extends AbstractIntegrationTest {

  /** 造数据的时刻。 */
  private static final Instant T1 = Instant.parse("2026-12-29T01:00:00Z");

  @Autowired private TestAccounts testAccounts;

  @Autowired private ActiveLedgerCurrenciesQuery activeLedgerCurrencies;

  @Autowired private LedgerRepository ledgers;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("端口读出账本启用的外币：外层没有事务也读得到，聚合根不重复（join fetch 带 distinct）")
  void activeSourcesToBasesReadsEnabledCurrenciesWithoutOuterTransaction() {
    TestClock.set(T1);
    // 经夹具建一个账号：它的个人账本只启用人民币
    TestAccounts.TestAccount account = testAccounts.create("tst" + TestNames.randomSuffix());

    // 再经 SQL 直插两行启用的币种 USD、EUR（列照 V0006 的表定义，标识随机、时间戳从测试的时钟取）：
    // 一个账本带两行从表，fetch join 会为它返回多行，查询必须去重
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    for (String currencyCode : List.of("USD", "EUR")) {
      jdbcTemplate.update(
          """
          INSERT INTO ledger_currencies (id, ledger_id, currency_code, created_at, updated_at)
          VALUES (?::uuid, ?::uuid, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          account.ledgerId().toString(),
          currencyCode,
          now,
          now);
    }

    // 没有外层事务：findAllActive 的 join fetch 必须把启用的币种带回来（不抛 LazyInitializationException），
    // 且这个启用了三个币种的账本在返回的列表里只出现一次（select distinct 在对象层去重，评审补充）
    List<Ledger> activeLedgers = ledgers.findAllActive();
    assertThat(activeLedgers)
        .filteredOn(ledger -> ledger.getId().equals(account.ledgerId()))
        .hasSize(1)
        .first()
        .satisfies(ledger ->
            assertThat(ledger.getEnabledCurrencies())
                .containsExactlyInAnyOrder("CNY", "USD", "EUR"));

    // 端口的汇总：USD、EUR 各对应 {CNY}；本位币（CNY）自己不在键里——
    // 其他用例留下的账本都只启用人民币，不往键里添东西
    Map<String, Set<String>> sourcesToBases = activeLedgerCurrencies.activeSourcesToBases();
    assertThat(sourcesToBases).doesNotContainKey("CNY");
    assertThat(sourcesToBases.get("USD")).containsExactly("CNY");
    assertThat(sourcesToBases.get("EUR")).containsExactly("CNY");
  }
}
