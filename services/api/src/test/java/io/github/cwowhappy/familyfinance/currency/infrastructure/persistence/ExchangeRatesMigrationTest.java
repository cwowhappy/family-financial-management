package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code exchange_rates} 表的迁移、约束和汇率仓储（V0016 建表，V0017 把币种种子扩到 31 行）。 用例是
 * CUR-D02、CUR-D03、CUR-D04、CUR-D05，见 features/F-005-multi-currency/test-cases/币种与汇率.md 第 2 节。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code LedgersMigrationTest}、{@code AuditActionsMigrationTest} 的做法，
 * 绕过领域层，约束本身就是最后一道）。 服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。 用例之间互不依赖：{@code
 * exchange_rates} 里造的行会在用例之间共存，每个用例前先清这一张表（不动币种字典的参考数据）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class ExchangeRatesMigrationTest extends AbstractIntegrationTest {

  /** 用例之间互不依赖：本测试只清 {@code exchange_rates}（它只被本模块引用），币种字典的行不动。 */
  @BeforeEach
  void clearExchangeRates() {
    jdbcTemplate.update("DELETE FROM exchange_rates");
  }

  /** 测试里拨动的时钟回到初始时刻，时间不漏到下一个用例。 */
  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Autowired private ExchangeRateRepository exchangeRates;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** CUR-D02 的坏行：各自只违反一个约束（日期互相错开，先插的合法行不挡别的坏行的路）。 */
  private record BadRateRow(
      String description,
      LocalDate rateDate,
      BigDecimal rate,
      String source,
      String sourceCurrency,
      String constraintName) {

    String describe() {
      return description + "（应违反 " + constraintName + "）";
    }
  }

  @Test
  @DisplayName("正式目录的迁移到 24 为止：F-005 的全部迁移加 F-006 的前四个（CUR-D01）")
  void officialMigrationsEndAtV0024() throws IOException {
    // CUR-D01（设计 3.1 节；账本设置.md）：FamiliesMigrationTest 已核对正式目录的版本从 1 起连续、没有空洞，
    // 这里只钉 N 是 24——最后一个迁移是 V0024（建微信授权状态的表；编号是控制者的裁决，计划的 V0023 已被
    // Task 3 放宽审计动作的迁移用掉）
    PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    Resource[] officialMigrations = resolver.getResources("classpath*:db/migration/V*.sql");
    List<Integer> officialVersions =
        Arrays.stream(officialMigrations)
            .map(Resource::getFilename)
            .map(name -> Integer.valueOf(name.substring(1, name.indexOf('_'))))
            .sorted()
            .toList();

    assertThat(officialVersions).hasSize(24);
    assertThat(officialVersions.get(officialVersions.size() - 1)).isEqualTo(24);
  }

  @Test
  @DisplayName("约束逐条违反：非正数、手动来源、重复键、字典外的币种都被拒绝（CUR-D02）")
  void badRowsViolateTheirConstraints() {
    // CUR-D02（需求 15；设计 3.2 节）：表里只认 'AUTO'（手动的汇率只在交易上，数据模型 3.4 节第 4 条）；
    // CHECK 只防非正数（V0010 的口径），重复键是（源、目标、日期）
    UUID legalRowId = UUID.randomUUID();
    insertRate(
        legalRowId, "USD", "CNY", LocalDate.of(2026, 12, 29), new BigDecimal("7.20"), "AUTO");
    List<BadRateRow> badRows =
        List.of(
            new BadRateRow(
                "汇率是 0",
                LocalDate.of(2026, 12, 28),
                new BigDecimal("0"),
                "AUTO",
                "USD",
                "ck_exchange_rates_rate"),
            new BadRateRow(
                "汇率是负数",
                LocalDate.of(2026, 12, 27),
                new BigDecimal("-1"),
                "AUTO",
                "USD",
                "ck_exchange_rates_rate"),
            new BadRateRow(
                "来源是 MANUAL",
                LocalDate.of(2026, 12, 26),
                new BigDecimal("7.20"),
                "MANUAL",
                "USD",
                "ck_exchange_rates_source"),
            new BadRateRow(
                "重复的 (USD, CNY, 2026-12-29)",
                LocalDate.of(2026, 12, 29),
                new BigDecimal("7.20"),
                "AUTO",
                "USD",
                "ux_exchange_rates_pair_date"),
            new BadRateRow(
                "源币种是字典外的 ZZZ",
                LocalDate.of(2026, 12, 25),
                new BigDecimal("7.20"),
                "AUTO",
                "ZZZ",
                "fk_exchange_rates_source_currency"));

    for (BadRateRow badRow : badRows) {
      assertThatThrownBy(() ->
              insertRate(
                  UUID.randomUUID(),
                  badRow.sourceCurrency(),
                  "CNY",
                  badRow.rateDate(),
                  badRow.rate(),
                  badRow.source()))
          .as(badRow.describe())
          .isInstanceOf(DataIntegrityViolationException.class)
          .hasMessageContaining(badRow.constraintName());
    }

    // 坏行一条都没进去，表里只有先插的那条合法行
    Integer rowCount =
        jdbcTemplate.queryForObject("SELECT count(*) FROM exchange_rates", Integer.class);
    assertThat(rowCount).isEqualTo(1);
  }

  @Test
  @DisplayName("币种种子恰好 31 行，逐行对设计 3.2 节的清单，人民币还是 V0005 的那一行（CUR-D03）")
  void currencySeedMatchesDesignList() {
    // CUR-D03（需求 8；决策 11；设计 3.2 节）：期望逐行抄在测试里，不读迁移文件；
    // 人民币靠 ON CONFLICT (code) DO NOTHING 跳过（V0005 已有），没有重复插入
    Integer rowCount =
        jdbcTemplate.queryForObject("SELECT count(*) FROM currencies", Integer.class);
    assertThat(rowCount).isEqualTo(31);

    Map<String, Map<String, Object>> rowsByCode = new HashMap<>();
    for (Map<String, Object> row :
        jdbcTemplate.queryForList(
            "SELECT code, numeric_code, name, decimals, symbol, id FROM currencies")) {
      rowsByCode.put(String.valueOf(row.get("code")), row);
    }
    assertThat(rowsByCode).containsOnlyKeys(expectedSeed().stream().map(SeedRow::code).toList());

    // 人民币还是 V0005 的那一行（标识是迁移里固定的 …0001），没有被 V0017 重复插入
    assertThat(rowsByCode.get("CNY").get("id"))
        .isEqualTo(UUID.fromString("00000000-0000-0000-0000-000000000001"));

    for (SeedRow expected : expectedSeed()) {
      Map<String, Object> row = rowsByCode.get(expected.code());
      assertThat(row.get("numeric_code"))
          .as("币种 %s 的数字码", expected.code())
          .isEqualTo(expected.numericCode());
      assertThat(row.get("name")).as("币种 %s 的名称", expected.code()).isEqualTo(expected.name());
      assertThat(row.get("decimals"))
          .as("币种 %s 的小数位", expected.code())
          .isEqualTo(expected.decimals());
      assertThat(row.get("symbol")).as("币种 %s 的符号", expected.code()).isEqualTo(expected.symbol());
    }

    // 日元、韩元、越南盾是 0 位，其余 28 行都是 2 位（清单比较已逐行断言，这里再核一遍总数）
    Integer zeroDecimalCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM currencies WHERE decimals = 0", Integer.class);
    assertThat(zeroDecimalCount).isEqualTo(3);
  }

  @Test
  @DisplayName("upsert 同键覆盖汇率并刷新修改时间、保留标识和创建时间，新日期新增一行（CUR-D04）")
  void upsertOverwritesSameKeyAndAddsNewDate() {
    // CUR-D04（设计 1.2.2 节）：同键（源、目标、日期）覆盖；新时刻把测试时钟往前拨一小时（support/TestClock）
    Instant first = Instant.now(clock);
    UUID existingRowId = UuidV7Generator.next(first);
    insertRate(
        existingRowId, "USD", "CNY", LocalDate.of(2026, 12, 28), new BigDecimal("7.10"), "AUTO");

    TestClock.advance(Duration.ofHours(1));
    Instant second = Instant.now(clock);
    exchangeRates.upsert(
        ExchangeRate.of(
            UuidV7Generator.next(second),
            "USD",
            "CNY",
            LocalDate.of(2026, 12, 28),
            new BigDecimal("7.20"),
            second));

    // 同键那行：汇率变 7.20（numeric(24,10) 读出来带列补的零，比较用 compareTo）、updated_at 刷新、id 和 created_at 没变
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT id, rate, created_at, updated_at FROM exchange_rates"
                + " WHERE source_currency = 'USD' AND target_currency = 'CNY' AND rate_date = ?",
            LocalDate.of(2026, 12, 28));
    assertThat(row.get("id")).isEqualTo(existingRowId);
    assertThat(row.get("rate")).isEqualTo(new BigDecimal("7.2000000000"));
    assertThat((BigDecimal) row.get("rate")).isEqualByComparingTo("7.20");
    // timestamptz 经 JdbcTemplate 读出来是 java.sql.Timestamp，转回时刻再和测试时钟的值比
    assertThat(((java.sql.Timestamp) row.get("created_at")).toInstant()).isEqualTo(first);
    assertThat(((java.sql.Timestamp) row.get("updated_at")).toInstant()).isEqualTo(second);

    // 新日期新增一行：两行共存
    TestClock.advance(Duration.ofHours(1));
    exchangeRates.upsert(
        ExchangeRate.of(
            UuidV7Generator.next(Instant.now(clock)),
            "USD",
            "CNY",
            LocalDate.of(2026, 12, 29),
            new BigDecimal("7.20"),
            Instant.now(clock)));
    Integer pairRowCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM exchange_rates"
                + " WHERE source_currency = 'USD' AND target_currency = 'CNY'",
            Integer.class);
    assertThat(pairRowCount).isEqualTo(2);
  }

  @Test
  @DisplayName("findLatestAtOrBefore：那天、中间、最早返回对应的行，早于最早一条返回空（CUR-D05）")
  void findLatestAtOrBeforeReturnsTheNearestRowAtOrBefore() {
    // CUR-D05（需求 18；设计 1.2.3 节）：rateDate 不晚于请求日期的行里按日期降序取第一条
    insertRate(
        UUID.randomUUID(),
        "USD",
        "CNY",
        LocalDate.of(2026, 12, 20),
        new BigDecimal("7.00"),
        "AUTO");
    insertRate(
        UUID.randomUUID(),
        "USD",
        "CNY",
        LocalDate.of(2026, 12, 25),
        new BigDecimal("7.05"),
        "AUTO");
    insertRate(
        UUID.randomUUID(),
        "USD",
        "CNY",
        LocalDate.of(2026, 12, 29),
        new BigDecimal("7.20"),
        "AUTO");

    assertThat(exchangeRates.findLatestAtOrBefore("USD", "CNY", LocalDate.of(2026, 12, 29)))
        .hasValueSatisfying(rate -> {
          assertThat(rate.getRateDate()).isEqualTo(LocalDate.of(2026, 12, 29));
          assertThat(rate.getRate()).isEqualByComparingTo("7.20");
        });
    assertThat(exchangeRates.findLatestAtOrBefore("USD", "CNY", LocalDate.of(2026, 12, 27)))
        .hasValueSatisfying(rate -> {
          assertThat(rate.getRateDate()).isEqualTo(LocalDate.of(2026, 12, 25));
          assertThat(rate.getRate()).isEqualByComparingTo("7.05");
        });
    assertThat(exchangeRates.findLatestAtOrBefore("USD", "CNY", LocalDate.of(2026, 12, 22)))
        .hasValueSatisfying(rate -> {
          assertThat(rate.getRateDate()).isEqualTo(LocalDate.of(2026, 12, 20));
          assertThat(rate.getRate()).isEqualByComparingTo("7.00");
        });
    assertThat(exchangeRates.findLatestAtOrBefore("USD", "CNY", LocalDate.of(2026, 12, 19)))
        .isEmpty();
  }

  /** 设计 3.2 节清单的 31 行（含既有人民币），逐字照抄——次序照清单。 */
  private record SeedRow(
      String code, String numericCode, String name, int decimals, String symbol) {}

  private static List<SeedRow> expectedSeed() {
    return List.of(
        new SeedRow("CNY", "156", "人民币", 2, "¥"),
        new SeedRow("USD", "840", "美元", 2, "$"),
        new SeedRow("EUR", "978", "欧元", 2, "€"),
        new SeedRow("JPY", "392", "日元", 0, "¥"),
        new SeedRow("GBP", "826", "英镑", 2, "£"),
        new SeedRow("HKD", "344", "港元", 2, "HK$"),
        new SeedRow("MOP", "446", "澳门元", 2, "MOP$"),
        new SeedRow("TWD", "901", "新台币", 2, "NT$"),
        new SeedRow("KRW", "410", "韩元", 0, "₩"),
        new SeedRow("SGD", "702", "新加坡元", 2, "S$"),
        new SeedRow("MYR", "458", "马来西亚林吉特", 2, "RM"),
        new SeedRow("THB", "764", "泰铢", 2, "฿"),
        new SeedRow("PHP", "608", "菲律宾比索", 2, "₱"),
        new SeedRow("IDR", "360", "印度尼西亚盾", 2, "Rp"),
        new SeedRow("VND", "704", "越南盾", 0, "₫"),
        new SeedRow("INR", "356", "印度卢比", 2, "₹"),
        new SeedRow("AUD", "036", "澳元", 2, "A$"),
        new SeedRow("NZD", "554", "新西兰元", 2, "NZ$"),
        new SeedRow("CAD", "124", "加元", 2, "C$"),
        new SeedRow("CHF", "756", "瑞士法郎", 2, "CHF"),
        new SeedRow("SEK", "752", "瑞典克朗", 2, "kr"),
        new SeedRow("NOK", "578", "挪威克朗", 2, "kr"),
        new SeedRow("DKK", "208", "丹麦克朗", 2, "kr"),
        new SeedRow("PLN", "985", "兹罗提", 2, "zł"),
        new SeedRow("CZK", "203", "捷克克朗", 2, "Kč"),
        new SeedRow("HUF", "348", "福林", 2, "Ft"),
        new SeedRow("TRY", "949", "土耳其里拉", 2, "₺"),
        new SeedRow("RUB", "643", "俄罗斯卢布", 2, "₽"),
        new SeedRow("BRL", "986", "巴西雷亚尔", 2, "R$"),
        new SeedRow("MXN", "484", "墨西哥比索", 2, "Mex$"),
        new SeedRow("ZAR", "710", "南非兰特", 2, "R"));
  }

  /** 直接插一行汇率，列的取值和迁移 V0016 的约束对应；时间从应用的 Clock 取（全局约束的“时间”一条），created_at 和 updated_at 相同。 */
  private void insertRate(
      UUID id,
      String sourceCurrency,
      String targetCurrency,
      LocalDate rateDate,
      BigDecimal rate,
      String source) {
    Instant now = Instant.now(clock);
    jdbcTemplate.update(
        """
        INSERT INTO exchange_rates (id, source_currency, target_currency, rate_date, rate, source, created_at, updated_at)
        VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?)
        """,
        id.toString(),
        sourceCurrency,
        targetCurrency,
        rateDate,
        rate,
        source,
        OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
        OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
  }
}
