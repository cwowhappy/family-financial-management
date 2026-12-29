package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.currency.application.ActiveLedgerCurrenciesQuery;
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

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("端口读出账本启用的外币：外层没有事务也读得到，不抛 LazyInitializationException")
  void activeSourcesToBasesReadsEnabledCurrenciesWithoutOuterTransaction() {
    TestClock.set(T1);
    // 经夹具建一个账号：它的个人账本只启用人民币
    TestAccounts.TestAccount account = testAccounts.create("tst" + TestNames.randomSuffix());

    // 再经 SQL 直插一行 USD（列照 V0006 的表定义，标识随机、时间戳从测试的时钟取）
    OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO ledger_currencies (id, ledger_id, currency_code, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'USD', ?, ?)
        """,
        UUID.randomUUID().toString(),
        account.ledgerId().toString(),
        now,
        now);

    // 没有外层事务：findAllActive 的 join fetch 必须把启用的币种带回来
    Map<String, Set<String>> sourcesToBases = activeLedgerCurrencies.activeSourcesToBases();

    // USD 对应 {CNY}；本位币（CNY）自己不在键里——其他用例留下的账本都只启用人民币，不往键里添东西
    assertThat(sourcesToBases).doesNotContainKey("CNY");
    assertThat(sourcesToBases.get("USD")).containsExactly("CNY");
  }
}
