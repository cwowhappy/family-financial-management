package io.github.cwowhappy.familyfinance.sample;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.sample.domain.SampleItem;
import io.github.cwowhappy.familyfinance.sample.domain.SampleItemRepository;
import io.github.cwowhappy.familyfinance.sample.domain.SampleItemStatus;
import io.github.cwowhappy.familyfinance.sample.domain.exception.SampleItemAlreadyArchivedException;
import io.github.cwowhappy.familyfinance.shared.domain.MicrosecondClock;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 持久化的集成测试：迁移、聚合的保存和读取、仓储的实现这条链路。
 *
 * <p>样例聚合是以后写业务聚合的参照。几个用例共用一个数据库，所以每个用例只断言自己创建的数据。
 */
@IntegrationTest
class PersistenceIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SampleItemRepository repository;

  @Autowired private JdbcTemplate jdbcTemplate;

  /**
   * 取当前时间用的时钟，照应用里的做法截断到微秒（{@code config/DomainConfig}）：时间由调用方传给聚合，直接用 {@code Clock.systemUTC()}
   * 的话带着纳秒的时间写进数据库会被舍入，读出来就和保存时不一样。
   */
  private final Clock clock = new MicrosecondClock(Clock.systemUTC());

  @Test
  @DisplayName("迁移都执行成功：正式的基线和只在测试里用的迁移")
  void migrationsApplied() {
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT version || ':' || success FROM flyway_schema_history WHERE version IS NOT NULL",
                String.class))
        .contains("0001:true", "9001:true");
  }

  @Test
  @DisplayName("数据源的设置生效：语句超时 10 秒，锁等待超时 5 秒")
  void dataSourceOptionsApplied() {
    assertThat(jdbcTemplate.queryForObject("SHOW statement_timeout", String.class))
        .isEqualTo("10s");
    assertThat(jdbcTemplate.queryForObject("SHOW lock_timeout", String.class)).isEqualTo("5s");
  }

  @Test
  @DisplayName("保存新的聚合：主键是 UUIDv7，创建时间和修改时间取传入的现在")
  void savesNewAggregate() {
    SampleItem saved = repository.save(new SampleItem("样例一", Instant.now(clock)));

    assertThat(saved.getId()).isNotNull();
    assertThat(saved.getId().version()).isEqualTo(7);
    assertThat(saved.getStatus()).isEqualTo(SampleItemStatus.ACTIVE);
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
  }

  @Test
  @DisplayName("按标识读出聚合：字段和保存时一致")
  void reloadsAggregateById() {
    SampleItem saved = repository.save(new SampleItem("样例二", Instant.now(clock)));

    assertThat(repository.findById(saved.getId()))
        .hasValueSatisfying(loaded -> {
          assertThat(loaded.getId()).isEqualTo(saved.getId());
          assertThat(loaded.getName()).isEqualTo("样例二");
          assertThat(loaded.getStatus()).isEqualTo(SampleItemStatus.ACTIVE);
          assertThat(loaded.getCreatedAt()).isEqualTo(saved.getCreatedAt());
        });
    assertThat(repository.findById(UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("时钟带纳秒时由应用里的时钟截断到微秒：时间写进数据库再读出来不变")
  void truncatesTimestampsToMicroseconds() {
    // Linux 上的系统时钟就带着纳秒。这里用固定的时钟，这个用例在哪个系统上结果都一样。截断在应用里的
    // MicrosecondClock 上做（聚合里不存时钟），所以传给聚合的是从它取出来的“现在”
    long epochSecond = 1_700_000_000L;
    Clock nanosecondClock =
        Clock.fixed(Instant.ofEpochSecond(epochSecond, 123_456_789L), ZoneOffset.UTC);
    SampleItem saved =
        repository.save(new SampleItem("样例七", Instant.now(new MicrosecondClock(nanosecondClock))));

    Instant expected = Instant.ofEpochSecond(epochSecond, 123_456_000L);
    assertThat(saved.getCreatedAt()).isEqualTo(expected);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT created_at AT TIME ZONE 'UTC' FROM sample_items WHERE id = ?",
                LocalDateTime.class,
                saved.getId()))
        .isEqualTo(LocalDateTime.ofEpochSecond(epochSecond, 123_456_000, ZoneOffset.UTC));
    assertThat(repository.findById(saved.getId()))
        .hasValueSatisfying(loaded -> assertThat(loaded.getCreatedAt()).isEqualTo(expected));
  }

  @Test
  @DisplayName("读出聚合、修改、再保存：新的状态写进了数据库")
  void updatesLoadedAggregate() {
    SampleItem saved = repository.save(new SampleItem("样例三", Instant.now(clock)));
    SampleItem loaded = repository.findById(saved.getId()).orElseThrow();

    loaded.archive(Instant.now(clock));
    repository.save(loaded);

    assertThat(repository.findById(saved.getId()))
        .hasValueSatisfying(reloaded -> {
          assertThat(reloaded.getStatus()).isEqualTo(SampleItemStatus.ARCHIVED);
          assertThat(reloaded.getUpdatedAt()).isAfter(reloaded.getCreatedAt());
        });
  }

  @Test
  @DisplayName("不变量由聚合根维护：已归档的不能再归档，从数据库读出的也一样")
  void aggregateEnforcesItsInvariant() {
    SampleItem item = repository.save(new SampleItem("样例四", Instant.now(clock)));
    item.archive(Instant.now(clock));
    repository.save(item);

    SampleItem loaded = repository.findById(item.getId()).orElseThrow();
    assertThatThrownBy(() -> loaded.archive(Instant.now(clock)))
        .isInstanceOf(SampleItemAlreadyArchivedException.class);
  }

  @Test
  @DisplayName("按状态查询：只返回该状态的聚合")
  void queriesByStatus() {
    SampleItem active = repository.save(new SampleItem("样例五", Instant.now(clock)));
    SampleItem archived = repository.save(new SampleItem("样例六", Instant.now(clock)));
    archived.archive(Instant.now(clock));
    repository.save(archived);

    assertThat(repository.findAllByStatus(SampleItemStatus.ACTIVE))
        .extracting(SampleItem::getId)
        .contains(active.getId())
        .doesNotContain(archived.getId());
  }
}
