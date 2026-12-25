package io.github.cwowhappy.familyfinance.sample.domain;

import io.github.cwowhappy.familyfinance.sample.domain.exception.SampleItemAlreadyArchivedException;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 测试样例：一个按 DDD 写的聚合根，用来验证迁移、JPA 的映射和仓储这条链路，也作为以后写聚合的参照。
 *
 * <p>只在测试里用，不是业务代码。
 */
@Entity
@Table(name = "sample_items")
public class SampleItem {

  /** 时间戳的精度：微秒，和 PostgreSQL 的 timestamptz 一致。 */
  private static final Duration TIMESTAMP_PRECISION = Duration.ofNanos(1_000);

  /** 主键：UUIDv7，由 Hibernate 在保存时生成（数据模型 3.5 节）。 */
  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  private String name;

  @Enumerated(EnumType.STRING)
  private SampleItemStatus status;

  private Instant createdAt;

  private Instant updatedAt;

  /** 取当前时间用的时钟。不保存。 */
  @Transient private transient Clock clock;

  /** 给 JPA 用的构造，不对外。 */
  protected SampleItem() {}

  public SampleItem(String name, Clock clock) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("名称不能为空");
    }
    this.name = name;
    this.clock = truncatedToMicroseconds(Objects.requireNonNull(clock, "时钟不能为空"));
    this.status = SampleItemStatus.ACTIVE;
  }

  /** 归档。已经归档的不能再归档，这条不变量由聚合根自己维护。 */
  public void archive() {
    if (status == SampleItemStatus.ARCHIVED) {
      throw new SampleItemAlreadyArchivedException(id);
    }
    status = SampleItemStatus.ARCHIVED;
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public SampleItemStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  @PrePersist
  void onCreate() {
    createdAt = Instant.now(clock);
    updatedAt = createdAt;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now(clock);
  }

  /** 从数据库读出时不经过构造方法，时钟要在这里补回来，否则修改之后保存会出错。 */
  @PostLoad
  void onLoad() {
    clock = truncatedToMicroseconds(Clock.systemUTC());
  }

  /**
   * 把时钟的精度截断到微秒。
   *
   * <p>数据库的时间戳只存到微秒，而 Linux 上的系统时钟精确到纳秒。不截断的话，时间写进数据库再读出来，会和保存时不一致。
   */
  private static Clock truncatedToMicroseconds(Clock clock) {
    return Clock.tick(clock, TIMESTAMP_PRECISION);
  }
}
